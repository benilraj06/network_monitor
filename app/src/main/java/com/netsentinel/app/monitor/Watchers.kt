package com.netsentinel.app.monitor

import com.netsentinel.app.Graph
import com.netsentinel.app.data.NewAppPolicy
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.data.db.GeoInfo
import com.netsentinel.app.data.db.Profile
import com.netsentinel.app.data.db.WifiNetwork
import com.netsentinel.app.net.NetInfo
import com.netsentinel.app.net.NetType
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.util.Time
import com.netsentinel.app.vpn.isPublicAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Raises alerts about network changes: new or unsafe Wi-Fi, possible evil twins, roaming and DNS changes. */
class NetworkWatcher(private val g: Graph) {
    private var prev: NetInfo? = null

    fun start() {
        g.scope.launch {
            g.network.info.distinctUntilChanged { a, b ->
                a.type == b.type && a.ssid == b.ssid && a.roaming == b.roaming && a.dns == b.dns && a.security == b.security
            }.collect { info ->
                try { onChange(prev, info) } catch (_: Exception) {}
                prev = info
            }
        }
        // Periodic usage checks
        g.scope.launch(Dispatchers.IO) {
            delay(30_000)
            var n = 0
            while (isActive) {
                try {
                    checkDataPlan()
                    if (n % 5 == 0) checkSpikes()
                } catch (_: Exception) {}
                n++
                delay(60_000)
            }
        }
    }

    private suspend fun onChange(old: NetInfo?, info: NetInfo) {
        val s = g.prefs.value
        if (!s.onboardingDone) return
        if (info.type == NetType.WIFI && info.ssid != null) {
            val ssid = info.ssid
            val known = g.db.wifiNetworks().get(ssid)
            if (known == null) {
                g.db.wifiNetworks().upsert(WifiNetwork(ssid, info.security, info.bssid ?: ""))
                if (s.alertNetworkChange && old != null) {
                    g.alerts.raise(AlertType.NETWORK, "Joined a new Wi-Fi network", "Connected to \"$ssid\" (${info.securityLabel}) for the first time.", dedupeMs = 60_000)
                }
            } else {
                if (s.alertUnsecuredWifi && known.security >= 0 && info.security >= 0 && known.security != info.security && !known.trusted) {
                    g.alerts.raise(AlertType.WIFI_SECURITY, "Possible evil twin: \"$ssid\"",
                        "This network previously used ${NetInfo(security = known.security).securityLabel} but now uses ${info.securityLabel}. Someone may be impersonating it.",
                        dedupeMs = 3_600_000)
                }
                val bssids = (known.bssids.split(',').filter { it.isNotBlank() } + listOfNotNull(info.bssid)).distinct().takeLast(20)
                g.db.wifiNetworks().upsert(known.copy(lastSeen = System.currentTimeMillis(), bssids = bssids.joinToString(","),
                    security = if (info.security >= 0) info.security else known.security))
            }
            if (s.alertUnsecuredWifi && info.unsecured && old?.ssid != ssid) {
                g.alerts.raise(AlertType.WIFI_SECURITY, "Unsecured Wi-Fi", "\"$ssid\" is ${info.securityLabel}. Others nearby can see unencrypted traffic.", dedupeMs = 12 * 3_600_000L)
            }
            if (s.autoProfiles) g.profiles.autoSwitch(ssid)
        } else if (s.autoProfiles && old?.type == NetType.WIFI) {
            g.profiles.autoSwitch(null)
        }
        if (s.alertRoaming && info.type == NetType.MOBILE && info.roaming && old?.roaming != true) {
            g.alerts.raise(AlertType.ROAMING, "You are roaming", "Mobile data is roaming. Apps blocked for roaming can't connect.", dedupeMs = 6 * 3_600_000L)
        }
        if (s.alertNetworkChange && old != null && old.type == info.type && old.ssid == info.ssid && old.dns.isNotEmpty() && info.dns.isNotEmpty() && old.dns.toSet() != info.dns.toSet()) {
            g.alerts.raise(AlertType.NETWORK, "DNS servers changed", "On ${info.label} the DNS servers changed from ${old.dns.joinToString()} to ${info.dns.joinToString()}.", dedupeMs = 600_000)
        }
    }

    private suspend fun mobileCycleUsage(): Long {
        val s = g.prefs.value
        val start = Time.cycleStart(s.cycleStartDay)
        if (g.usage.hasAccess()) {
            val (rx, tx) = g.usage.device(start, System.currentTimeMillis(), android.net.ConnectivityManager.TYPE_MOBILE)
            if (rx + tx > 0) return rx + tx
        }
        return g.db.traffic().dailySince(start).filter { it.network == 1 }.sumOf { it.rx + it.tx }
    }

    suspend fun checkDataPlan() {
        val s = g.prefs.value
        if (!s.planEnabled) { g.rules.planExceeded = false; return }
        val used = mobileCycleUsage()
        val limit = s.planLimitMb * 1024 * 1024
        val start = Time.cycleStart(s.cycleStartDay)
        val pct = if (limit > 0) used * 100 / limit else 0
        g.rules.planExceeded = used >= limit
        if (!s.alertDataLimit) return
        if (pct >= 100 && g.db.alerts().countRecent(AlertType.DATA_LIMIT, "plan-limit", start) == 0) {
            g.alerts.raise(AlertType.DATA_LIMIT, "Data plan limit reached", "You've used ${Fmt.bytes(used)} of ${Fmt.bytes(limit)} this cycle." +
                if (s.planAutoBlock) " Mobile data is now blocked for apps." else "", "plan-limit")
        } else if (pct >= s.planWarnPercent && g.db.alerts().countRecent(AlertType.DATA_LIMIT, "plan-warn", start) == 0) {
            g.alerts.raise(AlertType.DATA_LIMIT, "$pct% of your data plan used", "${Fmt.bytes(used)} of ${Fmt.bytes(limit)} used this cycle.", "plan-warn")
        }
    }

    private suspend fun checkSpikes() {
        val s = g.prefs.value
        if (!s.alertSpike && !s.alertBackgroundHeavy) return
        val now = System.currentTimeMillis()
        val threshold = s.spikeThresholdMb * 1024L * 1024
        if (g.usage.hasAccess()) {
            val usage = g.usage.appUsage(now - 3_600_000, now)
            for ((uid, u) in usage) {
                val app = g.apps.forUid(uid)
                if (s.alertSpike && u.total > threshold) {
                    g.alerts.raise(AlertType.SPIKE, "Data spike: ${app.label}", "${app.label} used ${Fmt.bytes(u.total)} in the last hour.", app.packageName, dedupeMs = 3 * 3_600_000L)
                } else if (s.alertBackgroundHeavy && u.background > threshold / 2) {
                    g.alerts.raise(AlertType.BACKGROUND, "Heavy background use: ${app.label}", "${app.label} used ${Fmt.bytes(u.background)} in the background in the last hour.", app.packageName, dedupeMs = 6 * 3_600_000L)
                }
            }
        } else {
            for (a in g.db.traffic().appsBetween(now - 3_600_000, now)) {
                if (s.alertSpike && a.rx + a.tx > threshold) {
                    g.alerts.raise(AlertType.SPIKE, "Data spike: ${g.apps.label(a.packageName)}", "${g.apps.label(a.packageName)} used ${Fmt.bytes(a.rx + a.tx)} in the last hour.", a.packageName, dedupeMs = 3 * 3_600_000L)
                }
            }
        }
    }
}

/** Looks up the country of remote IPs (opt-in, online). Results are cached in the database. */
class GeoIpResolver(private val g: Graph) {
    private val cache = ConcurrentHashMap<String, String>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val queue = Channel<String>(Channel.UNLIMITED)

    fun start() {
        g.scope.launch(Dispatchers.IO) {
            g.db.geo().all().forEach { gi -> gi.countryCode?.let { cache[gi.ip] = it } }
            for (ip in queue) {
                if (!g.prefs.value.geoIpOnline) { queued.remove(ip); continue }
                if (!cache.containsKey(ip)) {
                    val info = fetch(ip)
                    if (info != null) {
                        g.db.geo().upsert(info)
                        info.countryCode?.let { cc -> cache[ip] = cc; g.db.connections().setCountry(ip, cc) }
                    }
                    delay(1200)
                }
                queued.remove(ip)
            }
        }
    }

    fun cachedCountry(ip: String): String? = cache[ip]

    fun enqueue(ip: String) {
        if (!g.prefs.value.geoIpOnline || cache.containsKey(ip) || !queued.add(ip)) return
        val addr = try { InetAddress.getByName(ip) } catch (_: Exception) { return }
        if (!isPublicAddress(addr)) { queued.remove(ip); return }
        queue.trySend(ip)
    }

    /** Re-queues recent destinations that have no country yet (after enabling the feature). */
    fun backfill() {
        g.scope.launch(Dispatchers.IO) {
            g.db.connections().distinctIps(System.currentTimeMillis() - 86_400_000).forEach { enqueue(it) }
        }
    }

    suspend fun lookup(ip: String): GeoInfo? = g.db.geo().get(ip) ?: fetch(ip)?.also { g.db.geo().upsert(it) }

    private fun fetch(ip: String): GeoInfo? {
        try {
            val j = JSONObject(get("https://ipwho.is/$ip"))
            if (j.optBoolean("success")) {
                val conn = j.optJSONObject("connection")
                return GeoInfo(ip, j.optString("country_code").ifEmpty { null }, j.optString("country").ifEmpty { null },
                    j.optString("city").ifEmpty { null }, j.optDouble("latitude", 0.0), j.optDouble("longitude", 0.0),
                    conn?.optString("org")?.ifEmpty { conn.optString("isp") })
            }
        } catch (_: Exception) {}
        try {
            val j = JSONObject(get("https://ipinfo.io/$ip/json"))
            val loc = j.optString("loc").split(',')
            return GeoInfo(ip, j.optString("country").ifEmpty { null }, j.optString("country").ifEmpty { null }, j.optString("city").ifEmpty { null },
                loc.getOrNull(0)?.toDoubleOrNull() ?: 0.0, loc.getOrNull(1)?.toDoubleOrNull() ?: 0.0, j.optString("org").ifEmpty { null })
        } catch (_: Exception) {}
        return null
    }

    companion object {
        fun get(url: String): String {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 6000
            c.setRequestProperty("User-Agent", "NetSentinel/1.0")
            return c.inputStream.bufferedReader().use { it.readText() }
        }
    }
}

/** Named sets of firewall rules and settings that can be switched manually or by Wi-Fi network. */
class ProfileManager(private val g: Graph) {
    private val json = Json { ignoreUnknownKeys = true }

    fun start() {
        g.scope.launch(Dispatchers.IO) {
            if (g.db.profiles().all().isEmpty()) {
                val home = g.db.profiles().insert(Profile(name = "Default", icon = "home"))
                g.db.profiles().insert(Profile(name = "Strict", icon = "lock", lockdown = false, blockTrackers = true, blockAds = true, screenOffBlockAll = true, newAppPolicy = NewAppPolicy.ASK.name))
                g.db.profiles().insert(Profile(name = "Travel", icon = "flight", blockTrackers = true, blockAds = true, newAppPolicy = NewAppPolicy.BLOCK.name))
                g.prefs.update { it.copy(activeProfileId = home) }
            }
        }
    }

    suspend fun saveCurrentInto(p: Profile) {
        val s = g.prefs.value
        val rules = g.db.appRules().all()
        g.db.profiles().upsert(p.copy(rulesJson = json.encodeToString(rules), lockdown = s.lockdown, blockTrackers = s.blockTrackers,
            blockAds = s.blockAds, screenOffBlockAll = s.screenOffBlockAll, newAppPolicy = s.newAppPolicy.name))
    }

    suspend fun activate(p: Profile) {
        // Remember the outgoing profile's state first.
        g.db.profiles().get(g.prefs.value.activeProfileId)?.let { if (it.id != p.id) saveCurrentInto(it) }
        val rules: List<AppRule> = try { json.decodeFromString(p.rulesJson) } catch (_: Exception) { emptyList() }
        if (rules.isNotEmpty()) {
            g.db.appRules().clear()
            g.db.appRules().upsertAll(rules)
        }
        g.prefs.update {
            it.copy(activeProfileId = p.id, lockdown = p.lockdown, blockTrackers = p.blockTrackers, blockAds = p.blockAds,
                screenOffBlockAll = p.screenOffBlockAll,
                newAppPolicy = runCatching { NewAppPolicy.valueOf(p.newAppPolicy) }.getOrDefault(NewAppPolicy.ALLOW))
        }
    }

    suspend fun autoSwitch(ssid: String?) {
        val all = g.db.profiles().all()
        val target = if (ssid != null) all.firstOrNull { it.autoSsid == ssid } else null
        val current = all.firstOrNull { it.id == g.prefs.value.activeProfileId }
        if (target != null && target.id != current?.id) {
            activate(target)
            g.alerts.raise(AlertType.SYSTEM, "Profile switched to ${target.name}", "Connected to \"$ssid\".", notify = false)
        } else if (target == null && current?.autoSsid != null) {
            all.firstOrNull { it.autoSsid == null }?.let { activate(it) }
        }
    }
}
