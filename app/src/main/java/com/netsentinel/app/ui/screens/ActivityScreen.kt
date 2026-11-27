package com.netsentinel.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stream
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.db.ConnectionLog
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.ChipRow
import com.netsentinel.app.ui.components.DotWorldMap
import com.netsentinel.app.ui.components.EmptyState
import com.netsentinel.app.ui.components.MapPoint
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.Pill
import com.netsentinel.app.ui.components.SearchField
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.UsageBar
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.Accounting
import com.netsentinel.app.vpn.Category
import com.netsentinel.app.vpn.DnsType
import com.netsentinel.app.vpn.FirewallVpnService

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(nav: NavHostController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val titles = listOf("Live", "Connections", "DNS", "Map")
    Column(Modifier.fillMaxSize()) {
        Text("Activity", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 12.dp, bottom = 8.dp))
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            titles.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when (tab) {
            0 -> LiveTab(nav)
            1 -> ConnectionsTab(nav)
            2 -> DnsTab(nav)
            else -> MapTab(nav)
        }
    }
}

@Composable
private fun FirewallOffHint() {
    val actions = LocalActions.current
    EmptyState(Icons.Default.Timeline, "Firewall is off", "Live connections and logs are recorded while the firewall runs.") {
        TextButton(onClick = { actions.setFirewall(true) }) { Text("Turn on firewall") }
    }
}

@Composable
private fun LiveTab(nav: NavHostController) {
    val g = App.graph
    val live by Accounting.live.collectAsStateWithLifecycle()
    val running by FirewallVpnService.running.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<Triple<String, String?, String>?>(null) }
    if (!running) { FirewallOffHint(); return }
    val grouped = remember(live) { live.groupBy { it.packageName }.entries.sortedByDescending { e -> e.value.sumOf { it.bytesIn + it.bytesOut } } }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("${live.size} open connections from ${grouped.size} apps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (live.isEmpty()) item { EmptyState(Icons.Default.Stream, "No open connections", "Connections appear here as apps use the network.") }
        items(grouped, key = { it.key }) { (pkg, conns) ->
            NsCard {
                Row(Modifier.fillMaxWidth().clickable { nav.navigate("app/$pkg") }, verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, g.apps.label(pkg), 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(g.apps.label(pkg), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("↓${Fmt.bytes(conns.sumOf { it.bytesIn })} ↑${Fmt.bytes(conns.sumOf { it.bytesOut })}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                conns.sortedByDescending { it.bytesIn + it.bytesOut }.take(8).forEach { c ->
                    ConnectionLine(c.host ?: c.dstIp, "${Fmt.proto(c.protocol)} :${c.dstPort}${Fmt.service(c.dstPort)?.let { " $it" } ?: ""} · ${Fmt.duration(System.currentTimeMillis() - c.started)}",
                        Fmt.bytes(c.bytesIn + c.bytesOut), c.encrypted, c.category) { sheet = Triple(pkg, c.host, c.dstIp) }
                }
                if (conns.size > 8) Text("+${conns.size - 8} more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    sheet?.let { (p, h, ip) -> HostActionsSheet(nav, p, h, ip) { sheet = null } }
}

private enum class LogFilter(val label: String) { ALL("All"), ALLOWED("Allowed"), BLOCKED("Blocked"), TRACKERS("Trackers"), HTTP("Unencrypted") }

@Composable
private fun ConnectionsTab(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val logs by g.db.connections().observeRecent(1000).collectAsStateWithLifecycle(emptyList())
    var filter by remember { mutableStateOf(LogFilter.ALL) }
    var q by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<ConnectionLog?>(null) }
    val list = remember(logs, filter, q) {
        logs.filter {
            when (filter) {
                LogFilter.ALL -> true
                LogFilter.ALLOWED -> it.allowed
                LogFilter.BLOCKED -> !it.allowed
                LogFilter.TRACKERS -> it.category != null
                LogFilter.HTTP -> it.encrypted == false
            }
        }.filter { q.isBlank() || (it.host ?: "").contains(q, true) || it.dstIp.contains(q) || g.apps.label(it.packageName).contains(q, true) }
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            SearchField(q, { q = it }, "Search app, host or IP", Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(10.dp))
            ChipRow(LogFilter.entries.map { it to it.label }, filter, { filter = it })
            Spacer(Modifier.height(8.dp))
        }
        if (list.isEmpty()) item { EmptyState(Icons.Default.Timeline, "No connections", "Logged connections will show up here.") }
        items(list, key = { it.id }) { c ->
            Row(Modifier.fillMaxWidth().clickable { sheet = c }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(c.packageName, g.apps.label(c.packageName), 34.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (c.encrypted == true) { Icon(Icons.Default.Lock, null, Modifier.size(12.dp), tint = ns.allowed); Spacer(Modifier.width(4.dp)) }
                        Text((c.country?.let { Fmt.flag(it) + " " } ?: "") + (c.host ?: c.dstIp), style = MaterialTheme.typography.bodyMedium,
                            color = if (c.allowed) MaterialTheme.colorScheme.onSurface else ns.blocked, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        "${g.apps.label(c.packageName)} · ${Fmt.proto(c.protocol)} ${c.dstPort}" + if (!c.allowed) " · ${c.reason}" else if (c.bytesIn + c.bytesOut > 0) " · ${Fmt.bytes(c.bytesIn + c.bytesOut)}" else "",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.time(c.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (c.category != null) Pill(Category.label(c.category), ns.warning)
                    else if (!c.allowed) Pill("Blocked", ns.blocked)
                }
            }
        }
    }
    sheet?.let { c -> HostActionsSheet(nav, c.packageName, c.host, c.dstIp) { sheet = null } }
}

@Composable
private fun DnsTab(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val logs by g.db.dns().observeRecent(1000).collectAsStateWithLifecycle(emptyList())
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var onlyBlocked by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Pair<String, String>?>(null) }
    val list = remember(logs, q, onlyBlocked) { logs.filter { (!onlyBlocked || it.blocked) && (q.isBlank() || it.qname.contains(q, true) || g.apps.label(it.packageName).contains(q, true)) } }
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            SearchField(q, { q = it }, "Search domains", Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(10.dp))
            ChipRow(listOf(false to "All lookups", true to "Blocked"), onlyBlocked, { onlyBlocked = it })
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Dns, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(if (settings.dohEnabled) "Encrypted DNS via ${settings.dohProvider.label}" else "Plain DNS via your network's resolver",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (list.isEmpty()) item { EmptyState(Icons.Default.Dns, "No DNS lookups", "Domain lookups made by apps appear here while the firewall runs.") }
        items(list, key = { it.id }) { d ->
            Row(Modifier.fillMaxWidth().clickable { sheet = d.packageName to d.qname }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(d.packageName, g.apps.label(d.packageName), 30.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.qname, style = MaterialTheme.typography.bodyMedium, color = if (d.blocked) ns.blocked else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${DnsType.name(d.qtype)} · ${if (d.blocked) "blocked" else d.answers.ifEmpty { "no answer" }}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.time(d.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (d.viaDoh) Pill("DoH", MaterialTheme.colorScheme.primary)
                        if (d.category != null) Pill(Category.label(d.category), if (d.blocked) ns.blocked else ns.warning)
                    }
                }
            }
        }
    }
    sheet?.let { (p, h) -> HostActionsSheet(nav, p, h, h) { sheet = null } }
}

@Composable
private fun MapTab(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val geo by g.db.geo().observeAll().collectAsStateWithLifecycle(emptyList())
    val since = remember { System.currentTimeMillis() - 86_400_000 }
    val countries by g.db.connections().topCountries(since).collectAsStateWithLifecycle(emptyList())
    val hosts by g.db.connections().topHosts(since, 300).collectAsStateWithLifecycle(emptyList())
    val home by produceState<Pair<Double, Double>?>(null, settings.geoIpOnline) {
        if (settings.geoIpOnline) value = com.netsentinel.app.tools.NetTools.publicIp()?.let { it.lat to it.lon }
    }
    val actions = LocalActions.current
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!settings.geoIpOnline) {
            item {
                NsCard(color = MaterialTheme.colorScheme.primaryContainer) {
                    Text("See where your data goes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(4.dp))
                    Text("Turn on IP geolocation to place servers on the map. Server IP addresses are sent to ipwho.is to look up their country.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    TextButton(onClick = { g.prefs.update { it.copy(geoIpOnline = true) }; g.geo.backfill(); actions.toast("Locating servers…") }) { Text("Enable") }
                }
            }
        }
        item {
            val geoMap = remember(geo) { geo.associateBy { it.ip } }
            val points = remember(hosts, geoMap) {
                hosts.mapNotNull { h -> geoMap[h.dstIp]?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { gi ->
                    MapPoint(gi.lat, gi.lon, h.count.toFloat(), if (h.blocked > 0) ns.blocked else if (h.category != null) ns.warning else ns.download)
                } }
            }
            NsCard(padding = PaddingValues(12.dp)) {
                DotWorldMap(points, home = home)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
                    Legend(ns.download, "Allowed", "${points.count { it.color == ns.download }}")
                    Legend(ns.warning, "Trackers", "${points.count { it.color == ns.warning }}")
                    Legend(ns.blocked, "Blocked", "${points.count { it.color == ns.blocked }}")
                }
            }
        }
        item {
            NsCard {
                SectionHeader("Countries (last 24 h)")
                if (countries.isEmpty()) Text("No locations yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                val max = countries.maxOfOrNull { it.count }?.toFloat() ?: 1f
                countries.take(15).forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Fmt.flag(c.country), modifier = Modifier.width(32.dp))
                        Column(Modifier.weight(1f)) {
                            Text(java.util.Locale("", c.country ?: "").displayCountry.ifEmpty { c.country ?: "?" }, style = MaterialTheme.typography.bodyMedium)
                            UsageBar(c.count / max, ns.download, height = 5.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("${c.count}", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (countries.isNotEmpty()) TextButton(onClick = { nav.navigate("settings") }) { Text("Block countries in Settings") }
            }
        }
    }
}
