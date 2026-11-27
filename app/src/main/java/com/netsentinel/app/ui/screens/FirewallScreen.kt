package com.netsentinel.app.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.AppInfo
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.data.db.NetScope
import com.netsentinel.app.data.db.RuleType
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.BarData
import com.netsentinel.app.ui.components.ChipRow
import com.netsentinel.app.ui.components.EmptyState
import com.netsentinel.app.ui.components.KeyValueRow
import com.netsentinel.app.ui.components.LabeledValue
import com.netsentinel.app.ui.components.NetToggle
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.NsLargeTopBar
import com.netsentinel.app.ui.components.NsTopBar
import com.netsentinel.app.ui.components.Pill
import com.netsentinel.app.ui.components.ScoreRing
import com.netsentinel.app.ui.components.SearchField
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.SettingSwitch
import com.netsentinel.app.ui.components.StackedBarChart
import com.netsentinel.app.ui.openApp
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.util.Time
import com.netsentinel.app.vpn.Accounting
import com.netsentinel.app.vpn.Category
import com.netsentinel.app.vpn.DnsType
import com.netsentinel.app.vpn.FirewallVpnService
import kotlinx.coroutines.launch

private enum class AppFilter(val label: String) { USER("User apps"), ALL("All"), SYSTEM("System"), BLOCKED("Blocked"), ACTIVE("Recently active") }
private enum class AppSort { NAME, USAGE, RECENT }

fun updateRule(pkg: String, uid: Int, transform: (AppRule) -> AppRule) {
    val g = App.graph
    g.scope.launch {
        val current = g.db.appRules().get(pkg) ?: AppRule(packageName = pkg, uid = uid)
        g.db.appRules().upsert(transform(current).copy(decided = true))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirewallScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val apps by g.apps.apps.collectAsStateWithLifecycle()
    val rules by g.db.appRules().observeAll().collectAsStateWithLifecycle(emptyList())
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val running by FirewallVpnService.running.collectAsStateWithLifecycle()
    val ruleMap = remember(rules) { rules.associateBy { it.packageName } }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppFilter.USER) }
    var sort by remember { mutableStateOf(AppSort.NAME) }
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val usage by produceState(emptyMap<String, Long>()) {
        val day = Time.startOfDay()
        value = if (g.usage.hasAccess()) g.usage.appUsage(day, System.currentTimeMillis()).mapKeys { g.apps.forUid(it.key).packageName }.mapValues { it.value.total }
        else g.db.traffic().appsBetween(day, System.currentTimeMillis()).associate { it.packageName to it.rx + it.tx }
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val list = remember(apps, ruleMap, query, filter, sort, usage, settings.showSystemApps) {
        apps.asSequence()
            .filter { it.packageName != g.context.packageName && (it.hasInternet || ruleMap.containsKey(it.packageName)) }
            .filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
            .filter {
                val r = ruleMap[it.packageName]
                when (filter) {
                    AppFilter.USER -> !it.system
                    AppFilter.ALL -> true
                    AppFilter.SYSTEM -> it.system
                    AppFilter.BLOCKED -> r != null && (r.blockWifi || r.blockMobile)
                    AppFilter.ACTIVE -> r != null && r.lastSeen > System.currentTimeMillis() - 86_400_000
                }
            }
            .let { s ->
                when (sort) {
                    AppSort.NAME -> s.sortedBy { it.label.lowercase() }
                    AppSort.USAGE -> s.sortedByDescending { usage[it.packageName] ?: 0 }
                    AppSort.RECENT -> s.sortedByDescending { ruleMap[it.packageName]?.lastSeen ?: 0 }
                }
            }.toList()
    }
    val blockedCount = rules.count { it.blockWifi || it.blockMobile }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NsLargeTopBar("Firewall", scroll = scroll, actions = {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    listOf(AppSort.NAME to "Name", AppSort.USAGE to "Data used today", AppSort.RECENT to "Recently active").forEach { (s, l) ->
                        DropdownMenuItem(text = { Text(l) }, onClick = { sort = s; sortMenu = false })
                    }
                }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Block visible apps on mobile data") }, onClick = {
                        menu = false; list.forEach { a -> updateRule(a.packageName, a.uid) { it.copy(blockMobile = true) } }
                    })
                    DropdownMenuItem(text = { Text("Block visible apps on Wi-Fi") }, onClick = {
                        menu = false; list.forEach { a -> updateRule(a.packageName, a.uid) { it.copy(blockWifi = true) } }
                    })
                    DropdownMenuItem(text = { Text("Allow all visible apps") }, onClick = {
                        menu = false; list.forEach { a -> updateRule(a.packageName, a.uid) { it.copy(blockMobile = false, blockWifi = false, blockRoaming = false) } }
                    })
                    DropdownMenuItem(text = { Text("Domain & IP rules") }, onClick = { menu = false; nav.navigate("rules") })
                    DropdownMenuItem(text = { Text("Blocklists") }, onClick = { menu = false; nav.navigate("blocklists") })
                }
            })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (!running) {
                        NsCard(color = MaterialTheme.colorScheme.errorContainer) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                Spacer(Modifier.width(12.dp))
                                Text("The firewall is off, so these rules aren't being enforced.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                                val actions = LocalActions.current
                                TextButton(onClick = { actions.setFirewall(true) }) { Text("Turn on") }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Text("${list.size} apps · $blockedCount with blocks · new apps: ${settings.newAppPolicy.name.lowercase()}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    SearchField(query, { query = it }, "Search apps")
                    Spacer(Modifier.height(10.dp))
                }
                ChipRow(AppFilter.entries.map { it to it.label }, filter, { filter = it })
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.End) {
                    Text("Wi-Fi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                    Text("Mobile", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                }
            }
            if (list.isEmpty()) item { EmptyState(Icons.Default.Public, "No apps", "Nothing matches this filter.") }
            items(list, key = { it.packageName }) { app ->
                AppRuleRow(app, ruleMap[app.packageName], usage[app.packageName]) { nav.openApp(app.packageName) }
            }
        }
    }
}

@Composable
private fun AppRuleRow(app: AppInfo, rule: AppRule?, usage: Long?, onClick: () -> Unit) {
    val ns = LocalNs.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName, app.label, 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sub = buildList {
                    if (usage != null && usage > 0) add("${Fmt.bytes(usage)} today")
                    rule?.lastSeen?.takeIf { it > 0 }?.let { add(Fmt.ago(it)) }
                    if (isEmpty()) add(if (app.system) "System app" else app.packageName)
                }.joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                if (rule?.tempAllowUntil ?: 0 > System.currentTimeMillis()) { Spacer(Modifier.width(6.dp)); Pill("temp", ns.warning) }
                if (rule?.lockdownAllowed == true) { Spacer(Modifier.width(6.dp)); Pill("lockdown", MaterialTheme.colorScheme.primary) }
                if (rule?.bypassVpn == true) { Spacer(Modifier.width(6.dp)); Pill("bypass", MaterialTheme.colorScheme.secondary) }
            }
        }
        Spacer(Modifier.width(8.dp))
        NetToggle(Icons.Default.Wifi, rule?.blockWifi == true, { updateRule(app.packageName, app.uid) { it.copy(blockWifi = !it.blockWifi) } }, enabled = rule?.bypassVpn != true)
        Spacer(Modifier.width(6.dp))
        NetToggle(Icons.Default.SignalCellularAlt, rule?.blockMobile == true, { updateRule(app.packageName, app.uid) { it.copy(blockMobile = !it.blockMobile) } }, enabled = rule?.bypassVpn != true)
    }
}

// ----------------------------------------------------------------------------------------- App detail

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(nav: NavHostController, pkg: String) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val app = remember(pkg) { g.apps.forPackage(pkg) ?: AppInfo(pkg, -1, pkg, false, true, 0) }
    val rule by g.db.appRules().observe(pkg).collectAsStateWithLifecycle(null)
    val hosts by g.db.connections().hostsForApp(pkg).collectAsStateWithLifecycle(emptyList())
    val dns by g.db.dns().observeForApp(pkg, 50).collectAsStateWithLifecycle(emptyList())
    val domainRules by g.db.domainRules().observeForApp(pkg).collectAsStateWithLifecycle(emptyList())
    val live by Accounting.live.collectAsStateWithLifecycle()
    val appLive = live.filter { it.packageName == pkg }
    val r = rule ?: AppRule(packageName = pkg, uid = app.uid)
    var hostSheet by remember { mutableStateOf<Pair<String?, String>?>(null) }
    var addRule by remember { mutableStateOf(false) }
    var showAllHosts by remember { mutableStateOf(false) }

    val usage by produceState<Triple<Long, Long, Long>?>(null, pkg) {
        val now = System.currentTimeMillis()
        value = if (g.usage.hasAccess()) {
            val t = g.usage.appUsage(Time.startOfDay(), now)[app.uid]
            val w = g.usage.appUsage(Time.daysAgo(6), now)[app.uid]
            val m = g.usage.appUsage(Time.daysAgo(29), now)[app.uid]
            Triple(t?.total ?: 0, w?.total ?: 0, m?.total ?: 0)
        } else {
            suspend fun sum(from: Long): Long = g.db.traffic().appsBetween(from, now).firstOrNull { it.packageName == pkg }?.let { it.rx + it.tx } ?: 0L
            Triple(sum(Time.startOfDay()), sum(Time.daysAgo(6)), sum(Time.daysAgo(29)))
        }
    }
    val fgBg by produceState<Pair<Long, Long>?>(null, pkg) {
        value = g.usage.appUsage(Time.daysAgo(6), System.currentTimeMillis())[app.uid]?.let { it.foreground to it.background }
    }
    val timeline by produceState(emptyList<BarData>(), pkg) {
        val buckets = g.usage.appTimeline(app.uid, Time.daysAgo(6), System.currentTimeMillis())
        value = (6 downTo 0).map { n ->
            val d = Time.daysAgo(n)
            val inDay = buckets.filter { it.start >= d && it.start < d + 86_400_000 }
            BarData(Fmt.dayName(d).take(2), listOf(inDay.sumOf { it.wifi }.toFloat(), inDay.sumOf { it.mobile }.toFloat()))
        }
    }
    val privacy by produceState<IntArray?>(null, pkg, hosts.size) {
        val dao = g.db.connections()
        val trackers = dao.distinctTrackers(pkg)
        val unenc = dao.unencryptedCount(pkg)
        val countries = dao.countriesForApp(pkg)
        val total = dao.countForApp(pkg)
        var score = 100 - minOf(45, trackers * 9) - (if (unenc > 0) minOf(25, 10 + unenc) else 0) - minOf(15, maxOf(0, countries - 2) * 5)
        if (total == 0) score = -1
        value = intArrayOf(score.coerceAtMost(100), trackers, unenc, countries, total)
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        NsTopBar(app.label, onBack = { nav.popBackStack() }, actions = {
            IconButton(onClick = { actions.openAppInfo(pkg) }) { Icon(Icons.Default.Info, "App info") }
        })
    }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, app.label, 64.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                        Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                            Pill("UID ${app.uid}", MaterialTheme.colorScheme.onSurfaceVariant)
                            if (app.system) Pill("System", ns.warning)
                            if (app.sharedPackages.isNotEmpty()) Pill("+${app.sharedPackages.size} shared", MaterialTheme.colorScheme.secondary)
                        }
                    }
                    val p = privacy
                    if (p != null && p[0] >= 0) {
                        val color = if (p[0] >= 80) ns.allowed else if (p[0] >= 50) ns.warning else ns.blocked
                        ScoreRing(p[0], color, size = 68.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${p[0]}", style = MaterialTheme.typography.titleMedium, color = color)
                                Text("privacy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Access controls
            item {
                NsCard {
                    SectionHeader("Internet access")
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                        AccessToggle(Icons.Default.Wifi, "Wi-Fi", r.blockWifi) { updateRule(pkg, app.uid) { it.copy(blockWifi = !it.blockWifi) } }
                        AccessToggle(Icons.Default.SignalCellularAlt, "Mobile", r.blockMobile) { updateRule(pkg, app.uid) { it.copy(blockMobile = !it.blockMobile) } }
                        AccessToggle(Icons.Default.TravelExplore, "Roaming", r.blockRoaming) { updateRule(pkg, app.uid) { it.copy(blockRoaming = !it.blockRoaming) } }
                        AccessToggle(Icons.Default.ScreenLockPortrait, "Screen off", r.blockScreenOff) { updateRule(pkg, app.uid) { it.copy(blockScreenOff = !it.blockScreenOff) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch("Allowed in lockdown", "Keeps working when lockdown mode blocks everything else", r.lockdownAllowed,
                        { v -> updateRule(pkg, app.uid) { it.copy(lockdownAllowed = v) } }, Icons.Default.Lock)
                    SettingSwitch("Bypass firewall", "Route this app outside the VPN (for VoIP, banking or apps that break)", r.bypassVpn,
                        { v -> updateRule(pkg, app.uid) { it.copy(bypassVpn = v) } }, Icons.Default.AltRoute)
                    SettingSwitch("Alerts for this app", null, r.notify, { v -> updateRule(pkg, app.uid) { it.copy(notify = v) } }, Icons.Default.Notifications)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Timer, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Temporary access", style = MaterialTheme.typography.bodyLarge)
                            Text(if (r.tempAllowUntil > System.currentTimeMillis()) "Allowed until ${Fmt.timeShort(r.tempAllowUntil)}" else "Allow briefly, overriding blocks",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 38.dp, top = 6.dp)) {
                        listOf(15 to "15 min", 60 to "1 hour", 0 to "Clear").forEach { (m, l) ->
                            AssistChip(onClick = {
                                val g2 = App.graph
                                g2.scope.launch {
                                    val cur = g2.db.appRules().get(pkg) ?: AppRule(packageName = pkg, uid = app.uid)
                                    g2.db.appRules().upsert(cur.copy(tempAllowUntil = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L))
                                }
                            }, label = { Text(l) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Speed, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Speed limit", style = MaterialTheme.typography.bodyLarge)
                            Text(if (r.speedLimitKbps == 0) "Unlimited" else "${r.speedLimitKbps} KB/s download", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val steps = listOf(0, 32, 64, 128, 256, 512, 1024, 2048, 5120)
                    var sliderPos by remember(r.speedLimitKbps) { mutableStateOf(steps.indexOf(r.speedLimitKbps).coerceAtLeast(0).toFloat()) }
                    Slider(sliderPos, { sliderPos = it }, valueRange = 0f..(steps.size - 1).toFloat(), steps = steps.size - 2, modifier = Modifier.padding(start = 38.dp),
                        onValueChangeFinished = { val v = steps[sliderPos.toInt()]; updateRule(pkg, app.uid) { it.copy(speedLimitKbps = v) } })
                }
            }

            // Usage
            item {
                NsCard {
                    SectionHeader("Data usage")
                    val u = usage
                    Row(Modifier.fillMaxWidth()) {
                        LabeledValue("Today", u?.let { Fmt.bytes(it.first) } ?: "…", Modifier.weight(1f))
                        LabeledValue("7 days", u?.let { Fmt.bytes(it.second) } ?: "…", Modifier.weight(1f))
                        LabeledValue("30 days", u?.let { Fmt.bytes(it.third) } ?: "…", Modifier.weight(1f))
                    }
                    if (timeline.any { b -> b.values.sum() > 0 }) {
                        Spacer(Modifier.height(16.dp))
                        StackedBarChart(timeline, listOf(ns.wifi, ns.mobile), height = 120.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                            Legend(ns.wifi, "Wi-Fi", Fmt.bytes(timeline.sumOf { it.values[0].toDouble() }.toLong()))
                            Legend(ns.mobile, "Mobile", Fmt.bytes(timeline.sumOf { it.values[1].toDouble() }.toLong()))
                        }
                    }
                    fgBg?.let { (fg, bg) ->
                        Spacer(Modifier.height(12.dp))
                        Text("Last 7 days: ${Fmt.bytes(fg)} while in use · ${Fmt.bytes(bg)} in background",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!g.usage.hasAccess()) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { actions.openUsageAccess() }) { Text("Grant Usage Access for full history") }
                    }
                }
            }

            // Privacy
            privacy?.takeIf { it[4] > 0 }?.let { p ->
                item {
                    NsCard {
                        SectionHeader("Privacy report")
                        KeyValueRow("Connections logged", "${p[4]}")
                        KeyValueRow("Tracker / ad domains", "${p[1]}")
                        KeyValueRow("Unencrypted connections", "${p[2]}")
                        KeyValueRow("Countries contacted", if (g.prefs.value.geoIpOnline) "${p[3]}" else "Enable IP geolocation")
                    }
                }
            }

            // Live
            if (appLive.isNotEmpty()) {
                item {
                    NsCard {
                        SectionHeader("Open connections (${appLive.size})")
                        appLive.sortedByDescending { it.bytesIn + it.bytesOut }.take(10).forEach { c ->
                            ConnectionLine(c.host ?: c.dstIp, "${Fmt.proto(c.protocol)} ${c.dstPort} · ${Fmt.duration(System.currentTimeMillis() - c.started)}",
                                "↓${Fmt.bytes(c.bytesIn)} ↑${Fmt.bytes(c.bytesOut)}", c.encrypted, c.category) { hostSheet = c.host to c.dstIp }
                        }
                    }
                }
            }

            // Hosts
            item {
                NsCard {
                    SectionHeader("Servers contacted (${hosts.size})", action = if (hosts.size > 8) (if (showAllHosts) "Less" else "All") else null, onAction = { showAllHosts = !showAllHosts })
                    if (hosts.isEmpty()) Text("No connections recorded yet. Turn on the firewall to log connections.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    (if (showAllHosts) hosts else hosts.take(8)).forEach { h ->
                        ConnectionLine(
                            (h.country?.let { Fmt.flag(it) + " " } ?: "") + (h.host ?: h.dstIp),
                            "${h.count} connections${if (h.blocked > 0) " · ${h.blocked} blocked" else ""}",
                            if (h.bytes > 0) Fmt.bytes(h.bytes) else "", null, h.category, blocked = h.blocked == h.count,
                        ) { hostSheet = h.host to h.dstIp }
                    }
                }
            }

            // Rules
            item {
                NsCard {
                    SectionHeader("Rules", action = "Add", onAction = { addRule = true })
                    val mine = domainRules.filter { it.packageName == pkg }
                    if (mine.isEmpty()) Text("No domain or IP rules for this app. Tap a server above to block or allow it.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    mine.forEach { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Pill(if (d.allow) "Allow" else "Block", if (d.allow) ns.allowed else ns.blocked)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.value, style = MaterialTheme.typography.bodyMedium)
                                Text("${RuleType.label(d.type)} · ${NetScope.label(d.netScope)}${if (d.expiresAt > 0) " · until ${Fmt.dateTime(d.expiresAt)}" else ""}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { g.scope.launch { g.db.domainRules().delete(d) } }) { Icon(Icons.Default.Delete, "Delete") }
                        }
                    }
                }
            }

            // DNS
            if (dns.isNotEmpty()) {
                item {
                    NsCard {
                        SectionHeader("Recent DNS lookups")
                        dns.take(12).forEach { d ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { hostSheet = d.qname to (d.answers.split(", ").firstOrNull() ?: "") }.padding(vertical = 5.dp)) {
                                Text(d.qname, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (d.blocked) ns.blocked else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${DnsType.name(d.qtype)} · ${Fmt.timeShort(d.time)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    hostSheet?.let { (h, ip) -> HostActionsSheet(nav, pkg, h, ip) { hostSheet = null } }
    if (addRule) AddRuleDialog(pkg) { addRule = false }
}

@Composable
private fun AccessToggle(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, blocked: Boolean, onClick: () -> Unit) {
    val ns = LocalNs.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp)) {
        NetToggle(icon, blocked, onClick, Modifier.size(52.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(if (blocked) "Blocked" else "Allowed", style = MaterialTheme.typography.labelSmall, color = if (blocked) ns.blocked else ns.allowed)
    }
}

@Composable
fun ConnectionLine(title: String, subtitle: String, trailing: String, encrypted: Boolean?, category: String?, blocked: Boolean = false, onClick: () -> Unit) {
    val ns = LocalNs.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (encrypted == true) { Icon(Icons.Default.Lock, null, Modifier.size(13.dp), tint = ns.allowed); Spacer(Modifier.width(4.dp)) }
                if (encrypted == false) { Pill("HTTP", ns.warning); Spacer(Modifier.width(4.dp)) }
                Text(title, style = MaterialTheme.typography.bodyMedium, color = if (blocked) ns.blocked else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                if (category != null) { Spacer(Modifier.width(6.dp)); Pill(Category.label(category), if (category == Category.MALWARE) ns.blocked else ns.warning) }
            }
        }
        if (trailing.isNotEmpty()) { Spacer(Modifier.width(8.dp)); Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
