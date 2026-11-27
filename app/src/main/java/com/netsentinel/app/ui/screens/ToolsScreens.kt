package com.netsentinel.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.tools.Hop
import com.netsentinel.app.tools.IpInfo
import com.netsentinel.app.tools.NetTools
import com.netsentinel.app.tools.PortResult
import com.netsentinel.app.tools.SpeedProgress
import com.netsentinel.app.tools.DnsResult
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.Perms
import com.netsentinel.app.ui.components.IconBadge
import com.netsentinel.app.ui.components.KeyValueRow
import com.netsentinel.app.ui.components.LabeledValue
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.NsTopBar
import com.netsentinel.app.ui.components.Pill
import com.netsentinel.app.ui.components.SpeedGauge
import com.netsentinel.app.ui.components.UsageBar
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.DnsType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class ToolDef(val id: String, val title: String, val sub: String, val icon: ImageVector)

private val TOOLS = listOf(
    ToolDef("speed", "Speed test", "Download, upload, latency", Icons.Default.Speed),
    ToolDef("ping", "Ping", "Reachability and latency", Icons.Default.NetworkCheck),
    ToolDef("trace", "Traceroute", "Every hop to a host", Icons.Default.Route),
    ToolDef("dns", "DNS lookup", "Query any record type", Icons.Default.Dns),
    ToolDef("whois", "WHOIS", "Domain & IP ownership", Icons.Default.ManageSearch),
    ToolDef("ports", "Port scanner", "Open services on a host", Icons.Default.Lan),
    ToolDef("ip", "IP information", "Your public IP and ISP", Icons.Default.Public),
    ToolDef("wifi", "Wi-Fi details", "Signal, channel, security", Icons.Default.Wifi),
)

@Composable
fun ToolsScreen(nav: NavHostController) {
    val ns = LocalNs.current
    val tints = listOf(ns.download, ns.wifi, ns.upload, ns.allowed, ns.warning, ns.mobile, ns.download, ns.wifi)
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar("Network tools", onBack = { nav.popBackStack() }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(TOOLS.size) { i ->
                val t = TOOLS[i]
                NsCard(onClick = { nav.navigate("tool/${t.id}") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(t.icon, tints[i], 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column { Text(t.title, style = MaterialTheme.typography.titleSmall); Text(t.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
fun ToolScreen(nav: NavHostController, id: String) {
    val def = TOOLS.firstOrNull { it.id == id } ?: TOOLS[1]
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar(def.title, onBack = { nav.popBackStack() }) }) { pad ->
        Column(Modifier.padding(top = pad.calculateTopPadding())) {
            when (id) {
                "speed" -> SpeedTestTool()
                "ping" -> PingTool()
                "trace" -> TraceTool()
                "dns" -> DnsTool()
                "whois" -> WhoisTool()
                "ports" -> PortsTool()
                "ip" -> IpTool()
                "wifi" -> WifiTool()
            }
        }
    }
}

@Composable
private fun HostInput(value: String, onChange: (String) -> Unit, running: Boolean, label: String = "Host or IP", onRun: () -> Unit, onStop: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, onChange, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { if (!running) onRun() }))
        Spacer(Modifier.width(10.dp))
        if (running && onStop != null) Button(onClick = onStop) { Icon(Icons.Default.Stop, null) }
        else Button(onClick = onRun, enabled = !running && value.isNotBlank()) {
            if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.PlayArrow, null)
        }
    }
}

private fun prefill(default: String) = ToolPrefill.value?.also { ToolPrefill.value = null } ?: default

@Composable
private fun SpeedTestTool() {
    val ns = LocalNs.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var p by remember { mutableStateOf<SpeedProgress?>(null) }
    val net by App.graph.network.info.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            val cur = p
            val mbps = (cur?.mbps ?: 0.0) / 1_000_000
            val color = if (cur?.phase == "Upload") ns.upload else ns.download
            SpeedGauge((mbps / 300.0).toFloat().coerceIn(0f, 1f).let { kotlin.math.sqrt(it) }, color, size = 240.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(String.format("%.1f", if (cur?.done == true) (cur.download ?: 0.0) / 1_000_000 else mbps), style = MaterialTheme.typography.displaySmall)
                    Text("Mbps", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(cur?.phase ?: "Ready", style = MaterialTheme.typography.labelLarge, color = color)
                }
            }
        }
        item {
            Button(onClick = {
                if (job?.isActive == true) { job?.cancel(); return@Button }
                p = null
                job = scope.launch { NetTools.speedTest().collect { p = it } }
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (job?.isActive == true) "Stop" else if (p?.done == true) "Test again" else "Start test") }
        }
        item {
            NsCard {
                Row {
                    LabeledValue("Ping", p?.pingMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                    LabeledValue("Jitter", p?.jitterMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    LabeledValue("Download", p?.download?.let { Fmt.mbps(it) } ?: if (p?.phase == "Download") Fmt.mbps(p!!.mbps) else "—", Modifier.weight(1f), ns.download)
                    LabeledValue("Upload", p?.upload?.let { Fmt.mbps(it) } ?: if (p?.phase == "Upload") Fmt.mbps(p!!.mbps) else "—", Modifier.weight(1f), ns.upload)
                }
                Spacer(Modifier.height(8.dp))
                Text("On ${net.label} · server: Cloudflare", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (net.type == com.netsentinel.app.net.NetType.MOBILE) Text("A test uses roughly 50–300 MB of mobile data.", style = MaterialTheme.typography.labelSmall, color = ns.warning)
            }
        }
    }
}

@Composable
private fun TerminalOutput(lines: List<String>) {
    NsCard(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            lines.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp) }
            if (lines.isEmpty()) Text("Results will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun PingTool() {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(prefill("1.1.1.1")) }
    val lines = remember { mutableStateListOf<String>() }
    var job by remember { mutableStateOf<Job?>(null) }
    val times = lines.mapNotNull { Regex("time=([0-9.]+)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
    Column {
        HostInput(host, { host = it }, job?.isActive == true, onRun = {
            lines.clear()
            job = scope.launch { try { NetTools.ping(host.trim(), 10).collect { lines.add(it) } } catch (e: Exception) { lines.add("Error: ${e.message}") } }
        }, onStop = { job?.cancel() })
        if (times.isNotEmpty()) {
            NsCard(Modifier.padding(horizontal = 16.dp)) {
                Row {
                    LabeledValue("Min", "%.1f ms".format(times.min()), Modifier.weight(1f))
                    LabeledValue("Avg", "%.1f ms".format(times.average()), Modifier.weight(1f))
                    LabeledValue("Max", "%.1f ms".format(times.max()), Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        TerminalOutput(lines)
    }
}

@Composable
private fun TraceTool() {
    val ns = LocalNs.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(prefill("google.com")) }
    val hops = remember { mutableStateListOf<Hop>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LazyColumn {
        item {
            HostInput(host, { host = it }, job?.isActive == true, onRun = {
                hops.clear(); error = null
                job = scope.launch { try { NetTools.traceroute(host.trim()).collect { hops.add(it) } } catch (e: Exception) { error = e.message } }
            }, onStop = { job?.cancel() })
            error?.let { Text(it, color = ns.blocked, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        items(hops) { h ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${h.ttl}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(32.dp), color = if (h.reached) ns.allowed else MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(h.ip ?: "* * *", style = MaterialTheme.typography.bodyMedium)
                    h.host?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Text(h.ms?.let { "$it ms" } ?: "timeout", style = MaterialTheme.typography.labelLarge, color = if (h.ms == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun DnsTool() {
    val ns = LocalNs.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(prefill("example.com")) }
    var type by remember { mutableStateOf("A") }
    var server by remember { mutableStateOf("1.1.1.1") }
    var running by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<DnsResult>>(emptyList()) }
    val net by App.graph.network.info.collectAsStateWithLifecycle()
    LazyColumn {
        item {
            HostInput(host, { host = it }, running, "Domain", onRun = {
                running = true
                scope.launch {
                    val servers = listOf(server) + if (server == "1.1.1.1") listOf("8.8.8.8") + net.dns.take(1) else emptyList()
                    results = servers.distinct().map { NetTools.dns(host.trim(), DnsType.fromName(type), it) }
                    running = false
                }
            })
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("A", "AAAA", "CNAME", "MX", "TXT", "NS", "SOA", "PTR", "SRV", "HTTPS").forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t) }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("1.1.1.1", "8.8.8.8", "9.9.9.9") + net.dns.take(1)).distinct().forEach { s -> FilterChip(server == s, { server = s }, label = { Text(if (s in net.dns) "$s (network)" else s) }) }
            }
            Spacer(Modifier.height(8.dp))
        }
        items(results) { r ->
            NsCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("@${r.server}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (r.error == null) Pill("${r.ms} ms", MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                when {
                    r.error != null -> Text(r.error, color = ns.blocked)
                    r.message == null -> Text("Malformed response", color = ns.blocked)
                    r.message.rcode == 3 -> Text("NXDOMAIN — the domain does not exist", color = ns.warning)
                    r.message.answers.isEmpty() -> Text("No records", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> r.message.answers.forEach { a ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(DnsType.name(a.type), Modifier.width(60.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(a.data, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                Text("${a.name} · TTL ${a.ttl}s", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        if (results.size > 1) item {
            val sets = results.mapNotNull { it.message?.answers?.map { a -> a.data }?.toSet() }
            if (sets.size > 1 && sets.distinct().size > 1) Text("Servers returned different answers. That's normal for CDNs, but can also indicate DNS tampering.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = ns.warning)
        }
    }
}

@Composable
private fun WhoisTool() {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf(prefill("example.com")) }
    var running by remember { mutableStateOf(false) }
    var out by remember { mutableStateOf("") }
    LazyColumn {
        item {
            HostInput(q, { q = it }, running, "Domain or IP", onRun = {
                running = true
                scope.launch { out = NetTools.whois(q.trim()); running = false }
            })
            val lines = out.lines().filter { it.isNotBlank() && !it.startsWith("%") && !it.startsWith(">>>") && !it.startsWith("#") }
            val key = listOf("Registrar:", "Creation Date:", "Registry Expiry Date:", "Registrant Organization:", "Registrant Country:", "OrgName:", "Organization:", "Country:", "NetRange:", "CIDR:", "netname:", "descr:", "country:", "org-name:")
            val highlights = lines.filter { l -> key.any { l.trim().startsWith(it, true) } }.distinct().take(12)
            if (highlights.isNotEmpty()) {
                NsCard(Modifier.padding(horizontal = 16.dp)) {
                    highlights.forEach { l -> KeyValueRow(l.substringBefore(':').trim(), l.substringAfter(':').trim()) }
                }
                Spacer(Modifier.height(12.dp))
            }
            TerminalOutput(lines)
        }
    }
}

@Composable
private fun PortsTool() {
    val ns = LocalNs.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(prefill(App.graph.network.info.value.gateway ?: "192.168.1.1")) }
    val results = remember { mutableStateListOf<PortResult>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var full by remember { mutableStateOf(false) }
    val ports = if (full) (1..1024).toList() + NetTools.COMMON_PORTS.filter { it > 1024 } else NetTools.COMMON_PORTS
    LazyColumn {
        item {
            HostInput(host, { host = it }, job?.isActive == true, onRun = {
                results.clear()
                job = scope.launch { try { NetTools.portScan(host.trim(), ports).collect { results.add(it) } } catch (e: Exception) { } }
            }, onStop = { job?.cancel() })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(!full, { full = false }, label = { Text("Common (${NetTools.COMMON_PORTS.size})") })
                FilterChip(full, { full = true }, label = { Text("1–1024 + common") })
            }
            if (results.isNotEmpty()) {
                Column(Modifier.padding(16.dp)) {
                    UsageBar(results.size.toFloat() / ports.size, MaterialTheme.colorScheme.primary, height = 6.dp)
                    Text("${results.size}/${ports.size} checked · ${results.count { it.open }} open", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Text("Only scan devices you own or are allowed to test.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
        items(results.filter { it.open }.sortedBy { it.port }) { r ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("OPEN", ns.allowed)
                Spacer(Modifier.width(12.dp))
                Text("${r.port}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
                Text(r.service ?: "unknown", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun IpTool() {
    val ns = LocalNs.current
    val scope = rememberCoroutineScope()
    val pre = remember { ToolPrefill.value.also { ToolPrefill.value = null } }
    var query by remember { mutableStateOf(pre ?: "") }
    var info by remember { mutableStateOf<IpInfo?>(null) }
    var running by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val net by App.graph.network.info.collectAsStateWithLifecycle()
    val settings by App.graph.prefs.flow.collectAsStateWithLifecycle()
    fun run() { running = true; failed = false; scope.launch { info = NetTools.publicIp(query.trim().ifBlank { null }); failed = info == null; running = false } }
    LaunchedEffect(Unit) { run() }
    LazyColumn {
        item { HostInput(query, { query = it }, running, "IP (blank = your public IP)", onRun = { run() }) }
        item {
            NsCard(Modifier.padding(horizontal = 16.dp)) {
                val i = info
                if (i == null) Text(if (failed) "Lookup failed. Check your connection." else "Looking up…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Text("${Fmt.flag(i.countryCode)} ${i.ip}", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow("Location", listOfNotNull(i.city, i.region, i.country).joinToString(", "))
                    KeyValueRow("Organisation", i.org ?: "—")
                    KeyValueRow("ISP", i.isp ?: "—")
                    KeyValueRow("Time zone", i.timezone ?: "—")
                    KeyValueRow("Coordinates", "%.3f, %.3f".format(i.lat, i.lon))
                }
            }
        }
        if (query.isBlank()) item {
            NsCard(Modifier.padding(16.dp)) {
                Text("DNS & privacy check", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                KeyValueRow("Network DNS", net.dns.joinToString().ifEmpty { "—" })
                KeyValueRow("Private DNS", net.privateDns ?: "Off")
                KeyValueRow("Firewall DNS", if (settings.dohEnabled) "Encrypted (${settings.dohProvider.label})" else "Plain, via network")
                Spacer(Modifier.height(6.dp))
                Text(if (settings.dohEnabled) "Your app DNS lookups are encrypted, so your ISP can't see which sites you look up." else
                    "Turn on encrypted DNS in Settings to hide your lookups from the network.", style = MaterialTheme.typography.bodySmall,
                    color = if (settings.dohEnabled) ns.allowed else ns.warning)
            }
        }
    }
}

@Composable
private fun WifiTool() {
    val ns = LocalNs.current
    val actions = LocalActions.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val net by App.graph.network.info.collectAsStateWithLifecycle()
    val networks by App.graph.db.wifiNetworks().observeAll().collectAsStateWithLifecycle(emptyList())
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!Perms.location(ctx)) item {
            NsCard(color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("Android needs location permission to show Wi-Fi names.", color = MaterialTheme.colorScheme.onSecondaryContainer)
                androidx.compose.material3.TextButton(onClick = { actions.requestLocation() }) { Text("Allow") }
            }
        }
        item {
            NsCard {
                if (net.type != com.netsentinel.app.net.NetType.WIFI) Text("Not connected to Wi-Fi.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Text(net.ssid ?: "Hidden network", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(4.dp))
                    Pill(net.securityLabel, if (net.unsecured) ns.blocked else ns.allowed)
                    Spacer(Modifier.height(12.dp))
                    val quality = ((net.rssi + 100) * 2).coerceIn(0, 100)
                    Text("Signal ${net.rssi} dBm · $quality%", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    UsageBar(quality / 100f, if (quality > 60) ns.allowed else if (quality > 30) ns.warning else ns.blocked)
                    Spacer(Modifier.height(12.dp))
                    KeyValueRow("Band / channel", "${net.band} · ch ${net.channel} (${net.frequencyMhz} MHz)")
                    KeyValueRow("Link speed", "${net.linkSpeedMbps} Mbps")
                    KeyValueRow("BSSID", net.bssid ?: "hidden")
                    KeyValueRow("IP address", "${net.ipv4 ?: "—"}/${net.prefix}")
                    KeyValueRow("Gateway", net.gateway ?: "—")
                    KeyValueRow("DNS", net.dns.joinToString().ifEmpty { "—" })
                    KeyValueRow("IPv6", if (net.hasIpv6) "Yes" else "No")
                    KeyValueRow("Metered", if (net.metered) "Yes" else "No")
                }
            }
        }
        if (networks.isNotEmpty()) item {
            NsCard {
                Text("Known networks", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                networks.take(20).forEach { w ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, null, tint = if (w.security == 0) ns.blocked else ns.wifi)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(w.ssid)
                            Text("${com.netsentinel.app.net.NetInfo(security = w.security).securityLabel} · ${w.bssids.split(',').count { it.isNotBlank() }} access points · last ${Fmt.ago(w.lastSeen)}",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
