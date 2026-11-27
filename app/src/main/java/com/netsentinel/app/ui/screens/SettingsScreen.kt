package com.netsentinel.app.ui.screens

import android.os.Process
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.BuildConfig
import com.netsentinel.app.data.DohProvider
import com.netsentinel.app.data.NewAppPolicy
import com.netsentinel.app.data.Settings
import com.netsentinel.app.data.ThemeMode
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.LocalPermTick
import com.netsentinel.app.ui.Perms
import com.netsentinel.app.ui.components.KeyValueRow
import com.netsentinel.app.ui.components.NsCard
import com.netsentinel.app.ui.components.NsTopBar
import com.netsentinel.app.ui.components.SectionHeader
import com.netsentinel.app.ui.components.SettingRow
import com.netsentinel.app.ui.components.SettingSwitch
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.FirewallVpnService

private fun set(block: (Settings) -> Settings) = App.graph.prefs.update(block)

@Composable
fun SettingsScreen(nav: NavHostController) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val ctx = LocalContext.current
    val tick = LocalPermTick.current
    val s by g.prefs.flow.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }
    fun reload() = FirewallVpnService.reload(ctx)

    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { NsTopBar("Settings", onBack = { nav.popBackStack() }) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NsCard {
                    SectionHeader("Permissions")
                    val perms = remember(tick) {
                        listOf(
                            Triple("Firewall (VPN)", Perms.vpn(ctx), { actions.requestVpn() }),
                            Triple("Notifications", Perms.notifications(ctx), { actions.requestNotifications() }),
                            Triple("Usage access", Perms.usage(), { actions.openUsageAccess() }),
                            Triple("Wi-Fi names (location)", Perms.location(ctx), { actions.requestLocation() }),
                            Triple("Unrestricted battery", Perms.battery(ctx), { actions.requestBatteryExemption() }),
                        )
                    }
                    perms.forEach { (label, ok, fix) ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !ok) { fix() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (ok) ns.allowed else ns.warning)
                            Spacer(Modifier.width(14.dp))
                            Text(label, Modifier.weight(1f))
                            if (!ok) Text("Grant", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    SettingRow("Always-on VPN", "Start the firewall automatically and block traffic if it stops", Icons.Default.VpnKey) { actions.openVpnSettings() }
                }
            }
            item {
                NsCard {
                    SectionHeader("Firewall")
                    SettingRow("New apps", when (s.newAppPolicy) {
                        NewAppPolicy.ALLOW -> "Allow, and alert me"
                        NewAppPolicy.ASK -> "Ask me before they connect"
                        NewAppPolicy.BLOCK -> "Block until I allow them"
                    }, Icons.Default.NewReleases) { dialog = "policy" }
                    SettingSwitch("Block newly installed apps", "Installs start with no internet access", s.blockNewInstalls, { v -> set { it.copy(blockNewInstalls = v) } }, Icons.Default.InstallMobile)
                    SettingSwitch("Lockdown mode", "Block every app except those marked \"allowed in lockdown\"", s.lockdown, { v -> set { it.copy(lockdown = v) } }, Icons.Default.Lock)
                    SettingSwitch("Block when screen is off", "Stops background data for user apps while the screen is off", s.screenOffBlockAll, { v -> set { it.copy(screenOffBlockAll = v) } }, Icons.Default.ScreenLockPortrait)
                    SettingSwitch("Block QUIC (UDP 443)", "Forces apps onto TCP so host names are visible and rules apply", s.blockQuic, { v -> set { it.copy(blockQuic = v) } }, Icons.Default.Speed)
                    SettingSwitch("Let local network bypass", "Printers, casting and NAS traffic goes direct", s.allowLan, { v -> set { it.copy(allowLan = v) }; reload() }, Icons.Default.Lan)
                    SettingRow("Domain, IP, port & country rules", null, Icons.Default.AccountTree) { nav.navigate("rules") }
                    SettingRow("Blocklists", null, Icons.Default.Block) { nav.navigate("blocklists") }
                }
            }
            item {
                NsCard {
                    SectionHeader("Privacy & DNS")
                    SettingSwitch("Encrypted DNS (DoH)", "Send app DNS lookups over HTTPS", s.dohEnabled, { v -> set { it.copy(dohEnabled = v) } }, Icons.Default.Dns)
                    if (s.dohEnabled) SettingRow("Provider", s.dohProvider.label + if (s.dohProvider == DohProvider.CUSTOM) " · ${s.dohCustomUrl}" else "", null) { dialog = "doh" }
                    SettingSwitch("IP geolocation", "Look up server countries online via ipwho.is (sends server IPs, not your data)", s.geoIpOnline,
                        { v -> set { it.copy(geoIpOnline = v) }; if (v) g.geo.backfill() }, Icons.Default.Public)
                    SettingRow("Blocked countries", if (s.blockedCountries.isEmpty()) "None" else s.blockedCountries.sorted().joinToString(" ") { Fmt.flag(it) }, Icons.Default.Flag) { dialog = "countries" }
                    SettingSwitch("Log connections", null, s.logConnections, { v -> set { it.copy(logConnections = v) } }, Icons.Default.Timeline)
                    SettingSwitch("Log DNS lookups", null, s.logDns, { v -> set { it.copy(logDns = v) } }, Icons.Default.QueryStats)
                    SettingRow("Keep logs for", "${s.logRetentionDays} days", Icons.Default.History) { dialog = "retention" }
                }
            }
            item {
                NsCard {
                    SectionHeader("Alerts")
                    SettingSwitch("New app goes online", null, s.alertNewApp, { v -> set { it.copy(alertNewApp = v) } }, Icons.Default.NewReleases)
                    SettingSwitch("App contacts a new server", "Can be noisy", s.alertNewHost, { v -> set { it.copy(alertNewHost = v) } }, Icons.Default.Public)
                    SettingSwitch("Data plan warnings", null, s.alertDataLimit, { v -> set { it.copy(alertDataLimit = v) } }, Icons.Default.DataUsage)
                    SettingSwitch("Usage spikes", "When an app uses more than ${s.spikeThresholdMb} MB in an hour", s.alertSpike, { v -> set { it.copy(alertSpike = v) } }, Icons.Default.Speed)
                    if (s.alertSpike) {
                        Slider(s.spikeThresholdMb.toFloat(), { v -> set { it.copy(spikeThresholdMb = v.toInt()) } }, valueRange = 50f..2000f, steps = 38, modifier = Modifier.padding(start = 38.dp))
                    }
                    SettingSwitch("Heavy background use", null, s.alertBackgroundHeavy, { v -> set { it.copy(alertBackgroundHeavy = v) } }, Icons.Default.BatteryChargingFull)
                    SettingSwitch("Network changes", "New Wi-Fi networks and DNS server changes", s.alertNetworkChange, { v -> set { it.copy(alertNetworkChange = v) } }, Icons.Default.Wifi)
                    SettingSwitch("Unsafe Wi-Fi & evil twins", null, s.alertUnsecuredWifi, { v -> set { it.copy(alertUnsecuredWifi = v) } }, Icons.Default.WifiFind)
                    SettingSwitch("Roaming", null, s.alertRoaming, { v -> set { it.copy(alertRoaming = v) } }, Icons.Default.SignalCellularAlt)
                    SettingSwitch("New device on Wi-Fi", "Scans your network every 30 minutes", s.alertNewDevice, { v -> set { it.copy(alertNewDevice = v) } }, Icons.Default.Devices)
                    SettingSwitch("Unencrypted traffic", "When an app sends plain HTTP", s.alertUnencrypted, { v -> set { it.copy(alertUnencrypted = v) } }, Icons.Default.Http)
                    SettingSwitch("Quiet hours", "${s.quietStartHour}:00 – ${s.quietEndHour}:00 · alerts are saved but silent", s.quietHoursEnabled, { v -> set { it.copy(quietHoursEnabled = v) } }, Icons.Default.NotificationsPaused)
                    if (s.quietHoursEnabled) SettingRow("Quiet hours time", "${s.quietStartHour}:00 – ${s.quietEndHour}:00", null) { dialog = "quiet" }
                }
            }
            item {
                NsCard {
                    SectionHeader("Notifications & data plan")
                    SettingSwitch("Live speed notification", null, s.speedNotification, { v -> set { it.copy(speedNotification = v) } }, Icons.Default.Notifications)
                    SettingSwitch("Speed in status bar", "Shows the current speed as the notification icon", s.speedInStatusBar, { v -> set { it.copy(speedInStatusBar = v) } }, Icons.Default.Speed)
                    SettingRow("Mobile data plan", if (s.planEnabled) "${Fmt.bytes(s.planLimitMb * 1024 * 1024)} · resets day ${s.cycleStartDay}" else "Not set", Icons.Default.DataUsage) { dialog = "plan" }
                }
            }
            item {
                NsCard {
                    SectionHeader("Appearance & security")
                    SettingRow("Theme", when (s.themeMode) { ThemeMode.SYSTEM -> "Follow system"; ThemeMode.DARK -> "Dark"; ThemeMode.LIGHT -> "Light" }, Icons.Default.Brightness6) { dialog = "theme" }
                    SettingSwitch("Material You colors", "Use colors from your wallpaper", s.dynamicColor, { v -> set { it.copy(dynamicColor = v) } }, Icons.Default.Colorize)
                    SettingSwitch("App lock", "Require fingerprint or screen lock to open NetSentinel", s.appLock, { v -> set { it.copy(appLock = v) } }, Icons.Default.Fingerprint)
                }
            }
            item {
                NsCard {
                    SectionHeader("Advanced")
                    SettingSwitch("Chain through SOCKS5 proxy", "Forward TCP traffic to your own proxy (e.g. a VPN provider's SOCKS endpoint)", s.socksEnabled,
                        { v -> set { it.copy(socksEnabled = v) }; reload() }, Icons.Default.VpnKey)
                    if (s.socksEnabled) SettingRow("Proxy server", if (s.socksHost.isBlank()) "Not configured" else "${s.socksHost}:${s.socksPort}", null) { dialog = "socks" }
                    SettingRow("Backup, export & packet capture", null, Icons.Default.History) { nav.navigate("backup") }
                }
            }
            item {
                NsCard {
                    SectionHeader("About")
                    KeyValueRow("Version", BuildConfig.VERSION_NAME)
                    KeyValueRow("CPU time used", Fmt.duration(Process.getElapsedCpuTime()))
                    KeyValueRow("Domains in blocklists", "%,d".format(g.blocklists.loadedCount.value))
                    Text("NetSentinel runs a local VPN on your phone. Your traffic is never sent to NetSentinel servers — there are none.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }

    when (dialog) {
        "policy" -> ChoiceDialog("New apps", NewAppPolicy.entries.map {
            it to when (it) { NewAppPolicy.ALLOW -> "Allow, and alert me"; NewAppPolicy.ASK -> "Ask me (Little Snitch style)"; NewAppPolicy.BLOCK -> "Block until I allow" }
        }, s.newAppPolicy, { v -> set { it.copy(newAppPolicy = v) } }) { dialog = null }
        "theme" -> ChoiceDialog("Theme", listOf(ThemeMode.SYSTEM to "Follow system", ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light"), s.themeMode, { v -> set { it.copy(themeMode = v) } }) { dialog = null }
        "retention" -> ChoiceDialog("Keep logs for", listOf(1, 3, 7, 14, 30, 90).map { it to "$it days" }, s.logRetentionDays, { v -> set { it.copy(logRetentionDays = v) } }) { dialog = null }
        "doh" -> {
            var custom by remember { mutableStateOf(s.dohCustomUrl) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("DNS provider") }, text = {
                LazyColumn {
                    items(DohProvider.entries) { p ->
                        Row(Modifier.fillMaxWidth().clickable { set { it.copy(dohProvider = p) } }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(s.dohProvider == p, { set { it.copy(dohProvider = p) } }); Text(p.label)
                        }
                    }
                    item { if (s.dohProvider == DohProvider.CUSTOM) OutlinedTextField(custom, { custom = it.trim() }, label = { Text("https://…/dns-query") }, singleLine = true) }
                }
            }, confirmButton = { TextButton(onClick = { set { it.copy(dohCustomUrl = custom) }; dialog = null }) { Text("Done") } })
        }
        "countries" -> {
            var text by remember { mutableStateOf(s.blockedCountries.sorted().joinToString(", ")) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Blocked countries") }, text = {
                Column {
                    Text("Two-letter country codes separated by commas, e.g. CN, RU. Requires IP geolocation; unknown locations are allowed.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(text, { text = it.uppercase() }, singleLine = false, modifier = Modifier.heightIn(min = 80.dp))
                }
            }, confirmButton = {
                TextButton(onClick = {
                    val set = text.split(',', ' ').map { it.trim() }.filter { it.length == 2 }.toSet()
                    set { it.copy(blockedCountries = set, geoIpOnline = it.geoIpOnline || set.isNotEmpty()) }
                    dialog = null
                }) { Text("Save") }
            }, dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } })
        }
        "quiet" -> {
            var range by remember { mutableStateOf(s.quietStartHour.toFloat()..(if (s.quietEndHour > s.quietStartHour) s.quietEndHour else s.quietEndHour + 24).toFloat()) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Quiet hours") }, text = {
                Column {
                    Text("${range.start.toInt() % 24}:00 – ${range.endInclusive.toInt() % 24}:00")
                    RangeSlider(range, { range = it }, valueRange = 0f..47f, steps = 46)
                }
            }, confirmButton = {
                TextButton(onClick = { set { it.copy(quietStartHour = range.start.toInt() % 24, quietEndHour = range.endInclusive.toInt() % 24) }; dialog = null }) { Text("Save") }
            })
        }
        "socks" -> {
            var host by remember { mutableStateOf(s.socksHost) }
            var port by remember { mutableStateOf(s.socksPort.toString()) }
            var user by remember { mutableStateOf(s.socksUser) }
            var pass by remember { mutableStateOf(s.socksPass) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("SOCKS5 proxy") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(host, { host = it.trim() }, label = { Text("Host") }, singleLine = true)
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(user, { user = it }, label = { Text("Username (optional)") }, singleLine = true)
                    OutlinedTextField(pass, { pass = it }, label = { Text("Password (optional)") }, singleLine = true)
                    Text("UDP traffic (including DNS) is not proxied.", style = MaterialTheme.typography.labelSmall)
                }
            }, confirmButton = {
                TextButton(onClick = { set { it.copy(socksHost = host, socksPort = port.toIntOrNull() ?: 1080, socksUser = user, socksPass = pass) }; reload(); dialog = null }) { Text("Save") }
            }, dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } })
        }
        "plan" -> PlanDialog { dialog = null }
    }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column {
            options.forEach { (v, l) ->
                Row(Modifier.fillMaxWidth().clickable { onSelect(v); onDismiss() }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(v == selected, { onSelect(v); onDismiss() }); Text(l)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}
