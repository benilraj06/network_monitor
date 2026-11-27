package com.netsentinel.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.netsentinel.app.App
import com.netsentinel.app.monitor.MonitorService
import com.netsentinel.app.ui.components.IconBadge
import com.netsentinel.app.ui.screens.ActivityScreen
import com.netsentinel.app.ui.screens.AlertsScreen
import com.netsentinel.app.ui.screens.AppDetailScreen
import com.netsentinel.app.ui.screens.BackupScreen
import com.netsentinel.app.ui.screens.BlocklistsScreen
import com.netsentinel.app.ui.screens.DevicesScreen
import com.netsentinel.app.ui.screens.FirewallScreen
import com.netsentinel.app.ui.screens.HomeScreen
import com.netsentinel.app.ui.screens.MoreScreen
import com.netsentinel.app.ui.screens.OnboardingScreen
import com.netsentinel.app.ui.screens.ProfilesScreen
import com.netsentinel.app.ui.screens.RulesScreen
import com.netsentinel.app.ui.screens.SettingsScreen
import com.netsentinel.app.ui.screens.ToolScreen
import com.netsentinel.app.ui.screens.ToolsScreen
import com.netsentinel.app.ui.screens.UsageScreen
import com.netsentinel.app.ui.screens.WebDashboardScreen
import com.netsentinel.app.ui.theme.NetSentinelTheme
import com.netsentinel.app.vpn.FirewallVpnService

/** Platform actions that screens need (permissions, documents, biometrics). */
interface UiActions {
    fun requestVpn(onResult: (Boolean) -> Unit = {})
    fun setFirewall(on: Boolean)
    fun requestNotifications()
    fun openUsageAccess()
    fun requestLocation()
    fun requestBatteryExemption()
    fun openAppInfo(pkg: String)
    fun openVpnSettings()
    fun createDocument(name: String, mime: String, onUri: (Uri) -> Unit)
    fun openDocument(mimes: Array<String>, onUri: (Uri) -> Unit)
    fun share(text: String)
    fun toast(msg: String)
    fun unlock()
}

val LocalActions = staticCompositionLocalOf<UiActions> { error("No actions") }

object Perms {
    fun notifications(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun location(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun usage() = App.graph.usage.hasAccess()
    fun battery(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    fun vpn(c: Context) = VpnService.prepare(c) == null
}

class MainActivity : FragmentActivity(), UiActions {
    private var vpnCallback: ((Boolean) -> Unit)? = null
    private var docCallback: ((Uri) -> Unit)? = null
    private lateinit var vpnLauncher: ActivityResultLauncher<Intent>
    private lateinit var permLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var createDocLauncher: ActivityResultLauncher<Intent>
    private lateinit var openDocLauncher: ActivityResultLauncher<Array<String>>
    private var locked by mutableStateOf(false)
    private var pendingRoute by mutableStateOf<String?>(null)
    private var permTick by mutableStateOf(0)
    private var backgroundAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vpnLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val ok = r.resultCode == Activity.RESULT_OK
            if (ok) FirewallVpnService.start(this)
            vpnCallback?.invoke(ok); vpnCallback = null
            permTick++
        }
        permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permTick++
            App.graph.network.refresh()
        }
        createDocLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            r.data?.data?.let { docCallback?.invoke(it) }; docCallback = null
        }
        openDocLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { docCallback?.invoke(it) }; docCallback = null
        }
        locked = App.graph.prefs.value.appLock
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)

        setContent {
            val settings by App.graph.prefs.flow.collectAsStateWithLifecycle()
            NetSentinelTheme(settings.themeMode, settings.dynamicColor) {
                CompositionLocalProvider(LocalActions provides this, LocalPermTick provides permTick) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when {
                            locked -> LockScreen { unlock() }
                            !settings.onboardingDone -> OnboardingScreen {
                                App.graph.prefs.update { it.copy(onboardingDone = true) }
                                MonitorService.start(this@MainActivity)
                            }
                            else -> AppRoot(pendingRoute) { pendingRoute = null }
                        }
                    }
                }
            }
        }
        if (locked) unlock()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute = it }
    }

    override fun onStop() {
        super.onStop()
        backgroundAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        permTick++
        if (App.graph.prefs.value.appLock && backgroundAt > 0 && System.currentTimeMillis() - backgroundAt > 30_000) {
            locked = true
            unlock()
        }
    }

    // ------------------------------------------------------------ UiActions

    override fun requestVpn(onResult: (Boolean) -> Unit) {
        val i = VpnService.prepare(this)
        if (i == null) { FirewallVpnService.start(this); onResult(true); return }
        vpnCallback = onResult
        try { vpnLauncher.launch(i) } catch (_: Exception) { onResult(false) }
    }

    override fun setFirewall(on: Boolean) {
        if (on) requestVpn { ok -> if (!ok) toast("VPN permission is needed for the firewall") }
        else FirewallVpnService.stop(this)
    }

    override fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    override fun openUsageAccess() {
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    override fun requestLocation() {
        permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    @SuppressLint("BatteryLife")
    override fun requestBatteryExemption() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun openAppInfo(pkg: String) {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) } catch (_: Exception) {}
    }

    override fun openVpnSettings() {
        try { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } catch (_: Exception) {}
    }

    override fun createDocument(name: String, mime: String, onUri: (Uri) -> Unit) {
        docCallback = onUri
        createDocLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name))
    }

    override fun openDocument(mimes: Array<String>, onUri: (Uri) -> Unit) {
        docCallback = onUri
        openDocLauncher.launch(mimes)
    }

    override fun share(text: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    override fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun unlock() {
        val bm = BiometricManager.from(this)
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (bm.canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { locked = false; return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { locked = false }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock NetSentinel").setSubtitle("Confirm it's you to change firewall rules")
            .setAllowedAuthenticators(auth).build())
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

val LocalPermTick = staticCompositionLocalOf { 0 }

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        IconBadge(Icons.Default.Fingerprint, MaterialTheme.colorScheme.primary, 88.dp)
        Spacer(Modifier.height(24.dp))
        Text("NetSentinel is locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Unlock to view activity and change rules.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab("home", "Overview", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    Tab("firewall", "Firewall", Icons.Outlined.Shield, Icons.Filled.Shield),
    Tab("activity", "Activity", Icons.Outlined.Insights, Icons.Filled.Insights),
    Tab("usage", "Usage", Icons.Outlined.BarChart, Icons.Filled.BarChart),
    Tab("more", "More", Icons.Outlined.Apps, Icons.Filled.Apps),
)

@Composable
fun AppRoot(pendingRoute: String?, onRouteConsumed: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val unread by App.graph.db.alerts().unreadCount().collectAsStateWithLifecycle(0)
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            try { nav.navigate(pendingRoute) } catch (_: Exception) {}
            onRouteConsumed()
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            AnimatedVisibility(current in tabs.map { it.route }, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEach { t ->
                        val sel = current == t.route
                        NavigationBarItem(
                            selected = sel,
                            onClick = { if (!sel) nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } },
                            icon = {
                                if (t.route == "more" && unread > 0) BadgedBox(badge = { Badge { Text("$unread") } }) { Icon(if (sel) t.selectedIcon else t.icon, null) }
                                else Icon(if (sel) t.selectedIcon else t.icon, null)
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(
            nav, startDestination = "home", modifier = Modifier.padding(bottom = pad.calculateBottomPadding()),
            enterTransition = { if (targetState.destination.route in tabs.map { it.route }) fadeIn() else slideInHorizontally { it / 4 } + fadeIn() },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
        ) {
            composable("home") { HomeScreen(nav) }
            composable("firewall") { FirewallScreen(nav) }
            composable("activity") { ActivityScreen(nav) }
            composable("usage") { UsageScreen(nav) }
            composable("more") { MoreScreen(nav) }
            composable("app/{pkg}", arguments = listOf(navArgument("pkg") { type = NavType.StringType })) {
                AppDetailScreen(nav, it.arguments?.getString("pkg") ?: "")
            }
            composable("alerts") { AlertsScreen(nav) }
            composable("tools") { ToolsScreen(nav) }
            composable("tool/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                ToolScreen(nav, it.arguments?.getString("id") ?: "ping")
            }
            composable("devices") { DevicesScreen(nav) }
            composable("rules") { RulesScreen(nav) }
            composable("blocklists") { BlocklistsScreen(nav) }
            composable("profiles") { ProfilesScreen(nav) }
            composable("settings") { SettingsScreen(nav) }
            composable("backup") { BackupScreen(nav) }
            composable("web") { WebDashboardScreen(nav) }
        }
    }
}

fun NavHostController.openApp(pkg: String) = navigate("app/$pkg")
