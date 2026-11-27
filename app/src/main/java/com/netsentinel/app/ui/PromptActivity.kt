package com.netsentinel.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.netsentinel.app.App
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.ui.theme.NetSentinelTheme
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.PromptAction
import com.netsentinel.app.vpn.PromptManager

/** Little Snitch–style dialog asking whether an app may connect. */
class PromptActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(PromptManager.EXTRA_PKG) ?: run { finish(); return }
        setContent {
            val s by App.graph.prefs.flow.collectAsStateWithLifecycle()
            val pending by App.graph.prompts.pending.collectAsStateWithLifecycle()
            NetSentinelTheme(s.themeMode, s.dynamicColor) {
                val p = pending.firstOrNull { it.packageName == pkg }
                ConnectionPromptDialog(pkg, p?.target, p?.port, p?.protocol, onDismiss = { finish() }) { action ->
                    App.graph.prompts.resolve(pkg, action)
                    finish()
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
fun ConnectionPromptDialog(pkg: String, target: String?, port: Int?, proto: Int?, onDismiss: () -> Unit, onAction: (PromptAction) -> Unit) {
    val app = App.graph.apps.forPackage(pkg)
    val label = app?.label ?: pkg
    val ns = LocalNs.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        icon = { AppIcon(pkg, label, 56.dp) },
        title = { Text("$label wants to connect", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                if (target != null) {
                    Text("${target}${port?.let { ":$it" } ?: ""}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text("${proto?.let { Fmt.proto(it) } ?: ""} ${port?.let { Fmt.service(it) } ?: ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                }
                Text("Choose whether this app may use the internet. You can change this any time in the Firewall tab.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { onAction(PromptAction.ALLOW) }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ns.allowed)) { Text("Allow always") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { onAction(PromptAction.ALLOW_15_MIN) }, modifier = Modifier.weight(1f)) { Text("15 minutes") }
                    FilledTonalButton(onClick = { onAction(PromptAction.ALLOW_WIFI_ONLY) }, modifier = Modifier.weight(1f)) { Text("Wi-Fi only") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onAction(PromptAction.ALLOW_UNTIL_SCREEN_OFF) }, modifier = Modifier.fillMaxWidth()) { Text("Allow, but not while screen is off") }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { onAction(PromptAction.BLOCK) }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ns.blocked)) { Text("Block") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Decide later") } },
    )
}
