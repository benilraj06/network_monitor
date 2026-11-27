package com.netsentinel.app.vpn

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.netsentinel.app.App
import com.netsentinel.app.Graph
import com.netsentinel.app.R
import com.netsentinel.app.data.db.AppRule
import com.netsentinel.app.monitor.Notifications
import com.netsentinel.app.ui.PromptActivity
import com.netsentinel.app.util.Fmt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class PendingPrompt(
    val packageName: String,
    val uid: Int,
    val target: String,
    val port: Int,
    val protocol: Int,
    val alreadyBlocked: Boolean,
    val time: Long = System.currentTimeMillis(),
)

enum class PromptAction { ALLOW, BLOCK, ALLOW_15_MIN, ALLOW_WIFI_ONLY, ALLOW_UNTIL_SCREEN_OFF }

/** Little Snitch–style connection prompts, delivered as heads-up notifications and an in-app dialog. */
class PromptManager(private val g: Graph) {
    private val lastShown = ConcurrentHashMap<String, Long>()
    private val _pending = MutableStateFlow<List<PendingPrompt>>(emptyList())
    val pending: StateFlow<List<PendingPrompt>> = _pending

    fun request(pkg: String, uid: Int, target: String, port: Int, proto: Int, blocked: Boolean) {
        val now = System.currentTimeMillis()
        val last = lastShown[pkg]
        if (last != null && now - last < 60_000) return
        lastShown[pkg] = now
        val p = PendingPrompt(pkg, uid, target, port, proto, blocked)
        _pending.value = _pending.value.filter { it.packageName != pkg } + p
        notify(p)
    }

    private fun notify(p: PendingPrompt) {
        val ctx = g.context
        val label = g.apps.label(p.packageName)
        val id = 10_000 + (p.packageName.hashCode() and 0xFFFF)
        fun action(a: PromptAction, req: Int) = PendingIntent.getBroadcast(
            ctx, id * 10 + req,
            Intent(ctx, PromptReceiver::class.java).putExtra(EXTRA_PKG, p.packageName).putExtra(EXTRA_ACTION, a.name).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            ctx, id, Intent(ctx, PromptActivity::class.java).putExtra(EXTRA_PKG, p.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (p.alreadyBlocked) "Blocked: $label wants to connect" else "$label wants to connect"
        val text = "${p.target}:${p.port} (${Fmt.proto(p.protocol)})"
        val n = NotificationCompat.Builder(ctx, Notifications.CH_PROMPTS)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\nChoose whether $label may use the internet."))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Allow", action(PromptAction.ALLOW, 1))
            .addAction(0, "Block", action(PromptAction.BLOCK, 2))
            .addAction(0, "15 min", action(PromptAction.ALLOW_15_MIN, 3))
            .build()
        if (!g.alerts.inQuietHours()) ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    fun resolve(pkg: String, action: PromptAction) {
        _pending.value = _pending.value.filter { it.packageName != pkg }
        g.context.getSystemService(NotificationManager::class.java).cancel(10_000 + (pkg.hashCode() and 0xFFFF))
        g.scope.launch {
            val app = g.apps.forPackage(pkg)
            val current = g.db.appRules().get(pkg) ?: AppRule(packageName = pkg, uid = app?.uid ?: -1)
            val next = when (action) {
                PromptAction.ALLOW -> current.copy(decided = true, blockWifi = false, blockMobile = false)
                PromptAction.BLOCK -> current.copy(decided = true, blockWifi = true, blockMobile = true)
                PromptAction.ALLOW_15_MIN -> current.copy(tempAllowUntil = System.currentTimeMillis() + 15 * 60_000)
                PromptAction.ALLOW_WIFI_ONLY -> current.copy(decided = true, blockWifi = false, blockMobile = true)
                PromptAction.ALLOW_UNTIL_SCREEN_OFF -> current.copy(decided = true, blockWifi = false, blockMobile = false, blockScreenOff = true)
            }
            g.db.appRules().upsert(next)
            lastShown.remove(pkg)
        }
    }

    fun dismiss(pkg: String) { _pending.value = _pending.value.filter { it.packageName != pkg } }

    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_ACTION = "action"
        const val EXTRA_ID = "id"
    }
}

class PromptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(PromptManager.EXTRA_PKG) ?: return
        val action = intent.getStringExtra(PromptManager.EXTRA_ACTION)?.let { PromptAction.valueOf(it) } ?: return
        App.graph.prompts.resolve(pkg, action)
    }
}
