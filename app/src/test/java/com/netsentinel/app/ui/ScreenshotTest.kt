package com.netsentinel.app.ui

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.netsentinel.app.App
import com.netsentinel.app.data.ThemeMode
import com.netsentinel.app.data.db.AlertEntity
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.data.db.ConnectionLog
import com.netsentinel.app.data.db.DailyUsage
import com.netsentinel.app.data.db.DnsLog
import com.netsentinel.app.data.db.GeoInfo
import com.netsentinel.app.data.db.LanDevice
import com.netsentinel.app.data.db.WifiUsage
import com.netsentinel.app.monitor.SpeedSample
import com.netsentinel.app.ui.screens.ActivityScreen
import com.netsentinel.app.ui.screens.AlertsScreen
import com.netsentinel.app.ui.screens.AppDetailScreen
import com.netsentinel.app.ui.screens.BlocklistsScreen
import com.netsentinel.app.ui.screens.DevicesScreen
import com.netsentinel.app.ui.screens.FirewallScreen
import com.netsentinel.app.ui.screens.HomeScreen
import com.netsentinel.app.ui.screens.MoreScreen
import com.netsentinel.app.ui.screens.OnboardingScreen
import com.netsentinel.app.ui.screens.ProfilesScreen
import com.netsentinel.app.ui.screens.SettingsScreen
import com.netsentinel.app.ui.screens.ToolScreen
import com.netsentinel.app.ui.screens.UsageScreen
import com.netsentinel.app.ui.theme.NetSentinelTheme
import com.netsentinel.app.util.Time
import com.netsentinel.app.vpn.Accounting
import com.netsentinel.app.vpn.FirewallVpnService
import com.netsentinel.app.vpn.LiveConnection
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

private object FakeActions : UiActions {
    override fun requestVpn(onResult: (Boolean) -> Unit) {}
    override fun setFirewall(on: Boolean) {}
    override fun requestNotifications() {}
    override fun openUsageAccess() {}
    override fun requestLocation() {}
    override fun requestBatteryExemption() {}
    override fun openAppInfo(pkg: String) {}
    override fun openVpnSettings() {}
    override fun createDocument(name: String, mime: String, onUri: (Uri) -> Unit) {}
    override fun openDocument(mimes: Array<String>, onUri: (Uri) -> Unit) {}
    override fun share(text: String) {}
    override fun toast(msg: String) {}
    override fun unlock() {}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h880dp-night-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val apps = listOf(
        "com.example.chat" to "Chat", "com.example.photos" to "Photos", "com.example.maps" to "Maps", "com.example.music" to "Music",
        "com.example.news" to "Daily News", "com.example.weather" to "Weather", "com.example.shop" to "Shopping", "com.example.video" to "Video",
        "com.example.game" to "Puzzle Game", "com.example.bank" to "Bank", "com.example.mail" to "Mail", "com.example.fitness" to "Fitness",
    )

    @Before fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val spm = shadowOf(ctx.packageManager)
        apps.forEachIndexed { i, (pkg, label) ->
            spm.installPackage(PackageInfo().apply {
                packageName = pkg
                firstInstallTime = System.currentTimeMillis() - i * 86_400_000L
                requestedPermissions = arrayOf(Manifest.permission.INTERNET)
                requestedPermissionsFlags = intArrayOf(PackageInfo.REQUESTED_PERMISSION_GRANTED)
                applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = 10100 + i; nonLocalizedLabel = label; flags = 0 }
            })
        }
        val g = App.graph
        g.apps.refresh()
        g.prefs.update { it.copy(onboardingDone = true, planEnabled = true, planLimitMb = 15_360, themeMode = ThemeMode.SYSTEM, geoIpOnline = true) }
        FirewallVpnService.setRunningForTest(true)
        val now = System.currentTimeMillis()
        runBlocking {
            val db = g.db
            db.appRules().upsertAll(apps.mapIndexed { i, (pkg, _) ->
                AppRule(pkg, 10100 + i, blockWifi = i == 8, blockMobile = i == 3 || i == 7 || i == 8, blockScreenOff = i == 4,
                    lockdownAllowed = i == 9, decided = true, lastSeen = now - i * 600_000L, speedLimitKbps = if (i == 7) 512 else 0)
            })
            val hosts = listOf("api.example.com" to null, "cdn.example.net" to null, "app-measurement.com" to "tracker", "graph.example.org" to null,
                "doubleclick.net" to "ads", "push.example.com" to null, "telemetry.vendor.io" to "tracker", "images.example.net" to null)
            val ccs = listOf("US", "DE", "US", "IE", "US", "NL", "SG", "JP")
            val ips = listOf("93.184.216.34", "151.101.1.69", "142.250.80.46", "52.31.10.1", "172.217.4.66", "104.18.2.3", "13.228.1.2", "54.95.3.4")
            val coords = listOf(37.4 to -122.1, 50.1 to 8.7, 39.0 to -77.5, 53.3 to -6.3, 41.9 to -87.6, 52.4 to 4.9, 1.35 to 103.8, 35.7 to 139.7)
            ips.forEachIndexed { i, ip -> db.geo().upsert(GeoInfo(ip, ccs[i], ccs[i], null, coords[i].first, coords[i].second, null)) }
            repeat(60) { i ->
                val (h, cat) = hosts[i % hosts.size]
                val pkg = apps[i % apps.size].first
                val blocked = cat != null && i % 2 == 0 || pkg == "com.example.game"
                db.connections().insert(ConnectionLog(time = now - i * 45_000L, uid = 10100 + i % apps.size, packageName = pkg, protocol = if (i % 7 == 0) 17 else 6,
                    dstIp = ips[i % ips.size], dstPort = if (i % 9 == 0) 80 else 443, host = h, country = ccs[i % ccs.size], allowed = !blocked,
                    reason = if (blocked) (if (cat != null) "Blocklist: $cat" else "Blocked on Wi-Fi") else "Allowed", category = cat,
                    encrypted = i % 9 != 0, bytesIn = (i * 37_000L) % 900_000, bytesOut = (i * 9_000L) % 120_000))
                db.dns().insert(DnsLog(time = now - i * 30_000L, uid = 10100, packageName = pkg, qname = h, qtype = if (i % 3 == 0) 28 else 1,
                    answers = if (cat != null) "" else ips[i % ips.size], blocked = cat != null, category = cat, viaDoh = i % 2 == 0))
            }
            for (d in 0..6) {
                val day = Time.daysAgo(d)
                db.traffic().upsertDaily(DailyUsage(day, 0, (900L + 400 * sin(d.toDouble())).toLong() * 1_000_000, 80_000_000L + d * 9_000_000))
                db.traffic().upsertDaily(DailyUsage(day, 1, (300L + 150 * sin(d * 1.7)).toLong() * 1_000_000, 30_000_000L))
            }
            db.traffic().upsertWifi(WifiUsage(Time.startOfDay(), "Home Wi-Fi", 3_200_000_000, 400_000_000))
            db.traffic().upsertWifi(WifiUsage(Time.startOfDay(), "Office", 1_100_000_000, 150_000_000))
            db.traffic().upsertWifi(WifiUsage(Time.startOfDay(), "Cafe Guest", 240_000_000, 20_000_000))
            db.alerts().insert(AlertEntity(time = now - 120_000, type = AlertType.WIFI_SECURITY, title = "Unsecured Wi-Fi", message = "\"Cafe Guest\" is Open (unsecured). Others nearby can see unencrypted traffic."))
            db.alerts().insert(AlertEntity(time = now - 900_000, type = AlertType.NEW_APP, title = "Puzzle Game is online", message = "Puzzle Game connected to the internet for the first time.", packageName = "com.example.game"))
            db.alerts().insert(AlertEntity(time = now - 3_600_000, type = AlertType.SPIKE, title = "Data spike: Video", message = "Video used 612 MB in the last hour.", packageName = "com.example.video", read = true))
            db.alerts().insert(AlertEntity(time = now - 7_200_000, type = AlertType.NEW_DEVICE, title = "New device on your network", message = "192.168.1.42 (IP camera) joined Home Wi-Fi.", read = true))
            db.alerts().insert(AlertEntity(time = now - 86_000_000, type = AlertType.DATA_LIMIT, title = "80% of your data plan used", message = "12.0 GB of 15.0 GB used this cycle.", packageName = "plan-warn", read = true))
            listOf(
                LanDevice("192.168.1.1", "router.lan", null, "Router / gateway", "53,80,443", "Home Wi-Fi"),
                LanDevice("192.168.1.10", null, "Living room TV", "Chromecast / Google TV", "8008,8009", "Home Wi-Fi"),
                LanDevice("192.168.1.23", "macbook.lan", null, "Computer / server (SSH)", "22,445", "Home Wi-Fi"),
                LanDevice("192.168.1.42", null, null, "IP camera", "80,554", "Home Wi-Fi"),
                LanDevice("192.168.1.57", "printer.lan", null, "Printer", "631,9100", "Home Wi-Fi", online = false),
            ).forEach { db.lanDevices().upsert(it.copy(ssid = null)) }
        }
        val history = (0 until 300).map { i ->
            val t = now - (300 - i) * 1000L
            SpeedSample(t, (420_000 + 380_000 * sin(i / 14.0) + 250_000 * sin(i / 5.0)).toLong().coerceAtLeast(20_000), (60_000 + 45_000 * sin(i / 9.0)).toLong().coerceAtLeast(5_000))
        }
        g.traffic.inject(history, mapOf(
            "com.example.video" to SpeedSample(now, 1_450_000, 42_000), "com.example.music" to SpeedSample(now, 310_000, 8_000),
            "com.example.chat" to SpeedSample(now, 64_000, 31_000), "com.example.maps" to SpeedSample(now, 22_000, 6_000),
        ), 2_840_000_000)
        Accounting.live.value = listOf(
            LiveConnection("1", 10107, "com.example.video", 6, "151.101.1.69", 443, "cdn.example.net", now - 95_000, 48_000_000, 220_000, true, null, "ESTABLISHED"),
            LiveConnection("2", 10107, "com.example.video", 17, "142.250.80.46", 443, "video.example.com", now - 40_000, 12_000_000, 90_000, true, null, "ACTIVE"),
            LiveConnection("3", 10103, "com.example.music", 6, "104.18.2.3", 443, "stream.example.org", now - 300_000, 9_400_000, 80_000, true, null, "ESTABLISHED"),
            LiveConnection("4", 10100, "com.example.chat", 6, "52.31.10.1", 5222, "push.example.com", now - 1_800_000, 120_000, 64_000, true, null, "ESTABLISHED"),
            LiveConnection("5", 10104, "com.example.news", 6, "142.250.80.46", 443, "app-measurement.com", now - 5_000, 4_000, 12_000, true, "tracker", "ESTABLISHED"),
            LiveConnection("6", 10104, "com.example.news", 6, "93.184.216.34", 80, "legacy.example.com", now - 12_000, 230_000, 1_200, false, null, "ESTABLISHED"),
        )
    }

    private fun shot(name: String, dialog: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            NetSentinelTheme(App.graph.prefs.value.themeMode, false) {
                CompositionLocalProvider(LocalActions provides FakeActions) {
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        val nav = rememberNavController()
                        NavHost(nav, "s") { composable("s") { content() } }
                    }
                }
            }
        }
        repeat(8) { Thread.sleep(250); compose.waitForIdle() }
        if (dialog) compose.onAllNodes(androidx.compose.ui.test.isRoot())[1].captureRoboImage("../screenshots/$name.png")
        else compose.onRoot().captureRoboImage("../screenshots/$name.png")
    }

    @Test fun home() = shot("01_home") { HomeScreen(rememberNavController()) }
    @Test fun firewall() = shot("02_firewall") { FirewallScreen(rememberNavController()) }
    @Test fun appDetail() = shot("03_app_detail") { AppDetailScreen(rememberNavController(), "com.example.news") }
    @Test fun activity() = shot("04_activity_live") { ActivityScreen(rememberNavController()) }
    @Test fun usage() = shot("05_usage") { UsageScreen(rememberNavController()) }
    @Test fun alerts() = shot("06_alerts") { AlertsScreen(rememberNavController()) }
    @Test fun devices() = shot("07_devices") { DevicesScreen(rememberNavController()) }
    @Test fun more() = shot("08_more") { MoreScreen(rememberNavController()) }
    @Test fun settings() = shot("09_settings") { SettingsScreen(rememberNavController()) }
    @Test fun speed() = shot("10_speed_test") { ToolScreen(rememberNavController(), "speed") }
    @Test fun blocklists() = shot("11_blocklists") { BlocklistsScreen(rememberNavController()) }
    @Test fun profiles() = shot("12_profiles") { ProfilesScreen(rememberNavController()) }
    @Test fun onboarding() = shot("13_onboarding") { OnboardingScreen {} }
    @Test fun prompt() = shot("14_prompt", dialog = true) { ConnectionPromptDialog("com.example.game", "ads.example-network.com", 443, 6, {}) {} }

    @Test @Config(qualifiers = "w400dp-h880dp-notnight-xxhdpi")
    fun homeLight() = shot("15_home_light") { HomeScreen(rememberNavController()) }
}
