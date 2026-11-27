package com.netsentinel.app.vpn

import android.content.Context
import com.netsentinel.app.data.Prefs
import com.netsentinel.app.data.db.AppDatabase
import com.netsentinel.app.data.db.Blocklist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Category {
    const val TRACKER = "tracker"
    const val ADS = "ads"
    const val MALWARE = "malware"
    val all = listOf(TRACKER, ADS, MALWARE)
    fun bit(c: String) = when (c) { TRACKER -> 1; ADS -> 2; MALWARE -> 4; else -> 1 }
    fun label(c: String?) = when (c) { TRACKER -> "Tracker"; ADS -> "Ads"; MALWARE -> "Malware/Phishing"; else -> "—" }
}

/**
 * Domain blocklists. Domains are kept in a HashMap (domain -> category bits) and matched against every
 * parent domain of a host name, so "ads.example.com" matches an entry for "example.com".
 */
class BlocklistManager(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) {
    @Volatile private var domains: HashMap<String, Int> = HashMap()
    private val _loaded = MutableStateFlow(0)
    val loadedCount: StateFlow<Int> = _loaded
    private val _updating = MutableStateFlow<Set<Long>>(emptySet())
    val updating: StateFlow<Set<Long>> = _updating
    private val dir = File(context.filesDir, "blocklists").apply { mkdirs() }

    fun start() {
        scope.launch(Dispatchers.IO) {
            seedDefaults()
            reload()
        }
    }

    private suspend fun seedDefaults() {
        if (db.blocklists().all().isNotEmpty()) return
        val defaults = listOf(
            Blocklist(name = "NetSentinel built-in", url = "builtin", category = Category.TRACKER, enabled = true, builtin = true),
            Blocklist(name = "Hagezi Light (ads & trackers)", url = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/light.txt", category = Category.TRACKER),
            Blocklist(name = "StevenBlack unified hosts", url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", category = Category.ADS),
            Blocklist(name = "Hagezi Threat Intelligence (mini)", url = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/tif.mini.txt", category = Category.MALWARE),
            Blocklist(name = "URLhaus malware hosts", url = "https://urlhaus.abuse.ch/downloads/hostfile/", category = Category.MALWARE),
            Blocklist(name = "Phishing Army", url = "https://phishing.army/download/phishing_army_blocklist.txt", category = Category.MALWARE),
        )
        defaults.forEach { db.blocklists().insert(it) }
    }

    suspend fun reload() = withContext(Dispatchers.IO) {
        val map = HashMap<String, Int>(64_000)
        // Built-in list from assets: "category domain" per line
        val lists = db.blocklists().all()
        if (lists.any { it.builtin && it.enabled }) {
            try {
                context.assets.open("blocklist_builtin.txt").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val t = line.trim()
                        if (t.isEmpty() || t.startsWith("#")) return@forEach
                        val parts = t.split(Regex("\\s+"))
                        if (parts.size >= 2) map.merge(parts[1].lowercase(), Category.bit(parts[0]), Int::or)
                    }
                }
            } catch (_: Exception) {}
        }
        for (l in lists) {
            if (l.builtin || !l.enabled) continue
            val f = File(dir, "${l.id}.txt")
            if (!f.exists()) continue
            val bit = Category.bit(l.category)
            f.bufferedReader().useLines { lines -> lines.forEach { map.merge(it, bit, Int::or) } }
        }
        domains = map
        _loaded.value = map.size
    }

    /** Returns the category of the first matching parent domain, honouring which categories are enabled. */
    fun lookup(host: String): String? {
        val s = prefs.value
        var mask = 0
        if (s.blockTrackers) mask = mask or 1
        if (s.blockAds) mask = mask or 2
        if (s.blockMalware) mask = mask or 4
        if (mask == 0) return null
        val d = domains
        var h = host.lowercase().trimEnd('.')
        while (true) {
            val bits = d[h]
            if (bits != null && bits and mask != 0) {
                val hit = bits and mask
                return when {
                    hit and 4 != 0 -> Category.MALWARE
                    hit and 1 != 0 -> Category.TRACKER
                    else -> Category.ADS
                }
            }
            val dot = h.indexOf('.')
            if (dot < 0 || dot == h.length - 1) return null
            h = h.substring(dot + 1)
            if (!h.contains('.')) return null // don't match bare TLDs
        }
    }

    /** Category regardless of enabled toggles, used for labelling traffic. */
    fun classify(host: String): String? {
        val d = domains
        var h = host.lowercase()
        while (h.contains('.')) {
            d[h]?.let { bits -> return if (bits and 4 != 0) Category.MALWARE else if (bits and 1 != 0) Category.TRACKER else Category.ADS }
            h = h.substringAfter('.')
        }
        return null
    }

    suspend fun update(list: Blocklist): Result<Int> = withContext(Dispatchers.IO) {
        if (list.builtin) return@withContext Result.success(0)
        _updating.value = _updating.value + list.id
        try {
            val conn = URL(list.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "NetSentinel/1.0")
            val tmp = File(dir, "${list.id}.tmp")
            var count = 0
            conn.inputStream.bufferedReader().useLines { lines ->
                tmp.bufferedWriter().use { w ->
                    lines.forEach { raw ->
                        val d = parseLine(raw) ?: return@forEach
                        w.write(d); w.write('\n'.code); count++
                    }
                }
            }
            tmp.renameTo(File(dir, "${list.id}.txt"))
            db.blocklists().upsert(list.copy(entries = count, updatedAt = System.currentTimeMillis()))
            reload()
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _updating.value = _updating.value - list.id
        }
    }

    suspend fun updateAll() {
        for (l in db.blocklists().all()) if (l.enabled && !l.builtin) update(l)
    }

    fun delete(list: Blocklist) {
        scope.launch(Dispatchers.IO) {
            File(dir, "${list.id}.txt").delete()
            db.blocklists().delete(list)
            reload()
        }
    }

    companion object {
        private val SKIP = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost", "ip6-loopback", "0.0.0.0")

        /** Accepts hosts-file lines ("0.0.0.0 domain"), adblock style ("||domain^") and plain domains. */
        fun parseLine(raw: String): String? {
            var line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return null
            if (line.startsWith("||")) line = line.removePrefix("||").substringBefore('^')
            val parts = line.split(Regex("\\s+"))
            val d = (if (parts.size >= 2) parts[1] else parts[0]).lowercase().trimEnd('.')
            if (d in SKIP || !d.contains('.') || d.any { it == '/' || it == '*' || it == ':' }) return null
            return d
        }
    }
}
