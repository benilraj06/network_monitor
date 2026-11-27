package com.netsentinel.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.netsentinel.app.App
import com.netsentinel.app.data.db.DomainRule
import com.netsentinel.app.data.db.NetScope
import com.netsentinel.app.data.db.RuleType
import com.netsentinel.app.ui.LocalActions
import com.netsentinel.app.ui.components.AppIcon
import com.netsentinel.app.ui.components.IconBadge
import com.netsentinel.app.ui.theme.LocalNs
import kotlinx.coroutines.launch

/** Value handed to a tool screen when opened from elsewhere (e.g. WHOIS for a host). */
object ToolPrefill { var value: String? = null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostActionsSheet(nav: NavHostController, pkg: String?, host: String?, ip: String, onDismiss: () -> Unit) {
    val g = App.graph
    val ns = LocalNs.current
    val actions = LocalActions.current
    val ctx = LocalContext.current
    val target = host ?: ip
    val isDomain = host != null
    fun add(rulePkg: String?, allow: Boolean) {
        g.scope.launch {
            g.db.domainRules().insert(DomainRule(packageName = rulePkg, type = if (isDomain) RuleType.DOMAIN else RuleType.IP, value = target, allow = allow))
        }
        actions.toast("${if (allow) "Allowed" else "Blocked"} $target${if (rulePkg != null) " for ${g.apps.label(rulePkg)}" else " for all apps"}")
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(target, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (host != null) Text(ip, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            g.blocklists.classify(target)?.let {
                Spacer(Modifier.height(4.dp))
                Text("Listed as ${com.netsentinel.app.vpn.Category.label(it)}", color = ns.warning, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(16.dp))
            if (pkg != null) {
                SheetAction(Icons.Default.Block, "Block for ${g.apps.label(pkg)}", ns.blocked) { add(pkg, false) }
                SheetAction(Icons.Default.CheckCircle, "Always allow for ${g.apps.label(pkg)}", ns.allowed) { add(pkg, true) }
            }
            SheetAction(Icons.Default.Shield, "Block for all apps", ns.blocked) { add(null, false) }
            SheetAction(Icons.Default.Search, "WHOIS lookup", MaterialTheme.colorScheme.primary) {
                ToolPrefill.value = if (isDomain) target.split('.').takeLast(2).joinToString(".") else ip
                onDismiss(); nav.navigate("tool/whois")
            }
            SheetAction(Icons.Default.Public, "IP location", MaterialTheme.colorScheme.primary) {
                ToolPrefill.value = ip; onDismiss(); nav.navigate("tool/ip")
            }
            SheetAction(Icons.Default.ContentCopy, "Copy", MaterialTheme.colorScheme.onSurfaceVariant) {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("host", target))
                actions.toast("Copied"); onDismiss()
            }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, 40.dp)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddRuleDialog(defaultPkg: String?, onDismiss: () -> Unit) {
    val g = App.graph
    val apps by g.apps.apps.collectAsStateWithLifecycle()
    var type by remember { mutableStateOf(RuleType.DOMAIN) }
    var value by remember { mutableStateOf("") }
    var allow by remember { mutableStateOf(false) }
    var scope by remember { mutableStateOf(NetScope.ANY) }
    var pkg by remember { mutableStateOf(defaultPkg) }
    var expiry by remember { mutableStateOf(0L) }
    var pickApp by remember { mutableStateOf(false) }
    val hint = when (type) {
        RuleType.DOMAIN -> "example.com (includes subdomains)"
        RuleType.IP -> "203.0.113.7"
        RuleType.CIDR -> "203.0.113.0/24"
        RuleType.PORT -> "25 or 6000-7000"
        else -> "Two-letter code, e.g. CN"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false to "Block", true to "Allow").forEachIndexed { i, (v, l) ->
                        SegmentedButton(selected = allow == v, onClick = { allow = v }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                    }
                }
                Text("Match", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RuleType.DOMAIN, RuleType.IP, RuleType.CIDR).forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(RuleType.label(t)) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RuleType.PORT, RuleType.COUNTRY).forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(RuleType.label(t)) })
                    }
                }
                OutlinedTextField(value, { value = it.trim() }, label = { Text(RuleType.label(type)) }, placeholder = { Text(hint) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Applies to", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { pickApp = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (pkg != null) { AppIcon(pkg!!, g.apps.label(pkg!!), 28.dp); Spacer(Modifier.width(10.dp)) }
                    Text(pkg?.let { g.apps.label(it) } ?: "All apps", Modifier.weight(1f))
                    Text("Change", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                Text("Network", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(NetScope.ANY to "All", NetScope.WIFI to "Wi-Fi", NetScope.MOBILE to "Mobile").forEach { (v, l) ->
                        FilterChip(selected = scope == v, onClick = { scope = v }, label = { Text(l) })
                    }
                }
                Text("Expires", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0L to "Never", 3_600_000L to "1 hour", 86_400_000L to "1 day").forEach { (v, l) ->
                        FilterChip(selected = expiry == v, onClick = { expiry = v }, label = { Text(l) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = {
                val v = if (type == RuleType.COUNTRY) value.uppercase() else value.lowercase()
                g.scope.launch {
                    g.db.domainRules().insert(DomainRule(packageName = pkg, type = type, value = v, allow = allow, netScope = scope,
                        expiresAt = if (expiry > 0) System.currentTimeMillis() + expiry else 0))
                }
                onDismiss()
            }) { Text("Add rule") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickApp) {
        var q by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pickApp = false },
            title = { Text("Choose app") },
            text = {
                Column {
                    OutlinedTextField(q, { q = it }, placeholder = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item {
                            Text("All apps", Modifier.fillMaxWidth().clickable { pkg = null; pickApp = false }.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.primary)
                        }
                        items(apps.filter { it.hasInternet && (q.isBlank() || it.label.contains(q, true)) }) { a ->
                            Row(Modifier.fillMaxWidth().clickable { pkg = a.packageName; pickApp = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(a.packageName, a.label, 32.dp); Spacer(Modifier.width(12.dp)); Text(a.label)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickApp = false }) { Text("Close") } },
        )
    }
}

fun copyText(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
}
