package com.netsentinel.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.db.AppBytes
import com.netsentinel.app.net.NetType
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.ConnectionPromptDialog
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.ChipRow
import com.netsentinel.app.ui.components.DonutChart
import com.netsentinel.app.ui.components.IconBadge
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.Pill
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.SpeedChart
import com.netsentinel.app.ui.components.UsageBar
import com.netsentinel.app.ui.openApp
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.util.Time
import com.netsentinel.app.vpn.FirewallVpnService
import kotlinx.coroutines.launch

private enum class Range(val label: String) { LIVE("Live"), HOUR("1 hour"), DAY("24 hours") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavHostController) {
    val g = App.graph
    val actions = LocalActions.current
    val ns = LocalNs.current
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    val running by FirewallVpnService.running.collectAsStateWithLifecycle()
    val net by g.network.info.collectAsStateWithLifecycle()
    val speed by g.traffic.speed.collectAsStateWithLifecycle()
    val history by g.traffic.history.collectAsStateWithLifecycle()
    val appSpeeds by g.traffic.appSpeeds.collectAsStateWithLifecycle()
    val today by g.traffic.today.collectAsStateWithLifecycle()
    val unread by g.db.alerts().unreadCount().collectAsStateWithLifecycle(0)
    val dayStart = remember { Time.startOfDay() }
    val blockedConn by g.db.connections().blockedCount(dayStart).collectAsStateWithLifecycle(0)
    val blockedDns by g.db.dns().blockedCount(dayStart).collectAsStateWithLifecycle(0)
    val daily by g.db.traffic().observeDaily(dayStart).collectAsStateWithLifecycle(emptyList())
    val alerts by g.db.alerts().observeAll().collectAsStateWithLifecycle(emptyList())
    val profiles by g.db.profiles().observeAll().collectAsStateWithLifecycle(emptyList())
    val pending by g.prompts.pending.collectAsStateWithLifecycle()
    var range by remember { mutableStateOf(Range.LIVE) }
    val minutes by g.db.traffic().observeMinutes(remember(range) { System.currentTimeMillis() - if (range == Range.DAY) 86_400_000L else 3_600_000L })
        .collectAsStateWithLifecycle(emptyList())
    var drill by remember { mutableStateOf<Pair<String, List<AppBytes>>?>(null) }
    var promptFor by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NetSentinel", style = MaterialTheme.typography.headlineMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (net.type) { NetType.WIFI -> Icons.Default.Wifi; NetType.MOBILE -> Icons.Default.SignalCellularAlt; NetType.NONE -> Icons.Default.WifiOff; else -> Icons.Default.Public },
                            null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(net.label + if (net.unsecured) " · unsecured" else "", style = MaterialTheme.typography.bodySmall,
                            color = if (net.unsecured) ns.warning else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { nav.navigate("alerts") }) {
                    BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) { Icon(Icons.Default.Notifications, "Alerts") }
                }
                IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Default.Settings, "Settings") }
            }
        }

        // Firewall hero
        item {
            val brush = Brush.linearGradient(if (running) listOf(ns.heroStart, ns.heroEnd) else listOf(ns.heroOffStart, ns.heroOffEnd))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(brush).clickable { nav.navigate("firewall") }.padding(20.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Icon(if (running) Icons.Outlined.GppGood else Icons.Outlined.GppMaybe, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (running) "Protected" else "Firewall off", color = Color.White, style = MaterialTheme.typography.titleLarge)
                            Text(
                                if (running) "${blockedConn + blockedDns} blocked today" else "Turn on to control app connections",
                                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Switch(
                            checked = running, onCheckedChange = { actions.setFirewall(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Color.White.copy(alpha = 0.35f), checkedThumbColor = Color.White,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.15f), uncheckedThumbColor = Color.White.copy(alpha = 0.8f), uncheckedBorderColor = Color.Transparent),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HeroChip(if (settings.lockdown) Icons.Default.Lock else Icons.Default.LockOpen, if (settings.lockdown) "Lockdown on" else "Lockdown") {
                            g.prefs.update { it.copy(lockdown = !it.lockdown) }
                        }
                        HeroChip(Icons.Default.Tune, profiles.firstOrNull { it.id == settings.activeProfileId }?.name ?: "Profiles") { nav.navigate("profiles") }
                        HeroChip(Icons.Default.TravelExplore, "$blockedDns trackers") { nav.navigate("activity") }
                    }
                }
            }
        }

        if (pending.isNotEmpty()) {
            item {
                NsCard(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("Waiting for your decision", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.height(8.dp))
                    pending.take(4).forEach { p ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { promptFor = p.packageName }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(p.packageName, g.apps.label(p.packageName), 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.apps.label(p.packageName), style = MaterialTheme.typography.bodyLarge)
                                Text("${p.target}:${p.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Pill("Review", MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }

        // Live speed
        item {
            NsCard(Modifier.animateContentSize()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    SpeedNumber(Icons.Default.ArrowDownward, Fmt.speed(speed.rx), "Download", ns.download, Modifier.weight(1f))
                    SpeedNumber(Icons.Default.ArrowUpward, Fmt.speed(speed.tx), "Upload", ns.upload, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                ChipRow(Range.entries.map { it to it.label }, range, { range = it }, contentPadding = PaddingValues(0.dp))
                Spacer(Modifier.height(8.dp))
                when (range) {
                    Range.LIVE -> {
                        val h = history.takeLast(300)
                        SpeedChart(h.map { it.rx }, h.map { it.tx }, onTap = { i ->
                            val t = h.getOrNull(i)?.time ?: return@SpeedChart
                            val m = Time.minute(t)
                            scope.launch {
                                val list = if (System.currentTimeMillis() - t < 60_000) appSpeeds.map { AppBytes(it.key, it.value.rx, it.value.tx) }
                                else g.db.traffic().appsBetween(m, m + 60_000)
                                drill = "Apps around ${Fmt.time(t)}" to list.sortedByDescending { it.rx + it.tx }
                            }
                        })
                        Text("Tap the graph to see which apps were using the network", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        val bucket = if (range == Range.DAY) 15 else 1
                        val grouped = minutes.groupBy { it.minute / (bucket * 60_000L) }.toSortedMap().values.toList()
                        SpeedChart(grouped.map { l -> l.sumOf { it.rx } }, grouped.map { l -> l.sumOf { it.tx } }, formatMax = { Fmt.bytes(it) + "/${bucket}m" }, onTap = { i ->
                            val l = grouped.getOrNull(i) ?: return@SpeedChart
                            val from = l.first().minute; val to = l.last().minute + 60_000
                            scope.launch { drill = "Apps ${Fmt.timeShort(from)}–${Fmt.timeShort(to)}" to g.db.traffic().appsBetween(from, to) }
                        })
                        if (grouped.isEmpty()) Text("History builds up while NetSentinel runs.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Active apps
        item {
            NsCard {
                SectionHeader("Using the network now", action = "Activity", onAction = { nav.navigate("activity") })
                val active = appSpeeds.entries.filter { it.value.total > 0 }.sortedByDescending { it.value.total }.take(5)
                if (!running) {
                    Text("Turn on the firewall to see live speed for each app.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (active.isEmpty()) {
                    Text("No app is transferring data right now.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val max = active.first().value.total.toFloat()
                    active.forEach { (pkg, s) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { nav.openApp(pkg) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg, g.apps.label(pkg), 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.apps.label(pkg), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                UsageBar(s.total / max, ns.download, height = 6.dp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("↓ ${Fmt.speed(s.rx)}", style = MaterialTheme.typography.labelMedium, color = ns.download)
                                Text("↑ ${Fmt.speed(s.tx)}", style = MaterialTheme.typography.labelMedium, color = ns.upload)
                            }
                        }
                    }
                }
            }
        }

        // Today
        item {
            val wifi = daily.filter { it.network == 0 }.sumOf { it.rx + it.tx }
            val mobile = daily.filter { it.network == 1 }.sumOf { it.rx + it.tx }
            NsCard(onClick = { nav.navigate("usage") }) {
                SectionHeader("Today")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DonutChart(listOf(wifi.toFloat() to ns.wifi, mobile.toFloat() to ns.mobile), size = 110.dp) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Fmt.bytes(today), style = MaterialTheme.typography.titleMedium)
                            Text("total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(20.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Legend(ns.wifi, "Wi-Fi", Fmt.bytes(wifi))
                        Legend(ns.mobile, "Mobile", Fmt.bytes(mobile))
                        if (settings.planEnabled) {
                            val cycleStart = Time.cycleStart(settings.cycleStartDay)
                            val used by produceMobileCycle(cycleStart)
                            val limit = settings.planLimitMb * 1024 * 1024
                            val frac = if (limit > 0) used.toFloat() / limit else 0f
                            Column(Modifier.width(150.dp)) {
                                Text("Plan ${Fmt.bytes(used)} / ${Fmt.bytes(limit)}", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.height(4.dp))
                                UsageBar(frac, if (frac >= 1f) ns.blocked else if (frac * 100 >= settings.planWarnPercent) ns.warning else ns.allowed, height = 6.dp)
                            }
                        }
                    }
                }
            }
        }

        // Alerts preview
        if (alerts.isNotEmpty()) {
            item {
                NsCard {
                    SectionHeader("Recent alerts", action = "See all", onAction = { nav.navigate("alerts") })
                    alerts.take(3).forEach { a -> AlertRow(a, compact = true) { a.packageName?.let { p -> if (g.apps.forPackage(p) != null) nav.openApp(p) else nav.navigate("alerts") } ?: nav.navigate("alerts") } }
                }
            }
        }

        // Quick tools
        item {
            SectionHeader("Quick tools", action = "All tools", onAction = { nav.navigate("tools") })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuickTool(Icons.Default.Speed, "Speed test", ns.download, Modifier.weight(1f)) { nav.navigate("tool/speed") }
                QuickTool(Icons.Default.Devices, "Devices", ns.upload, Modifier.weight(1f)) { nav.navigate("devices") }
                QuickTool(Icons.Default.NetworkCheck, "Ping", ns.wifi, Modifier.weight(1f)) { nav.navigate("tool/ping") }
                QuickTool(Icons.Default.Public, "My IP", ns.warning, Modifier.weight(1f)) { nav.navigate("tool/ip") }
            }
        }
    }

    drill?.let { (title, list) ->
        ModalBottomSheet(onDismissRequest = { drill = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                if (list.isEmpty()) Text("No per-app data for this moment. Per-app history is recorded while the firewall is on.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.take(12).forEach { a ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { drill = null; nav.openApp(a.packageName) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(a.packageName, g.apps.label(a.packageName), 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(g.apps.label(a.packageName), Modifier.weight(1f))
                        Text(Fmt.bytes(a.rx + a.tx), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
    promptFor?.let { pkg ->
        val p = pending.firstOrNull { it.packageName == pkg }
        ConnectionPromptDialog(pkg, p?.target, p?.port, p?.protocol, onDismiss = { promptFor = null }) { a -> g.prompts.resolve(pkg, a); promptFor = null }
    }
}

@Composable
private fun produceMobileCycle(start: Long) = androidx.compose.runtime.produceState(0L, start) {
    val g = App.graph
    while (true) {
        val sys = if (g.usage.hasAccess()) g.usage.device(start, System.currentTimeMillis(), android.net.ConnectivityManager.TYPE_MOBILE).let { it.first + it.second } else 0L
        value = if (sys > 0) sys else g.db.traffic().dailySince(start).filter { it.network == 1 }.sumOf { it.rx + it.tx }
        kotlinx.coroutines.delay(30_000)
    }
}

@Composable
private fun HeroChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun SpeedNumber(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
fun Legend(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun QuickTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    NsCard(modifier, onClick = onClick, padding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            IconBadge(icon, tint, 40.dp)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, fontSize = 12.sp)
        }
    }
}
