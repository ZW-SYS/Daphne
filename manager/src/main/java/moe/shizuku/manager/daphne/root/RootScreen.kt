package moe.shizuku.manager.daphne.root

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.daphne.PinyinMatcher
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.daphne.enhance.RootBridge
import moe.shizuku.manager.daphne.owner.zh
import moe.shizuku.manager.ui.component.AppIcon
import moe.shizuku.manager.ui.component.SegmentedCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PolicyApp(val uid: Int, val pkg: String, val label: String, val system: Boolean)

private fun policyLabel(ctx: Context, p: String) = when (p) {
    RootPolicy.SHELL -> ctx.zh("Shell", "Shell")
    RootPolicy.DENY -> ctx.zh("拒绝", "Deny")
    RootPolicy.HIDE -> ctx.zh("隐藏", "Hide")
    else -> ctx.zh("Root（默认）", "Root (default)")
}

private fun policySummary(ctx: Context, p: String) = when (p) {
    RootPolicy.SHELL -> ctx.zh("此应用启动的进程（su 桥 / rish / newProcess）降为 uid 2000 执行；Binder 调用不变", "Processes it starts (SU bridge / rish / newProcess) run as uid 2000; binder calls unchanged")
    RootPolicy.DENY -> ctx.zh("拒绝所有调用，授权请求直接返回拒绝", "Every call is refused, permission requests are denied")
    RootPolicy.HIDE -> ctx.zh("同“拒绝”，且不再向此应用发送服务 Binder（应用看不到服务）", "Like deny, and the binder is never delivered (the app sees no service)")
    else -> ctx.zh("按 Daphne 授权正常使用服务身份（root 启动时即 uid 0）", "Uses the service as authorized (uid 0 when started with root)")
}

/** 增强 → Root: SU bridge (both modes), per-UID policy and audit log (root service only). */
@Composable
fun RootPage(bottomPadding: Dp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uid by remember { mutableIntStateOf(-2) }
    var bridge by remember { mutableStateOf(false) }
    var preferSystem by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf(RootPolicy.suPromptEnabled(ctx)) }
    var refresh by remember { mutableIntStateOf(0) }
    var showPolicies by rememberSaveable { mutableStateOf(false) }
    var showAudit by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            uid = if (Priv.available()) Priv.uid() else -1
            bridge = uid >= 0 && RootBridge.present()
            preferSystem = uid >= 0 && RootBridge.prefersSystemSu()
        }
    }
    fun io(ok: String, block: () -> Boolean) = scope.launch {
        val r = withContext(Dispatchers.IO) { runCatching(block).getOrDefault(false) }
        Toast.makeText(ctx, if (r) ok else ctx.zh("操作失败", "Failed"), Toast.LENGTH_SHORT).show()
        refresh++
    }
    if (showPolicies) { PoliciesScreen(bottomPadding) { showPolicies = false }; return }
    if (showAudit) { AuditScreen(bottomPadding) { showAudit = false }; return }

    val isRoot = uid == 0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SegmentedCard {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(when {
                        uid == -2 -> ctx.zh("正在检查服务…", "Checking the service…")
                        uid < 0 -> ctx.zh("Daphne 服务未运行。", "Daphne's service is not running.")
                        isRoot -> ctx.zh("服务以 root（uid 0）运行：下方 Root 功能可用。", "The service runs as root (uid 0): root features below are available.")
                        else -> ctx.zh("服务以 uid $uid（adb shell）运行。按应用的 Root 策略和审计里的“降权”只在用 root 启动 Daphne 后才有意义；SU 桥在 adb 模式下只能提供 shell 权限。", "The service runs as uid $uid (adb shell). Per-UID root policy only matters when Daphne is started with root; the SU bridge only gives shell rights in adb mode.")
                    }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { Text(ctx.zh("SU 桥", "SU bridge"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(ctx.zh("由 Daphne 服务提供的 su", "A su backed by Daphne's service"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TagChip(ctx.zh("实验", "Experimental"))
                    }
                    Text(ctx.zh(
                        "部署到 ${RootBridge.DIR}/su。在支持自定义 su 路径的应用里填这个路径。命令以服务身份执行：root 启动时是真 root，adb 启动时是 shell。每个应用首次调用时需要在 Daphne 授权；所有命令记入下方审计日志。思路来自 ShizukuPlus / ShizukuX（Apache-2.0）。",
                        "Deployed to ${RootBridge.DIR}/su. Enter this path in apps that accept a custom su. Commands run as the service: real root when started with root, shell under adb. Each app must be authorized in Daphne first; every command is recorded in the audit log below. Idea from ShizukuPlus / ShizukuX (Apache-2.0)."),
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = uid >= 0, onClick = { io(ctx.zh("已部署", "Deployed")) { RootBridge.deploy(ctx) } }) {
                            Text(if (bridge) ctx.zh("重新部署", "Redeploy") else ctx.zh("部署", "Deploy"))
                        }
                        if (bridge) OutlinedButton(onClick = { io(ctx.zh("已移除", "Removed")) { RootBridge.remove() } }) { Text(ctx.zh("移除", "Remove")) }
                    }
                }
            }
        }
        item {
            SegmentedCard {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { prompt = !prompt; RootPolicy.setSuPrompt(ctx, prompt) },
                        headlineContent = { Text(ctx.zh("未授权应用调用 su 时弹出授权", "Ask when an unauthorized app runs su")) },
                        supportingContent = { Text(ctx.zh("关闭时（默认），Android 14+ 上未授权的应用拿不到服务 Binder，su 会超时失败。打开后会显示 Daphne 的授权对话框。", "Off (default): on Android 14+ an app without a grant does not get the binder and su times out. On: Daphne's permission dialog is shown."), style = MaterialTheme.typography.bodySmall) },
                        trailingContent = { Switch(checked = prompt, onCheckedChange = { prompt = it; RootPolicy.setSuPrompt(ctx, it) }) }
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = bridge) { io(ctx.zh("已保存", "Saved")) { RootBridge.setPreferSystemSu(!preferSystem) } },
                        headlineContent = { Text(ctx.zh("优先使用系统自带 su", "Prefer the system su")) },
                        supportingContent = { Text(ctx.zh("若手机已有 su（厂商 / KernelSU 等），桥直接转交给它，不经过 Daphne 授权与审计。", "When the phone has its own su, the bridge hands over to it, bypassing Daphne's grant and audit."), style = MaterialTheme.typography.bodySmall) },
                        trailingContent = { Switch(checked = preferSystem, enabled = bridge, onCheckedChange = { v -> io(ctx.zh("已保存", "Saved")) { RootBridge.setPreferSystemSu(v) } }) }
                    )
                }
            }
        }
        item { Text(ctx.zh("Root 模式", "Root mode"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
        item {
            SegmentedCard {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = uid >= 0) { showPolicies = true },
                        leadingContent = { Icon(Icons.Outlined.Security, null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(ctx.zh("按应用的 Root 策略", "Per-app root policy"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(if (isRoot) ctx.zh("每个应用：Root / Shell / 拒绝 / 隐藏（思路来自 Sui，GPL-3.0）", "Per app: root / shell / deny / hide (idea from Sui, GPL-3.0)")
                            else ctx.zh("需要用 root 启动 Daphne；adb 模式下“拒绝 / 隐藏”仍生效，“Shell”与默认相同", "Needs Daphne started with root; under adb, deny / hide still apply and shell equals default"), style = MaterialTheme.typography.bodySmall) }
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = uid >= 0) { showAudit = true },
                        leadingContent = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(ctx.zh("命令审计日志", "Command audit log"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(ctx.zh("应用通过服务启动的每个进程（su 桥、rish、newProcess），保存在服务进程内存中，服务重启即清空", "Every process apps start through the service (SU bridge, rish, newProcess); kept in the service's memory until it restarts"), style = MaterialTheme.typography.bodySmall) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PoliciesScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    androidx.activity.compose.BackHandler(onBack = onBack)
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<PolicyApp>?>(null) }
    var policies by remember { mutableStateOf(RootPolicy.policies(ctx)) }
    var editing by remember { mutableStateOf<PolicyApp?>(null) }
    LaunchedEffect(system) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA).asSequence()
                .filter { it.packageName != ctx.packageName }
                .filter { system || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || it.uid in policies }
                .map { PolicyApp(it.uid, it.packageName, runCatching { it.loadLabel(pm).toString() }.getOrDefault(it.packageName), (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) }
                .distinctBy { it.uid }
                .sortedWith(compareBy<PolicyApp> { it.uid !in policies }.thenBy { it.label.lowercase() })
                .toList()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(ctx.zh("‹ 返回", "‹ Back")) }
            Text(ctx.zh("按应用的 Root 策略", "Per-app root policy"), style = MaterialTheme.typography.titleMedium)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text(ctx.zh("搜索（支持拼音 / 首字母）", "Search")) })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            FilterChip(selected = system, onClick = { system = !system }, label = { Text(ctx.zh("显示系统应用", "Show system apps")) })
        }
        Text(ctx.zh("策略按 UID 生效（共享 UID 的应用一起变）。", "Policies apply per UID (apps sharing a UID change together)."),
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = apps?.filter { query.isBlank() || PinyinMatcher.matches(it.label, query, it.pkg) }
        if (list == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.uid }) { a ->
                val p = policies[a.uid] ?: RootPolicy.ROOT
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { editing = a },
                        leadingContent = { AppIcon(a.pkg) },
                        headlineContent = { Text(a.label, maxLines = 1) },
                        supportingContent = { Text("${a.pkg} · uid ${a.uid}", style = MaterialTheme.typography.bodySmall, maxLines = 1) },
                        trailingContent = { if (p != RootPolicy.ROOT) TagChip(policyLabel(ctx, p)) }
                    )
                }
            }
        }
    }
    editing?.let { a ->
        val current = policies[a.uid] ?: RootPolicy.ROOT
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(a.label, maxLines = 1) },
            text = {
                Column {
                    RootPolicy.all.forEach { p ->
                        Row(Modifier.fillMaxWidth().clickable {
                            RootPolicy.setPolicy(ctx, a.uid, p); policies = RootPolicy.policies(ctx); editing = null
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = p == current, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(policyLabel(ctx, p))
                                Text(policySummary(ctx, p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text(ctx.zh("关闭", "Close")) } }
        )
    }
}

@Composable
private fun AuditScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    androidx.activity.compose.BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<RootPolicy.AuditEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val pm = ctx.packageManager
    LaunchedEffect(reload) {
        val r = withContext(Dispatchers.IO) { RootPolicy.auditLog() }
        failed = r == null; entries = r.orEmpty()
    }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(ctx.zh("‹ 返回", "‹ Back")) }
            Text(ctx.zh("命令审计日志", "Command audit log"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { reload++ }) { Text(ctx.zh("刷新", "Refresh")) }
            TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { RootPolicy.clearAuditLog() }; reload++ } }) { Text(ctx.zh("清空", "Clear")) }
        }
        val list = entries
        when {
            list == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            failed -> Text(ctx.zh("读取失败：服务未运行，或服务版本不支持（需 Daphne 1.0.4 服务，重启服务后生效）。", "Could not read: the service is not running or predates 1.0.4 (restart the service)."), Modifier.padding(16.dp))
            list.isEmpty() -> Text(ctx.zh("暂无记录。", "Nothing recorded yet."), Modifier.padding(16.dp))
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(list) { e ->
                    val pkg = remember(e.uid) { runCatching { pm.getPackagesForUid(e.uid)?.firstOrNull() }.getOrNull() }
                    val label = remember(e.uid) { pkg?.let { runCatching { pm.getApplicationInfo(it, 0).loadLabel(pm).toString() }.getOrNull() } ?: "uid ${e.uid}" }
                    SegmentedCard {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                                TagChip("${e.route} · ${e.outcome}")
                            }
                            Text(fmt.format(Date(e.time)) + " · uid ${e.uid}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SelectionContainer { Text(e.command, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                        }
                    }
                }
            }
        }
    }
}
