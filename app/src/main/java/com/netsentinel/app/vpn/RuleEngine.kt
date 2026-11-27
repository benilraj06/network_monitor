package com.netsentinel.app.vpn

import com.netsentinel.app.Graph
import com.netsentinel.app.data.NewAppPolicy
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.data.db.DomainRule
import com.netsentinel.app.data.db.NetScope
import com.netsentinel.app.data.db.RuleType
import com.netsentinel.app.net.NetType
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

enum class Verdict { ALLOW, BLOCK, PENDING }

data class Decision(val verdict: Verdict, val reason: String, val category: String? = null) {
    val allowed get() = verdict == Verdict.ALLOW
}

private class CompiledRule(val rule: DomainRule) {
    val value = rule.value.trim().lowercase().removePrefix("*.")
    var net: ByteArray? = null
    var prefix = 0
    var portLo = 0
    var portHi = 0

    init {
        when (rule.type) {
            RuleType.CIDR -> try {
                val parts = value.split('/')
                net = InetAddress.getByName(parts[0]).address
                prefix = parts.getOrNull(1)?.toInt() ?: (net!!.size * 8)
            } catch (_: Exception) { net = null }
            RuleType.PORT -> {
                val p = value.split('-')
                portLo = p[0].trim().toIntOrNull() ?: -1
                portHi = p.getOrNull(1)?.trim()?.toIntOrNull() ?: portLo
            }
        }
    }

    fun matches(host: String?, ip: InetAddress?, port: Int, cc: String?, net: NetType, ssid: String?): Boolean {
        if (!rule.enabled) return false
        if (rule.expiresAt > 0 && rule.expiresAt < System.currentTimeMillis()) return false
        if (rule.netScope == NetScope.WIFI && net != NetType.WIFI) return false
        if (rule.netScope == NetScope.MOBILE && net != NetType.MOBILE) return false
        if (rule.ssid != null && rule.ssid != ssid) return false
        return when (rule.type) {
            RuleType.DOMAIN -> host != null && (host == value || host.endsWith(".$value"))
            RuleType.IP -> ip?.hostAddress == value
            RuleType.CIDR -> ip != null && this.net != null && cidr(ip.address)
            RuleType.PORT -> port in portLo..portHi
            RuleType.COUNTRY -> cc != null && cc.equals(value, true)
            else -> false
        }
    }

    private fun cidr(a: ByteArray): Boolean {
        val n = net ?: return false
        if (a.size != n.size) return false
        var bits = prefix
        var i = 0
        while (bits > 0 && i < a.size) {
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((a[i].toInt() and mask) != (n[i].toInt() and mask)) return false
            bits -= 8; i++
        }
        return true
    }
}

/**
 * Decides whether a connection or DNS query is allowed. All lookups use in-memory snapshots so the
 * forwarder thread never blocks on the database.
 */
class RuleEngine(private val g: Graph) {
    @Volatile private var appRules: Map<String, AppRule> = emptyMap()
    @Volatile private var appDomainRules: Map<String, List<CompiledRule>> = emptyMap()
    @Volatile private var globalRules: List<CompiledRule> = emptyList()
    @Volatile var planExceeded = false
    @Volatile var version = 0L; private set
    private val seenThisRun = ConcurrentHashMap.newKeySet<String>()

    fun start() {
        g.scope.launch {
            combine(g.db.appRules().observeAll(), g.db.domainRules().observeAll(), g.prefs.flow) { a, d, _ -> a to d }
                .collect { (apps, domains) ->
                    appRules = apps.associateBy { it.packageName }
                    val compiled = domains.map { CompiledRule(it) }
                    globalRules = compiled.filter { it.rule.packageName == null }
                    appDomainRules = compiled.filter { it.rule.packageName != null }.groupBy { it.rule.packageName!! }
                    version++
                    g.onRulesChanged()
                }
        }
    }

    fun ruleFor(pkg: String): AppRule? = appRules[pkg]
    fun bypassPackages(): List<String> = appRules.values.filter { it.bypassVpn }.map { it.packageName }

    private fun matchDomainRules(pkg: String, host: String?, ip: InetAddress?, port: Int, cc: String?): Decision? {
        val net = g.network.info.value
        val app = appDomainRules[pkg]
        if (app != null) {
            val hits = app.filter { it.matches(host, ip, port, cc, net.type, net.ssid) }
            if (hits.isNotEmpty()) {
                val block = hits.firstOrNull { !it.rule.allow }
                return if (block != null) Decision(Verdict.BLOCK, "App rule: ${RuleType.label(block.rule.type)} ${block.rule.value}")
                else Decision(Verdict.ALLOW, "App rule: allow ${hits.first().rule.value}")
            }
        }
        val hits = globalRules.filter { it.matches(host, ip, port, cc, net.type, net.ssid) }
        if (hits.isNotEmpty()) {
            val block = hits.firstOrNull { !it.rule.allow }
            return if (block != null) Decision(Verdict.BLOCK, "Global rule: ${RuleType.label(block.rule.type)} ${block.rule.value}")
            else Decision(Verdict.ALLOW, "Global rule: allow ${hits.first().rule.value}")
        }
        return null
    }

    /** DNS stage: only domain level checks. App-level blocking happens when the app actually connects. */
    fun decideDns(uid: Int, pkg: String, qname: String): Decision {
        matchDomainRules(pkg, qname, null, 53, null)?.let { if (it.verdict == Verdict.BLOCK || it.verdict == Verdict.ALLOW) return it }
        val cat = g.blocklists.lookup(qname)
        if (cat != null) return Decision(Verdict.BLOCK, "Blocklist: $cat", cat)
        return Decision(Verdict.ALLOW, "")
    }

    fun decide(uid: Int, pkg: String, proto: Int, ip: InetAddress, port: Int, host: String?): Decision {
        if (pkg == g.context.packageName) return Decision(Verdict.ALLOW, "Self")
        val s = g.prefs.value
        val now = System.currentTimeMillis()
        noteSeen(pkg, uid)
        val rule = appRules[pkg]
        val app = g.apps.forPackage(pkg)
        val system = app?.system ?: (uid < 10000)
        val cc = g.geo.cachedCountry(ip.hostAddress ?: "")

        // 1. Explicit domain / IP / port / country rules
        matchDomainRules(pkg, host, ip, port, cc)?.let { return it }

        // 2. Blocklists (trackers, ads, malware)
        val cat = host?.let { g.blocklists.lookup(it) }
        if (cat != null) return Decision(Verdict.BLOCK, "Blocklist: $cat", cat)

        // 3. Country blocking
        if (cc != null && cc.uppercase() in s.blockedCountries) return Decision(Verdict.BLOCK, "Country blocked: $cc")

        if (proto == PROTO_UDP && port == 443 && s.blockQuic) return Decision(Verdict.BLOCK, "QUIC blocked")

        // 4. Temporary allow beats app-level blocks
        if (rule != null && rule.tempAllowUntil > now) return Decision(Verdict.ALLOW, "Temporarily allowed")

        // 5. Lockdown: only whitelisted apps
        if (s.lockdown && rule?.lockdownAllowed != true) return Decision(Verdict.BLOCK, "Lockdown mode")

        val net = g.network.info.value
        // 6. Data plan auto-block
        if (planExceeded && s.planAutoBlock && net.type == NetType.MOBILE && !system) return Decision(Verdict.BLOCK, "Data plan limit reached")

        // 7. Per-network app rules
        if (rule != null) {
            if (net.type == NetType.MOBILE && net.roaming && rule.blockRoaming) return Decision(Verdict.BLOCK, "Blocked while roaming")
            if (net.type == NetType.MOBILE && rule.blockMobile) return Decision(Verdict.BLOCK, "Blocked on mobile data")
            if ((net.type == NetType.WIFI || net.type == NetType.ETHERNET) && rule.blockWifi) return Decision(Verdict.BLOCK, "Blocked on Wi-Fi")
        }

        // 8. Screen off
        if (!g.network.screenOn.value && (rule?.blockScreenOff == true || (s.screenOffBlockAll && !system))) {
            return Decision(Verdict.BLOCK, "Blocked while screen off")
        }

        // 9. Apps without a decision
        if (!system && (rule == null || !rule.decided)) {
            when (s.newAppPolicy) {
                NewAppPolicy.ASK -> {
                    g.prompts.request(pkg, uid, host ?: ip.hostAddress ?: "", port, proto, false)
                    return Decision(Verdict.PENDING, "Waiting for your decision")
                }
                NewAppPolicy.BLOCK -> {
                    g.prompts.request(pkg, uid, host ?: ip.hostAddress ?: "", port, proto, true)
                    return Decision(Verdict.BLOCK, "New app blocked")
                }
                NewAppPolicy.ALLOW -> {}
            }
        }
        return Decision(Verdict.ALLOW, "Allowed")
    }

    private fun noteSeen(pkg: String, uid: Int) {
        if (appRules.containsKey(pkg) || !seenThisRun.add(pkg)) return
        g.scope.launch {
            if (g.db.appRules().get(pkg) == null) {
                g.db.appRules().upsert(AppRule(packageName = pkg, uid = uid, lastSeen = System.currentTimeMillis()))
                g.alerts.newApp(pkg)
            }
        }
    }
}
