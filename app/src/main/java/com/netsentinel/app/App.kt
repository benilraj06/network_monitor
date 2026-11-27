package com.netsentinel.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.netsentinel.app.data.AppRepository
import com.netsentinel.app.data.Prefs
import com.netsentinel.app.data.UsageRepository
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.data.db.AppDatabase
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.monitor.AlertManager
import com.netsentinel.app.monitor.BlocklistUpdateWorker
import com.netsentinel.app.monitor.GeoIpResolver
import com.netsentinel.app.monitor.MonitorService
import com.netsentinel.app.monitor.NetworkWatcher
import com.netsentinel.app.monitor.Notifications
import com.netsentinel.app.monitor.ProfileManager
import com.netsentinel.app.monitor.TrafficMonitor
import com.netsentinel.app.monitor.WeeklyReportWorker
import com.netsentinel.app.net.NetworkState
import com.netsentinel.app.tools.LanScanner
import com.netsentinel.app.vpn.BlocklistManager
import com.netsentinel.app.vpn.ConnectionLogger
import com.netsentinel.app.vpn.DnsCache
import com.netsentinel.app.vpn.FirewallVpnService
import com.netsentinel.app.vpn.PromptManager
import com.netsentinel.app.vpn.RuleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class App : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        Notifications.createChannels(this)
        graph = Graph(this)
        graph.start()
    }

    companion object {
        lateinit var instance: App
            private set
        val graph: Graph get() = instance.graph
    }
}

/** Manual dependency container; one instance per process. */
class Graph(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = Prefs(context)
    val db = AppDatabase.build(context)
    val apps = AppRepository(context)
    val network = NetworkState(context)
    val usage = UsageRepository(context)
    val dnsCache = DnsCache()
    val blocklists = BlocklistManager(context, db, prefs, scope)
    val geo = GeoIpResolver(this)
    val alerts = AlertManager(this)
    val prompts = PromptManager(this)
    val rules = RuleEngine(this)
    val logger = ConnectionLogger(this)
    val traffic = TrafficMonitor(this)
    val profiles = ProfileManager(this)
    val networkWatcher = NetworkWatcher(this)
    val lan = LanScanner(this)
    val backup = com.netsentinel.app.data.BackupManager(this)

    fun start() {
        network.start()
        scope.launch(Dispatchers.IO) { apps.refresh() }
        blocklists.start()
        geo.start()
        rules.start()
        logger.start()
        traffic.start()
        profiles.start()
        networkWatcher.start()
        registerPackageReceiver()
        scheduleWork()
        if (prefs.value.onboardingDone) MonitorService.start(context)
    }

    fun onRulesChanged() {
        FirewallVpnService.instance?.reevaluate()
        FirewallVpnService.reload(context)
    }

    private fun scheduleWork() = try {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork("weekly-report", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeeklyReportWorker>(7, TimeUnit.DAYS).setInitialDelay(7, TimeUnit.DAYS).build())
        wm.enqueueUniquePeriodicWork("blocklist-update", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BlocklistUpdateWorker>(3, TimeUnit.DAYS).build())
    } catch (e: Exception) {
        android.util.Log.w("Graph", "WorkManager unavailable", e)
    }

    private fun registerPackageReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        androidx.core.content.ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pkg = i.data?.schemeSpecificPart ?: return
                val replacing = i.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                scope.launch(Dispatchers.IO) {
                    apps.refresh()
                    if (i.action == Intent.ACTION_PACKAGE_ADDED && !replacing) onPackageInstalled(pkg)
                }
            }
        }, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private suspend fun onPackageInstalled(pkg: String) {
        val app = apps.forPackage(pkg) ?: return
        if (!app.hasInternet) return
        val block = prefs.value.blockNewInstalls
        if (block) {
            db.appRules().upsert(AppRule(packageName = app.packageName, uid = app.uid, blockWifi = true, blockMobile = true, decided = true))
        }
        alerts.raise(
            AlertType.INSTALL, "New app installed: ${app.label}",
            if (block) "Internet access is blocked until you allow it." else "It can access the internet. Tap to review its permissions.",
            app.packageName,
        )
    }
}
