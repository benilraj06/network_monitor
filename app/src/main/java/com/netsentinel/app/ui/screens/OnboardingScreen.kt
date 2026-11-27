package com.netsentinel.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.LocalPermTick
import com.netsentinel.app.ui.Perms
import com.netsentinel.app.ui.theme.LocalNs

private data class Step(val icon: ImageVector, val title: String, val body: String, val button: String?, val granted: () -> Boolean, val action: () -> Unit)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val actions = LocalActions.current
    val ctx = LocalContext.current
    val ns = LocalNs.current
    LocalPermTick.current // recompose when permissions change
    var i by rememberSaveable { mutableIntStateOf(0) }
    val steps = listOf(
        Step(Icons.Default.Shield, "Meet NetSentinel", "See every app that uses your network, block the ones you don't trust, and get alerted when something changes. Everything stays on your phone.", null, { true }, {}),
        Step(Icons.Default.Notifications, "Live speed & alerts", "Show your current speed in the status bar and tell you about new apps, data spikes and unsafe Wi-Fi.", "Allow notifications", { Perms.notifications(ctx) }) { actions.requestNotifications() },
        Step(Icons.Default.QueryStats, "Per-app data history", "Usage Access lets NetSentinel read Android's own per-app traffic history, including Wi-Fi vs mobile and background use.", "Open Usage Access", { Perms.usage() }) { actions.openUsageAccess() },
        Step(Icons.Default.LocationOn, "Wi-Fi network names", "Android only reveals Wi-Fi names to apps with location permission. It's used to label networks, detect unsafe Wi-Fi and switch profiles. Location is never recorded.", "Allow", { Perms.location(ctx) }) { actions.requestLocation() },
        Step(Icons.Default.BatteryChargingFull, "Keep monitoring reliable", "Exempting NetSentinel from battery optimisation stops Android from pausing the monitor in the background.", "Allow", { Perms.battery(ctx) }) { actions.requestBatteryExemption() },
        Step(Icons.Default.VpnLock, "Turn on the firewall", "The firewall runs as a local VPN: traffic is inspected on your phone and never leaves it through us. This is what makes per-app blocking possible without root.", "Enable firewall", { Perms.vpn(ctx) }) { actions.requestVpn() },
    )
    val step = steps[i]
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(ns.heroStart.copy(alpha = 0.35f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.indices.forEach { k ->
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (k <= i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh))
                }
            }
            Spacer(Modifier.weight(1f))
            AnimatedContent(step, transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut()) }, label = "step") { st ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(120.dp).clip(RoundedCornerShape(36.dp)).background(Brush.linearGradient(listOf(ns.heroStart, ns.heroEnd))), contentAlignment = Alignment.Center) {
                        Icon(st.icon, null, tint = Color.White, modifier = Modifier.size(60.dp))
                    }
                    Spacer(Modifier.height(32.dp))
                    Text(st.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Text(st.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    if (st.button != null && st.granted()) {
                        Spacer(Modifier.height(20.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, null, tint = ns.allowed)
                            Spacer(Modifier.width(8.dp))
                            Text("Done", color = ns.allowed, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val granted = step.granted()
            if (step.button != null && !granted) {
                Button(onClick = step.action, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text(step.button) }
                TextButton(onClick = { if (i < steps.lastIndex) i++ else onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Skip") }
            } else {
                Button(onClick = { if (i < steps.lastIndex) i++ else onDone() }, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Text(if (i == steps.lastIndex) "Get started" else if (i == 0) "Let's set up" else "Continue")
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}
