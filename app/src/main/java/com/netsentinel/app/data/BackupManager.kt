package com.netsentinel.app.data

import android.content.Context
import android.net.Uri
import com.netsentinel.app.Graph
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.data.db.Blocklist
import com.netsentinel.app.data.db.DomainRule
import com.netsentinel.app.data.db.Profile
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.PcapWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class BackupFile(
    val version: Int = 1,
    val created: Long = System.currentTimeMillis(),
    val settings: Settings,
    val appRules: List<AppRule>,
    val domainRules: List<DomainRule>,
    val profiles: List<Profile>,
    val blocklists: List<Blocklist>,
)

class BackupManager(private val g: Graph) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun exportTo(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val b = BackupFile(
            settings = g.prefs.value,
            appRules = g.db.appRules().all(),
            domainRules = g.db.domainRules().all(),
            profiles = g.db.profiles().all(),
            blocklists = g.db.blocklists().all().filter { !it.builtin },
        )
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.encodeToString(b).toByteArray()) }
    }

    suspend fun importFrom(ctx: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: return@withContext 0
        val b = json.decodeFromString<BackupFile>(text)
        g.db.appRules().clear()
        g.db.appRules().upsertAll(b.appRules)
        g.db.domainRules().clear()
        g.db.domainRules().insertAll(b.domainRules.map { it.copy(id = 0) })
        val existing = g.db.blocklists().all().map { it.url }.toSet()
        b.blocklists.filter { it.url !in existing }.forEach { g.db.blocklists().insert(it.copy(id = 0, entries = 0, updatedAt = 0)) }
        b.profiles.forEach { g.db.profiles().upsert(it) }
        g.prefs.update { b.settings.copy(onboardingDone = true, firewallEnabled = it.firewallEnabled) }
        b.appRules.size + b.domainRules.size
    }

    /** Domain rules only, one per line ("block example.com" / "allow example.com"). */
    suspend fun exportRules(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val lines = g.db.domainRules().all().joinToString("\n") { r ->
            "${if (r.allow) "allow" else "block"} ${r.value}${r.packageName?.let { " app=$it" } ?: ""}"
        }
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(lines.toByteArray()) }
    }

    suspend fun importRules(ctx: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: return@withContext 0
        var n = 0
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split(Regex("\\s+"))
            val allow = parts[0].equals("allow", true)
            val value = if (parts[0].equals("allow", true) || parts[0].equals("block", true)) parts.getOrNull(1) else parts[0]
            val domain = value?.let { com.netsentinel.app.vpn.BlocklistManager.parseLine(it) ?: it } ?: return@forEach
            val app = parts.firstOrNull { it.startsWith("app=") }?.removePrefix("app=")
            g.db.domainRules().insert(DomainRule(packageName = app, value = domain, allow = allow))
            n++
        }
        n
    }

    suspend fun exportConnectionsCsv(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val rows = g.db.connections().since(0)
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
            w.write("time,app,package,protocol,destination_ip,port,host,country,allowed,reason,category,encrypted,bytes_in,bytes_out\n")
            for (r in rows) {
                w.write(listOf(df.format(Date(r.time)), g.apps.label(r.packageName), r.packageName, Fmt.proto(r.protocol), r.dstIp,
                    r.dstPort, r.host ?: "", r.country ?: "", r.allowed, r.reason, r.category ?: "", r.encrypted ?: "", r.bytesIn, r.bytesOut)
                    .joinToString(",") { csv(it.toString()) })
                w.write("\n")
            }
        }
    }

    suspend fun exportDnsCsv(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val rows = g.db.dns().since(0)
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
            w.write("time,app,package,query,type,answers,blocked,category,doh\n")
            for (r in rows) {
                w.write(listOf(df.format(Date(r.time)), g.apps.label(r.packageName), r.packageName, r.qname,
                    com.netsentinel.app.vpn.DnsType.name(r.qtype), r.answers, r.blocked, r.category ?: "", r.viaDoh)
                    .joinToString(",") { csv(it.toString()) })
                w.write("\n")
            }
        }
    }

    suspend fun exportUsageCsv(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val rows = g.db.traffic().dailySince(0)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
            w.write("day,network,rx_bytes,tx_bytes\n")
            for (r in rows) w.write("${df.format(Date(r.day))},${if (r.network == 1) "mobile" else "wifi"},${r.rx},${r.tx}\n")
        }
    }

    suspend fun exportPcap(ctx: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val f = PcapWriter.file(ctx)
        if (!f.exists()) return@withContext false
        ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        true
    }

    private fun csv(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"${s.replace("\"", "\"\"")}\"" else s
}
