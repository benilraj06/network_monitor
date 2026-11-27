package com.netsentinel.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Web
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.db.AlertEntity
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.data.db.Blocklist
import com.netsentinel.app.data.db.LanDevice
import com.netsentinel.app.data.db.NetScope
import com.netsentinel.app.data.db.Profile
import com.netsentinel.app.data.db.RuleType
import com.netsentinel.app.monitor.WebDashboard
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.ChipRow
import com.netsentinel.app.ui.components.EmptyState
import com.netsentinel.app.ui.components.IconBadge
import com.netsentinel.app.ui.components.KeyValueRow
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.NsTopBar
import com.netsentinel.app.ui.components.Pill
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.SettingRow
import com.netsentinel.app.ui.components.SettingSwitch
import com.netsentinel.app.ui.openApp
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.Category
import kotlinx.coroutines.launch

private data class MoreItem(val route: String, val label: String, val sub: String, val icon: ImageVector)

@Composable
fun MoreScreen(nav: NavHostController) {
    val ns = LocalNs.current
    val unread by App.graph.db.alerts().unreadCount().collectAsStateWithLifecycle(0)
    val items = listOf(
        MoreItem("alerts", "Alerts", if (unread > 0) "$unread unread" else "All caught up", Icons.Default.Notifications),
        MoreItem("devices", "Network devices", "Who's on your Wi-Fi", Icons.Default.Devices),
        MoreItem("tools", "Network tools", "Ping, trace, DNS, speed", Icons.Default.Build),
        MoreItem("rules", "Rules", "Domains, IPs, ports, countries", Icons.Default.Rule),
        MoreItem("blocklists", "Blocklists", "Trackers, ads, malware", Icons.Default.Shield),
        MoreItem("profiles", "Profiles", "Home, work, travel…", Icons.Default.Tune),
        MoreItem("web", "Remote dashboard", "View stats from a computer", Icons.Default.Web),
        MoreItem("backup", "Backup & export", "Rules, logs, PCAP", Icons.Default.Backup),
        MoreItem("settings", "Settings", "Firewall, DNS, alerts", Icons.Default.Settings),
    )
    val tints = listOf(ns.warning, ns.upload, ns.download, ns.wifi, ns.allowed, ns.mobile, ns.download, ns.upload, MaterialTheme.colorScheme.onSurfaceVariant)
    LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(2) }) {
            Text("More", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.statusBarsPadding().padding(bottom = 4.dp))
        }
        items(items.size) { i ->
            val it = items[i]
            NsCard(onClick = { nav.navigate(it.route) }) {
                IconBadge(it.icon, tints[i], 44.dp)
                Spacer(Modifier.height(14.dp))
                Text(it.label, style = MaterialTheme.typography.titleSmall)
                Text(it.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ----------------------------------------------------------------------------------------- Alerts

private fun alertIcon(type: String): ImageVector = when (type) {
    AlertType.NEW_APP -> Icons.Default.NewReleases
    AlertType.NEW_HOST -> Icons.Default.Public
    AlertType.DATA_LIMIT -> Icons.Default.DataUsage
    AlertType.SPIKE, AlertType.BACKGROUND -> Icons.Default.Speed
    AlertType.NETWORK -> Icons.Default.Wifi
    AlertType.ROAMING -> Icons.Default.SignalCellularAlt
    AlertType.WIFI_SECURITY -> Icons.Default.Warning
    AlertType.NEW_DEVICE -> Icons.Default.Devices
    AlertType.UNENCRYPTED -> Icons.Default.Lock
    AlertType.INSTALL -> Icons.Default.InstallMobile
    AlertType.BLOCKED -> Icons.Default.Block
    else -> Icons.Default.Shield
}

@Composable
private fun alertColor(type: String): Color {
    val ns = LocalNs.current
    return when (type) {
        AlertType.WIFI_SECURITY, AlertType.UNENCRYPTED, AlertType.BLOCKED -> ns.blocked
        AlertType.DATA_LIMIT, AlertType.SPIKE, AlertType.BACKGROUND, AlertType.ROAMING -> ns.warning
        AlertType.NEW_APP, AlertType.INSTALL, AlertType.NEW_HOST -> ns.upload
        AlertType.NEW_DEVICE, AlertType.NETWORK -> ns.wifi
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable
fun AlertRow(a: AlertEntity, compact: Boolean = false, onClick: () -> Unit) {
    val g = App.graph
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = if (compact) 0.dp else 4.dp),
        verticalAlignment = Alignment.Top) {
        val pkgApp = a.packageName?.let { g.apps.forPackage(it) }
        if (pkgApp != null) AppIcon(pkgApp.packageName, pkgApp.label, 40.dp) else IconBadge(alertIcon(a.type), alertColor(a.type), 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (!a.read) Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
            Text(a.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (compact) 1 else 3, overflow = TextOverflow.Ellipsis)
            Text(Fmt.ago(a.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
fun AlertsScreen(nav: NavHostController) {
    val g = App.graph
    val alerts by g.db.alerts().observeAll().collectAsStateWithLifecycle(emptyList())
    var filter by remember { mutableStateOf("all") }
    val types = listOf("all" to "All", "security" to "Security", "usage" to "Usage", "apps" to "Apps", "network" to "Network")
    val list = alerts.filter {
        when (filter) {
            "security" -> it.type in listOf(AlertType.WIFI_SECURITY, AlertType.UNENCRYPTED, AlertType.BLOCKED, AlertType.NEW_DEVICE)
            "usage" -> it.type in listOf(AlertType.DATA_LIMIT, AlertType.SPIKE, AlertType.BACKGROUND)
            "apps" -> it.type in listOf(AlertType.NEW_APP, AlertType.NEW_HOST, AlertType.INSTALL)
            "network" -> it.type in listOf(AlertType.NETWORK, AlertType.ROAMING, AlertType.SYSTEM)
            else -> true
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        NsTopBar("Alerts", onBack = { nav.popBackStack() }, actions = {
            IconButton(onClick = { g.scope.launch { g.db.alerts().markAllRead() } }) { Icon(Icons.Default.DoneAll, "Mark all read") }
            IconButton(onClick = { g.scope.launch { g.db.alerts().clear() } }) { Icon(Icons.Default.DeleteSweep, "Clear") }
        })
    }) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 24.dp)) {
            item { ChipRow(types, filter, { filter = it }); Spacer(Modifier.height(8.dp)) }
            if (list.isEmpty()) item { EmptyState(Icons.Default.Notifications, "No alerts", "You'll be told about new apps, data spikes, unsafe Wi-Fi and more.") }
            items(list, key = { it.id }) { a ->
                Box(Modifier.padding(horizontal = 12.dp)) {
                    AlertRow(a) {
                        val p = a.packageName
                        if (p != null && g.apps.forPackage(p) != null) nav.openApp(p)
                        else if (a.type == AlertType.NEW_DEVICE) nav.navigate("devices")
                        else if (a.type == AlertType.DATA_LIMIT) nav.navigate("usage")
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------------------- Devices

private fun deviceIcon(kind: String?): ImageVector = when {
    kind == null -> Icons.Default.Devices
    kind.contains("phone", true) || kind.contains("Android") -> Icons.Default.PhoneAndroid
    kind.contains("Apple") -> Icons.Default.PhoneIphone
    kind.contains("Router") -> Icons.Default.Router
    kind.contains("Chromecast") || kind.contains("AirPlay") || kind.contains("media") -> Icons.Default.Cast
    kind.contains("camera") -> Icons.Default.Camera
    kind.contains("Printer") -> Icons.Default.Print
    kind.contains("NAS") -> Icons.Default.Storage
    kind.contains("Computer") -> Icons.Default.Computer
    else -> Icons.Default.Devices
}

@Composable
fun DevicesScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val devices by g.db.lanDevices().observeAll().collectAsStateWithLifecycle(emptyList())
    val state by g.lan.state.collectAsStateWithLifecycle()
    val net by g.network.info.collectAsStateWithLifecycle()
    var rename by remember { mutableStateOf<LanDevice?>(null) }
    val current = devices.filter { it.ssid == null || it.ssid == net.ssid }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        NsTopBar("Network devices", onBack = { nav.popBackStack() }, actions = {
            IconButton(onClick = { g.scope.launch { g.db.lanDevices().clear() } }) { Icon(Icons.Default.DeleteSweep, "Forget all") }
        })
    }, floatingActionButton = {
        ExtendedFloatingActionButton(onClick = { if (net.ipv4 == null) actions.toast("Connect to Wi-Fi to scan") else g.lan.scan() },
            icon = { if (state.running) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Radar, null) },
            text = { Text(if (state.running) "Scanning…" else "Scan network") })
    }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Default.Router, ns.wifi, 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(net.ssid ?: net.label, style = MaterialTheme.typography.titleMedium)
                            Text("${net.ipv4 ?: "No IPv4"}${net.gateway?.let { " · gateway $it" } ?: ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${current.count { it.online }}", style = MaterialTheme.typography.headlineSmall)
                            Text("online", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (state.running) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                        Text("Scanning ${state.subnet ?: ""} · ${state.found} found", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    } else if (state.lastScan > 0) {
                        Text("Last scan ${Fmt.ago(state.lastScan)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            if (current.isEmpty() && !state.running) item {
                EmptyState(Icons.Default.Lan, "No devices yet", "Scan your Wi-Fi to see phones, TVs, cameras and computers sharing it. You'll be alerted when a new one joins.")
            }
            items(current, key = { it.ip }) { d ->
                NsCard(onClick = { rename = d }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconBadge(deviceIcon(d.kind), if (d.online) ns.download else MaterialTheme.colorScheme.outline, 44.dp)
                            if (d.online) Box(Modifier.size(12.dp).clip(CircleShape).background(ns.allowed).align(Alignment.BottomEnd))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name ?: d.hostname ?: d.kind ?: d.ip, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${d.ip} · ${d.kind ?: "Unknown"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (d.openPorts.isNotBlank()) Text("Open: " + d.openPorts.split(',').joinToString(", ") { p -> Fmt.service(p.toInt())?.let { "$p/$it" } ?: p },
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (d.online) "Online" else Fmt.ago(d.lastSeen), style = MaterialTheme.typography.labelSmall, color = if (d.online) ns.allowed else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("since ${Fmt.date(d.firstSeen)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
            item {
                Text("Android 10+ hides hardware (MAC) addresses from apps, so devices are identified by IP address, host name and open services.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
    rename?.let { d ->
        var name by remember { mutableStateOf(d.name ?: d.hostname ?: "") }
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Name this device") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow("IP", d.ip); KeyValueRow("Host name", d.hostname ?: "—"); KeyValueRow("Type", d.kind ?: "—")
                    TextButton(onClick = { ToolPrefill.value = d.ip; rename = null; nav.navigate("tool/ports") }) { Text("Scan ports") }
                }
            },
            confirmButton = { TextButton(onClick = { g.scope.launch { g.db.lanDevices().rename(d.ip, name) }; rename = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
    }
}

// ----------------------------------------------------------------------------------------- Blocklists

@Composable
fun BlocklistsScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val lists by g.db.blocklists().observeAll().collectAsStateWithLifecycle(emptyList())
    val loaded by g.blocklists.loadedCount.collectAsStateWithLifecycle()
    val updating by g.blocklists.updating.collectAsStateWithLifecycle()
    var add by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        NsTopBar("Blocklists", onBack = { nav.popBackStack() }, actions = {
            IconButton(onClick = { scope.launch { g.blocklists.updateAll(); actions.toast("Blocklists updated") } }) { Icon(Icons.Default.Refresh, "Update all") }
        })
    }, floatingActionButton = {
        ExtendedFloatingActionButton(onClick = { add = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add list") })
    }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    Text("${"%,d".format(loaded)} domains loaded", style = MaterialTheme.typography.titleLarge)
                    Text("Matching domains are answered with 0.0.0.0, and matching connections are reset.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    SettingSwitch("Block trackers & analytics", null, settings.blockTrackers, { v -> g.prefs.update { it.copy(blockTrackers = v) } }, Icons.Default.Radar)
                    SettingSwitch("Block ads", null, settings.blockAds, { v -> g.prefs.update { it.copy(blockAds = v) } }, Icons.Default.Block)
                    SettingSwitch("Block malware & phishing", null, settings.blockMalware, { v -> g.prefs.update { it.copy(blockMalware = v) } }, Icons.Default.Warning)
                    SettingSwitch("Update lists automatically", "Every 3 days", settings.autoUpdateBlocklists, { v -> g.prefs.update { it.copy(autoUpdateBlocklists = v) } }, Icons.Default.Refresh)
                }
            }
            items(lists, key = { it.id }) { l ->
                NsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(l.name, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                                Pill(Category.label(l.category), when (l.category) { Category.MALWARE -> ns.blocked; Category.ADS -> ns.upload; else -> ns.warning })
                                if (l.builtin) Pill("Built-in", MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                if (l.builtin) "Curated list of common trackers, ad networks and miners"
                                else if (l.updatedAt == 0L) "Not downloaded yet" else "${"%,d".format(l.entries)} domains · updated ${Fmt.ago(l.updatedAt)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(l.enabled, { v ->
                            scope.launch {
                                g.db.blocklists().upsert(l.copy(enabled = v))
                                if (v && l.updatedAt == 0L && !l.builtin) g.blocklists.update(l.copy(enabled = true)).onFailure { actions.toast("Download failed: ${it.message}") }
                                else g.blocklists.reload()
                            }
                        })
                    }
                    if (!l.builtin) {
                        Row {
                            TextButton(enabled = l.id !in updating, onClick = {
                                scope.launch { g.blocklists.update(l).fold({ actions.toast("${"%,d".format(it)} domains") }, { actions.toast("Download failed: ${it.message}") }) }
                            }) { Text(if (l.id in updating) "Downloading…" else "Update now") }
                            TextButton(onClick = { g.blocklists.delete(l) }) { Text("Remove") }
                        }
                    }
                }
            }
        }
    }
    if (add) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var cat by remember { mutableStateOf(Category.TRACKER) }
        AlertDialog(onDismissRequest = { add = false }, title = { Text("Add blocklist") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(url, { url = it.trim() }, label = { Text("URL (hosts or domain list)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Category.all.forEach { c -> FilterChip(cat == c, { cat = c }, label = { Text(Category.label(c)) }) }
                }
            }
        }, confirmButton = {
            TextButton(enabled = url.startsWith("http"), onClick = {
                scope.launch {
                    val id = g.db.blocklists().insert(Blocklist(name = name.ifBlank { url.substringAfter("//").substringBefore('/') }, url = url, category = cat, enabled = true))
                    g.blocklists.update(Blocklist(id = id, name = name, url = url, category = cat, enabled = true)).onFailure { actions.toast("Download failed: ${it.message}") }
                }
                add = false
            }) { Text("Add") }
        }, dismissButton = { TextButton(onClick = { add = false }) { Text("Cancel") } })
    }
}

// ----------------------------------------------------------------------------------------- Profiles

private fun profileIcon(name: String): ImageVector = when (name) {
    "home" -> Icons.Default.Home; "lock" -> Icons.Default.Lock; "flight" -> Icons.Default.Flight; "work" -> Icons.Default.Computer; else -> Icons.Default.Tune
}

@Composable
fun ProfilesScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val profiles by g.db.profiles().observeAll().collectAsStateWithLifecycle(emptyList())
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val net by g.network.info.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Profile?>(null) }
    val scope = rememberCoroutineScope()
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar("Profiles", onBack = { nav.popBackStack() }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { edit = Profile(id = 0, name = "") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New profile") }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    SettingSwitch("Switch automatically", "Activate a profile when you join its Wi-Fi network", settings.autoProfiles, { v -> g.prefs.update { it.copy(autoProfiles = v) } }, Icons.Default.WifiTethering)
                }
            }
            items(profiles, key = { it.id }) { p ->
                val active = p.id == settings.activeProfileId
                NsCard(color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(profileIcon(p.icon), if (active) MaterialTheme.colorScheme.primary else ns.upload, 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium)
                            Text(buildList {
                                if (p.lockdown) add("Lockdown")
                                if (p.blockAds) add("Ads blocked")
                                if (p.screenOffBlockAll) add("Screen-off block")
                                add("New apps: ${p.newAppPolicy.lowercase()}")
                                p.autoSsid?.let { add("Auto on \"$it\"") }
                            }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (active) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Row {
                        if (!active) TextButton(onClick = { scope.launch { g.profiles.activate(p); actions.toast("${p.name} activated") } }) { Text("Activate") }
                        TextButton(onClick = { scope.launch { g.profiles.saveCurrentInto(p); actions.toast("Saved current rules into ${p.name}") } }) { Text("Save current rules") }
                        TextButton(onClick = { edit = p }) { Text("Edit") }
                    }
                }
            }
        }
    }
    edit?.let { p ->
        var name by remember { mutableStateOf(p.name) }
        var ssid by remember { mutableStateOf(p.autoSsid ?: "") }
        var lockdown by remember { mutableStateOf(p.lockdown) }
        var ads by remember { mutableStateOf(p.blockAds) }
        var trackers by remember { mutableStateOf(p.blockTrackers) }
        var screenOff by remember { mutableStateOf(p.screenOffBlockAll) }
        var policy by remember { mutableStateOf(p.newAppPolicy) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(if (p.id == 0L) "New profile" else "Edit profile") }, text = {
            LazyColumn {
                item {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(ssid, { ssid = it }, label = { Text("Auto-activate on Wi-Fi (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (net.ssid != null) TextButton(onClick = { ssid = net.ssid!! }) { Text("Use \"${net.ssid}\"") }
                    SettingSwitch("Lockdown", null, lockdown, { lockdown = it })
                    SettingSwitch("Block trackers", null, trackers, { trackers = it })
                    SettingSwitch("Block ads", null, ads, { ads = it })
                    SettingSwitch("Block when screen off", null, screenOff, { screenOff = it })
                    Text("New apps", style = MaterialTheme.typography.labelLarge)
                    listOf("ALLOW" to "Allow", "ASK" to "Ask", "BLOCK" to "Block").forEach { (v, l) ->
                        Row(Modifier.fillMaxWidth().clickable { policy = v }, verticalAlignment = Alignment.CenterVertically) { RadioButton(policy == v, { policy = v }); Text(l) }
                    }
                }
            }
        }, confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                scope.launch {
                    val np = p.copy(name = name, autoSsid = ssid.ifBlank { null }, lockdown = lockdown, blockAds = ads, blockTrackers = trackers, screenOffBlockAll = screenOff, newAppPolicy = policy,
                        icon = if (p.id == 0L) "tune" else p.icon)
                    if (np.id == 0L) g.db.profiles().insert(np) else g.db.profiles().upsert(np)
                    if (np.id == g.prefs.value.activeProfileId) g.profiles.activate(np)
                }
                edit = null
            }) { Text("Save") }
        }, dismissButton = {
            Row {
                if (p.id != 0L && p.id != settings.activeProfileId) TextButton(onClick = { scope.launch { g.db.profiles().delete(p) }; edit = null }) { Text("Delete") }
                TextButton(onClick = { edit = null }) { Text("Cancel") }
            }
        })
    }
}

// ----------------------------------------------------------------------------------------- Rules

@Composable
fun RulesScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val rules by g.db.domainRules().observeAll().collectAsStateWithLifecycle(emptyList())
    var add by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(-1) }
    val list = rules.filter { filter == -1 || it.type == filter }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        NsTopBar("Rules", onBack = { nav.popBackStack() }, actions = {
            IconButton(onClick = {
                actions.openDocument(arrayOf("text/*")) { uri -> g.scope.launch { val n = g.backup.importRules(nav.context, uri); actions.toast("Imported $n rules") } }
            }) { Icon(Icons.Default.FileUpload, "Import") }
            IconButton(onClick = {
                actions.createDocument("netsentinel-rules.txt", "text/plain") { uri -> g.scope.launch { g.backup.exportRules(nav.context, uri) } }
            }) { Icon(Icons.Default.Download, "Export") }
        })
    }, floatingActionButton = { ExtendedFloatingActionButton(onClick = { add = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add rule") }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 96.dp)) {
            item {
                ChipRow(listOf(-1 to "All", RuleType.DOMAIN to "Domains", RuleType.IP to "IPs", RuleType.CIDR to "Ranges", RuleType.PORT to "Ports", RuleType.COUNTRY to "Countries"), filter, { filter = it })
                Spacer(Modifier.height(8.dp))
            }
            if (list.isEmpty()) item { EmptyState(Icons.Default.Rule, "No rules", "Block or allow specific domains, IP ranges, ports or countries — for one app or all of them.") }
            items(list, key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (r.packageName != null) AppIcon(r.packageName, g.apps.label(r.packageName), 36.dp) else IconBadge(Icons.Default.Public, MaterialTheme.colorScheme.primary, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(if (r.allow) "Allow" else "Block", if (r.allow) ns.allowed else ns.blocked)
                            Spacer(Modifier.width(8.dp))
                            Text(if (r.type == RuleType.COUNTRY) "${Fmt.flag(r.value)} ${r.value}" else r.value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${RuleType.label(r.type)} · ${r.packageName?.let { g.apps.label(it) } ?: "All apps"} · ${NetScope.label(r.netScope)}" +
                            if (r.expiresAt > 0) " · until ${Fmt.dateTime(r.expiresAt)}" else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(r.enabled, { v -> g.scope.launch { g.db.domainRules().upsert(r.copy(enabled = v)) } })
                    IconButton(onClick = { g.scope.launch { g.db.domainRules().delete(r) } }) { Icon(Icons.Default.Delete, "Delete") }
                }
            }
        }
    }
    if (add) AddRuleDialog(null) { add = false }
}

// ----------------------------------------------------------------------------------------- Backup

@Composable
fun BackupScreen(nav: NavHostController) {
    val g = App.graph
    val actions = LocalActions.current
    val ctx = nav.context
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar("Backup & export", onBack = { nav.popBackStack() }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    SectionHeader("Backup")
                    SettingRow("Export backup", "Settings, app rules, domain rules, profiles and blocklists as JSON", Icons.Default.Download) {
                        actions.createDocument("netsentinel-backup.json", "application/json") { uri -> g.scope.launch { g.backup.exportTo(ctx, uri) }; actions.toast("Backup saved") }
                    }
                    SettingRow("Restore backup", "Replaces your current rules", Icons.Default.FileUpload) {
                        actions.openDocument(arrayOf("application/json", "*/*")) { uri ->
                            g.scope.launch {
                                val n = try { g.backup.importFrom(ctx, uri) } catch (e: Exception) { -1 }
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { actions.toast(if (n < 0) "Not a NetSentinel backup" else "Restored $n rules") }
                            }
                        }
                    }
                }
            }
            item {
                NsCard {
                    SectionHeader("Export history")
                    SettingRow("Connections (CSV)", null, Icons.Default.SwapVert) {
                        actions.createDocument("connections.csv", "text/csv") { uri -> g.scope.launch { g.backup.exportConnectionsCsv(ctx, uri) } }
                    }
                    SettingRow("DNS log (CSV)", null, Icons.Default.Public) {
                        actions.createDocument("dns.csv", "text/csv") { uri -> g.scope.launch { g.backup.exportDnsCsv(ctx, uri) } }
                    }
                    SettingRow("Daily usage (CSV)", null, Icons.Default.DataUsage) {
                        actions.createDocument("usage.csv", "text/csv") { uri -> g.scope.launch { g.backup.exportUsageCsv(ctx, uri) } }
                    }
                }
            }
            item {
                NsCard {
                    SectionHeader("Packet capture")
                    SettingSwitch("Capture packets (PCAP)", "Records all firewall traffic to a file you can open in Wireshark. Applies after the firewall restarts. Max 200 MB.",
                        settings.pcapEnabled, { v -> g.prefs.update { it.copy(pcapEnabled = v) }; com.netsentinel.app.vpn.FirewallVpnService.reload(ctx) })
                    val f = com.netsentinel.app.vpn.PcapWriter.file(ctx)
                    SettingRow("Export capture", if (f.exists()) Fmt.bytes(f.length()) else "No capture yet", Icons.Default.Download) {
                        actions.createDocument("netsentinel.pcap", "application/vnd.tcpdump.pcap") { uri -> g.scope.launch { g.backup.exportPcap(ctx, uri) } }
                    }
                }
            }
            item {
                NsCard {
                    SectionHeader("Clear data")
                    SettingRow("Clear logs and history", "Connections, DNS log, alerts and usage history", Icons.Default.DeleteSweep) { confirmClear = true }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Clear all logs?") }, text = { Text("Rules and settings are kept.") },
        confirmButton = {
            TextButton(onClick = {
                g.scope.launch { g.db.connections().clear(); g.db.dns().clear(); g.db.alerts().clear(); g.db.traffic().clearDaily() }
                confirmClear = false
            }) { Text("Clear") }
        }, dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}

// ----------------------------------------------------------------------------------------- Web dashboard

@Composable
fun WebDashboardScreen(nav: NavHostController) {
    val g = App.graph
    val actions = LocalActions.current
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val net by g.network.info.collectAsStateWithLifecycle()
    val ip = remember(net) { WebDashboard.localAddress() }
    val url = "http://${ip ?: "<phone-ip>"}:${settings.webDashboardPort}/?t=${settings.webDashboardToken}"
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar("Remote dashboard", onBack = { nav.popBackStack() }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    IconBadge(Icons.Default.Web, MaterialTheme.colorScheme.primary, 48.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("View your phone's network stats from any browser on the same Wi-Fi.", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    SettingSwitch("Enable dashboard", "Serves a private page on your local network only", settings.webDashboard, { v ->
                        g.prefs.update { s -> s.copy(webDashboard = v, webDashboardToken = s.webDashboardToken.ifBlank { java.util.UUID.randomUUID().toString().take(8) }) }
                    })
                }
            }
            if (settings.webDashboard) item {
                NsCard {
                    Text("Open this address on your computer", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(url, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Row {
                        TextButton(onClick = { copyText(nav.context, url); actions.toast("Copied") }) { Text("Copy") }
                        TextButton(onClick = { actions.share(url) }) { Text("Share") }
                        TextButton(onClick = { g.prefs.update { it.copy(webDashboardToken = java.util.UUID.randomUUID().toString().take(8)) } }) { Text("New token") }
                    }
                    Text("Anyone with this link on your network can see the stats. Generate a new token to revoke old links.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            item {
                NsCard {
                    SettingSwitch("Weekly report", "A summary notification every week", settings.weeklyReport, { v -> g.prefs.update { it.copy(weeklyReport = v) } }, Icons.Default.Notifications)
                }
            }
        }
    }
}
