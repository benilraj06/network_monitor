package com.netsentinel.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.AppUsage
import com.netsentinel.app.data.DayUsage
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.LocalPermTick
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.BarData
import com.netsentinel.app.ui.components.ChipRow
import com.netsentinel.app.ui.components.LabeledValue
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.SettingSwitch
import com.netsentinel.app.ui.components.StackedBarChart
import com.netsentinel.app.ui.components.UsageBar
import com.netsentinel.app.ui.openApp
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.util.Time
import kotlinx.coroutines.launch

private enum class Period(val label: String, val days: Int) { TODAY("Today", 1), WEEK("7 days", 7), MONTH("30 days", 30), CYCLE("Billing cycle", 0) }
private enum class AppMetric(val label: String) { TOTAL("Total"), WIFI("Wi-Fi"), MOBILE("Mobile"), BACKGROUND("Background") }

@Composable
fun UsageScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val tick = LocalPermTick.current
    val settings by g.prefs.flow.collectAsStateWithLifecycle()
    var period by remember { mutableStateOf(Period.WEEK) }
    var metric by remember { mutableStateOf(AppMetric.TOTAL) }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var planDialog by remember { mutableStateOf(false) }
    val access = remember(tick) { g.usage.hasAccess() }
    val start = remember(period, settings.cycleStartDay) {
        when (period) {
            Period.TODAY -> Time.startOfDay()
            Period.CYCLE -> Time.cycleStart(settings.cycleStartDay)
            else -> Time.daysAgo(period.days - 1)
        }
    }
    val days = ((System.currentTimeMillis() - start) / 86_400_000L + 1).toInt().coerceIn(1, 31)
    val ownDaily by g.db.traffic().observeDaily(Time.daysAgo(30)).collectAsStateWithLifecycle(emptyList())
    val wifiTotals by g.db.traffic().observeWifiTotals(start).collectAsStateWithLifecycle(emptyList())

    val daily: List<DayUsage> by produceState(emptyList(), period, access, ownDaily.size) {
        val sys = if (access) g.usage.daily(days) { n -> Time.daysAgo(n) } else emptyList()
        value = if (sys.any { it.total > 0 }) sys else (days - 1 downTo 0).map { n ->
            val d = Time.daysAgo(n)
            DayUsage(d, ownDaily.filter { it.day == d && it.network == 0 }.sumOf { it.rx + it.tx }, ownDaily.filter { it.day == d && it.network == 1 }.sumOf { it.rx + it.tx })
        }
    }
    val dayRange = selectedDay?.let { i -> daily.getOrNull(i)?.let { it.day to it.day + 86_400_000L } }
    val appUsage: List<Pair<String, AppUsage>> by produceState(emptyList(), start, access, dayRange) {
        val (from, to) = dayRange ?: (start to System.currentTimeMillis())
        val sys = if (access) g.usage.appUsage(from, to).values.filter { it.total > 0 }.map { g.apps.forUid(it.uid).packageName to it } else emptyList()
        value = sys.ifEmpty { g.db.traffic().appsBetween(from, to).map { it.packageName to AppUsage(-1, wifiRx = it.rx, wifiTx = it.tx) } }
    }
    val totalRxTx: Pair<Long, Long> by produceState(0L to 0L, start, access, ownDaily.size) {
        val sys = if (access) {
            val w = g.usage.device(start, System.currentTimeMillis(), android.net.ConnectivityManager.TYPE_WIFI)
            val m = g.usage.device(start, System.currentTimeMillis(), android.net.ConnectivityManager.TYPE_MOBILE)
            (w.first + m.first) to (w.second + m.second)
        } else 0L to 0L
        value = if (sys.first + sys.second > 0) sys else {
            val rows = ownDaily.filter { it.day >= start }
            rows.sumOf { it.rx } to rows.sumOf { it.tx }
        }
    }
    val wifi = daily.sumOf { it.wifi }
    val mobile = daily.sumOf { it.mobile }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Data usage", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
            ChipRow(Period.entries.map { it to it.label }, period, { period = it; selectedDay = null })
        }
        if (!access) {
            item {
                NsCard(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("Get the full picture", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Grant Usage Access to see per-app history from before NetSentinel was installed, split by Wi-Fi, mobile, foreground and background.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    TextButton(onClick = { actions.openUsageAccess() }) { Text("Grant access") }
                }
            }
        }
        item {
            NsCard(Modifier.padding(horizontal = 16.dp)) {
                Text(Fmt.bytes(wifi + mobile), style = MaterialTheme.typography.displaySmall)
                Text("${period.label}${if (period == Period.CYCLE) " (since ${Fmt.date(start)})" else ""}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row {
                    UsageStat(Icons.Default.Wifi, "Wi-Fi", Fmt.bytes(wifi), ns.wifi, Modifier.weight(1f))
                    UsageStat(Icons.Default.SignalCellularAlt, "Mobile", Fmt.bytes(mobile), ns.mobile, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    UsageStat(Icons.Default.ArrowDownward, "Downloaded", Fmt.bytes(totalRxTx.first), ns.download, Modifier.weight(1f))
                    UsageStat(Icons.Default.ArrowUpward, "Uploaded", Fmt.bytes(totalRxTx.second), ns.upload, Modifier.weight(1f))
                }
                if (daily.size > 1) {
                    Spacer(Modifier.height(20.dp))
                    StackedBarChart(
                        daily.map { BarData(if (daily.size <= 7) Fmt.dayName(it.day).take(2) else Fmt.date(it.day).substringAfter(' '), listOf(it.wifi.toFloat(), it.mobile.toFloat())) },
                        listOf(ns.wifi, ns.mobile), selected = selectedDay, onTap = { i -> selectedDay = if (selectedDay == i) null else i },
                    )
                    Text(selectedDay?.let { "Showing apps for ${Fmt.date(daily[it].day)} · tap again to clear" } ?: "Tap a day to see which apps used data",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        // Data plan
        item {
            NsCard(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mobile data plan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { planDialog = true }) { Icon(Icons.Default.Edit, "Edit plan") }
                }
                if (!settings.planEnabled) {
                    Text("Set your monthly allowance to get warnings before you run out, and optionally block mobile data at the limit.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { planDialog = true }) { Text("Set up data plan") }
                } else {
                    val cs = Time.cycleStart(settings.cycleStartDay)
                    val ce = Time.cycleEnd(settings.cycleStartDay)
                    val used by produceState(0L, cs, access, ownDaily.size) {
                        val sys = if (access) g.usage.device(cs, System.currentTimeMillis(), android.net.ConnectivityManager.TYPE_MOBILE).let { it.first + it.second } else 0L
                        value = if (sys > 0) sys else ownDaily.filter { it.day >= cs && it.network == 1 }.sumOf { it.rx + it.tx }
                    }
                    val limit = settings.planLimitMb * 1024 * 1024
                    val frac = if (limit > 0) used.toFloat() / limit else 0f
                    val daysTotal = ((ce - cs) / 86_400_000L).coerceAtLeast(1)
                    val daysGone = ((System.currentTimeMillis() - cs) / 86_400_000L + 1).coerceAtLeast(1)
                    val projected = used * daysTotal / daysGone
                    val color = if (frac >= 1f) ns.blocked else if (frac * 100 >= settings.planWarnPercent) ns.warning else ns.allowed
                    Text("${Fmt.bytes(used)} of ${Fmt.bytes(limit)}", style = MaterialTheme.typography.headlineSmall, color = color)
                    Spacer(Modifier.height(8.dp))
                    UsageBar(frac, color, height = 12.dp)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        LabeledValue("Remaining", Fmt.bytes((limit - used).coerceAtLeast(0)), Modifier.weight(1f))
                        LabeledValue("Days left", "${(daysTotal - daysGone + 1).coerceAtLeast(0)}", Modifier.weight(1f))
                        LabeledValue("Projected", Fmt.bytes(projected), Modifier.weight(1f), if (projected > limit) ns.warning else MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Cycle resets on day ${settings.cycleStartDay} · next reset ${Fmt.date(ce)}${if (settings.planAutoBlock) " · auto-block on" else ""}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Apps
        item {
            Column(Modifier.padding(horizontal = 16.dp)) { SectionHeader("Apps") }
            ChipRow((if (access) AppMetric.entries else listOf(AppMetric.TOTAL)).map { it to it.label }, metric, { metric = it })
        }
        val sorted = appUsage.map { (p, u) ->
            p to when (metric) { AppMetric.TOTAL -> u.total; AppMetric.WIFI -> u.wifi; AppMetric.MOBILE -> u.mobile; AppMetric.BACKGROUND -> u.background }
        }.filter { it.second > 0 }.sortedByDescending { it.second }
        val max = sorted.firstOrNull()?.second?.toFloat() ?: 1f
        if (sorted.isEmpty()) item {
            Text(if (access) "No usage in this period." else "Per-app usage is recorded while the firewall runs. Grant Usage Access for full history.",
                Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(sorted.take(60), key = { it.first }) { (pkg, bytes) ->
            Row(Modifier.fillMaxWidth().clickable { nav.openApp(pkg) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, g.apps.label(pkg), 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(g.apps.label(pkg), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.bytes(bytes), style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.height(6.dp))
                    UsageBar(bytes / max, when (metric) { AppMetric.WIFI -> ns.wifi; AppMetric.MOBILE -> ns.mobile; AppMetric.BACKGROUND -> ns.warning; else -> ns.download }, height = 6.dp)
                }
            }
        }

        // Wi-Fi networks
        if (wifiTotals.isNotEmpty()) {
            item {
                NsCard(Modifier.padding(horizontal = 16.dp)) {
                    SectionHeader("By Wi-Fi network")
                    val m = wifiTotals.maxOf { it.rx + it.tx }.toFloat()
                    wifiTotals.take(10).forEach { w ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Wifi, null, tint = ns.wifi)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row { Text(w.ssid, Modifier.weight(1f)); Text(Fmt.bytes(w.rx + w.tx), style = MaterialTheme.typography.labelLarge) }
                                Spacer(Modifier.height(4.dp))
                                UsageBar((w.rx + w.tx) / m, ns.wifi, height = 5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (planDialog) PlanDialog { planDialog = false }
}

@Composable
private fun UsageStat(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        com.netsentinel.app.ui.components.IconBadge(icon, color, 36.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun PlanDialog(onDismiss: () -> Unit) {
    val g = App.graph
    val s = g.prefs.value
    var enabled by remember { mutableStateOf(s.planEnabled) }
    var limitGb by remember { mutableStateOf((s.planLimitMb / 1024.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }) }
    var day by remember { mutableStateOf(s.cycleStartDay.toFloat()) }
    var warn by remember { mutableStateOf(s.planWarnPercent.toFloat()) }
    var autoBlock by remember { mutableStateOf(s.planAutoBlock) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.DataUsage, null) },
        title = { Text("Mobile data plan") },
        text = {
            Column {
                SettingSwitch("Track data plan", null, enabled, { enabled = it })
                OutlinedTextField(limitGb, { limitGb = it }, label = { Text("Monthly allowance (GB)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(), enabled = enabled)
                Spacer(Modifier.height(12.dp))
                Text("Cycle starts on day ${day.toInt()}", style = MaterialTheme.typography.labelLarge)
                Slider(day, { day = it }, valueRange = 1f..28f, steps = 26, enabled = enabled)
                Text("Warn at ${warn.toInt()}%", style = MaterialTheme.typography.labelLarge)
                Slider(warn, { warn = it }, valueRange = 50f..95f, steps = 8, enabled = enabled)
                SettingSwitch("Block mobile data at the limit", "User apps lose mobile access until the next cycle", autoBlock, { autoBlock = it }, enabled = enabled)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val mb = ((limitGb.replace(',', '.').toDoubleOrNull() ?: 10.0) * 1024).toLong().coerceAtLeast(1)
                g.prefs.update { it.copy(planEnabled = enabled, planLimitMb = mb, cycleStartDay = day.toInt(), planWarnPercent = warn.toInt(), planAutoBlock = autoBlock) }
                g.scope.launch { g.networkWatcher.checkDataPlan() }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
