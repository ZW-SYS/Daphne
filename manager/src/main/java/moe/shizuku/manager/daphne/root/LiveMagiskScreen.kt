package moe.shizuku.manager.daphne.root

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.daphne.owner.zh
import moe.shizuku.manager.ui.component.SegmentedCard

/** 模块 → 实时 Magisk. */
@Composable
fun LiveMagiskPage(bottomPadding: Dp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var det by remember { mutableStateOf<LiveMagisk.Detection?>(null) }
    var detecting by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var picked by remember { mutableStateOf<LiveMagisk.ApkInfo?>(null) }
    var output by remember { mutableStateOf("") }
    var confirmDownload by remember { mutableStateOf<LiveMagisk.Release?>(null) }
    var confirmStart by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(LiveMagisk.autoStart(ctx)) }

    LaunchedEffect(refresh) {
        detecting = true
        det = withContext(Dispatchers.IO) { LiveMagisk.detect(ctx) }
        detecting = false
    }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun stage(info: LiveMagisk.ApkInfo) {
        busy = ctx.zh("正在提取并复制 Magisk ${info.version}…", "Extracting Magisk ${info.version}…")
        scope.launch {
            val err = withContext(Dispatchers.IO) { runCatching { LiveMagisk.stage(ctx, info) }.getOrElse { it.message ?: it.toString() } }
            busy = null
            toast(err ?: ctx.zh("已准备好 Magisk ${info.version}", "Magisk ${info.version} staged"))
            refresh++
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = ctx.zh("正在检查 APK…", "Checking the APK…")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { LiveMagisk.inspect(ctx, LiveMagisk.importApk(ctx, uri)) } }
            busy = null
            r.onSuccess { picked = it; stage(it) }.onFailure { toast(it.message ?: it.toString()) }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ctx.zh("实时 Magisk（面具模块）", "Live Magisk (modules)"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TagChip(ctx.zh("实验 · 未经实机测试", "Experimental · untested"))
                    }
                    Text(ctx.zh(
                        "给“自带 root 能让 Daphne 以 root 运行、但装不了 Magisk”的手机用：按 Magisk 官方 scripts/avd_setup.sh 的流程，在不修补 boot 的情况下临时启动官方 Magisk（magiskd），然后在 Magisk 应用里管理模块。参考了 SnuSnuRoot（voidnullvalue）在真机上的同类做法。",
                        "For phones whose built-in root can run Daphne as root but cannot install Magisk: following Magisk's official scripts/avd_setup.sh, the official Magisk (magiskd) is started without patching boot; manage modules in the Magisk app. SnuSnuRoot (voidnullvalue) does the same on real hardware."),
                        style = MaterialTheme.typography.bodySmall)
                    Text(ctx.zh(
                        "• 不持久：重启手机就全部消失（这也是关闭方法）。\n• 需要真正的 root（uid 0）并且能热加载 SELinux 策略（magiskpolicy --live）。\n• 启动时会停止并重新启动 Android 框架一次（软重启，Daphne 也会被重启）。\n• 不向 boot / system 写任何东西，变砖风险低；最坏情况下框架没起来，长按电源键重启即可恢复。\n• 不要在 Magisk 应用里点“安装 / 修补 / 附加设置”。新装的模块要在下次启动实时 Magisk 后才生效。",
                        "• Not persistent: a reboot removes everything (that is also how to turn it off).\n• Needs real root (uid 0) and live SELinux policy loading (magiskpolicy --live).\n• Starting it stops and restarts the Android framework once (soft restart; Daphne restarts too).\n• Nothing is written to boot / system, so bootloop risk is low; worst case the framework stays down — hold power to reboot.\n• Do not use Install / Patch / Additional setup in the Magisk app. New modules apply after the next live start."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Text(ctx.zh("1 · 检测", "1 · Checks"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
        item {
            SegmentedCard {
                Column {
                    val d = det
                    if (detecting) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(ctx.zh("检测中…", "Checking…"))
                    } else if (d == null) {
                        Check(false, ctx.zh("Daphne 服务未运行", "Daphne's service is not running"), ctx.zh("先在首页用 root 启动 Daphne", "Start Daphne with root on the home page first"))
                    } else {
                        Check(d.isRoot, ctx.zh("服务身份：uid ${d.uid}", "Service uid ${d.uid}"), if (d.isRoot) ctx.zh("root，满足", "root") else ctx.zh("需要用 root 启动 Daphne（adb 模式无法使用）", "Start Daphne with root (adb mode cannot do this)"))
                        Check(d.globalNs ?: false, ctx.zh("全局挂载命名空间", "Global mount namespace"),
                            if (d.globalNs == true) ctx.zh("与 init 相同", "same as init") else ctx.zh("服务不在全局命名空间；脚本会用 busybox nsenter -t 1 -m 进入（需要 root 允许）", "not global; the script enters init's namespace with busybox nsenter"), warn = d.globalNs != true)
                        Check(when (d.policy) { "ok" -> true; "fail" -> false; else -> null },
                            "SELinux：${d.selinux.ifBlank { "?" }}",
                            ctx.zh("上下文 ${d.context.ifBlank { "?" }}；", "context ${d.context.ifBlank { "?" }}; ") + when (d.policy) {
                                "ok" -> ctx.zh("magiskpolicy --live 热加载成功", "magiskpolicy --live works")
                                "fail" -> ctx.zh("热加载策略失败：这个 root 无法运行 Magisk", "live policy load failed: this root cannot run Magisk")
                                else -> if (d.selinux.equals("Permissive", true)) ctx.zh("宽容模式，通常可以加载；准备 Magisk 后点“测试策略加载”", "permissive, usually fine; stage Magisk and run the policy test")
                                else ctx.zh("强制模式：需要 su 域允许加载策略，准备 Magisk 后点“测试策略加载”确认", "enforcing: the su domain must be allowed to load policy; stage Magisk and run the test")
                            })
                        Check(d.linker, ctx.zh("动态链接器 /system/bin/linker", "Dynamic linker"), if (d.linker) ctx.zh("存在", "present") else ctx.zh("缺失", "missing"))
                        Check(null, "ABI：${d.abi}", ctx.zh("将使用 APK 内 lib/${d.abi} 的二进制", "binaries from lib/${d.abi} in the APK"))
                        Check(if (d.magiskd) true else null, ctx.zh("magiskd", "magiskd"),
                            if (d.magiskd) ctx.zh("正在运行" + (d.live?.let { "（实时模式，$it）" } ?: ""), "running" + (d.live?.let { " (live, $it)" } ?: "")) else ctx.zh("未运行", "not running"))
                    }
                    TextButton(onClick = { refresh++ }, modifier = Modifier.padding(start = 8.dp)) { Text(ctx.zh("重新检测", "Check again")) }
                }
            }
        }
        item { Text(ctx.zh("2 · 准备 Magisk", "2 · Get Magisk"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(det?.version?.let { ctx.zh("已准备：Magisk $it（${LiveMagisk.W}）", "Staged: Magisk $it (${LiveMagisk.W})") }
                        ?: ctx.zh("选择官方 Magisk APK，或让 Daphne 从 GitHub（topjohnwu/Magisk）下载最新正式版。Daphne 本身不内置 Magisk。", "Pick an official Magisk APK, or let Daphne download the latest release from GitHub (topjohnwu/Magisk). Daphne does not bundle Magisk."),
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = busy == null && det?.isRoot == true, onClick = { pick.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) }) { Text(ctx.zh("选择 APK", "Pick APK")) }
                        OutlinedButton(enabled = busy == null && det?.isRoot == true, onClick = {
                            busy = ctx.zh("正在查询最新版本…", "Looking up the latest release…")
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { runCatching { LiveMagisk.latestRelease() } }
                                busy = null
                                r.onSuccess { confirmDownload = it }.onFailure { toast(it.message ?: it.toString()) }
                            }
                        }) { Text(ctx.zh("下载最新版", "Download latest")) }
                    }
                    if (det?.staged == true) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = busy == null, onClick = {
                            busy = ctx.zh("正在测试策略加载…", "Testing policy load…")
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { LiveMagisk.testPolicy() }
                                busy = null; output = r?.second ?: ctx.zh("服务未运行", "service not running"); refresh++
                            }
                        }) { Text(ctx.zh("测试策略加载", "Test policy load")) }
                        TextButton(enabled = busy == null, onClick = { scope.launch { withContext(Dispatchers.IO) { LiveMagisk.unstage() }; refresh++ } }) { Text(ctx.zh("删除文件", "Delete files")) }
                    }
                    busy?.let { b ->
                        Text(b, style = MaterialTheme.typography.bodySmall)
                        val p = progress
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item { Text(ctx.zh("3 · 启动", "3 · Start"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val d = det
                    val ready = d != null && d.isRoot && d.staged && d.policy != "fail" && !d.magiskd
                    Button(enabled = ready && busy == null, onClick = { confirmStart = true }, modifier = Modifier.fillMaxWidth()) { Text(ctx.zh("启动 Magisk", "Start Magisk")) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = d?.staged == true, onClick = { scope.launch { output = withContext(Dispatchers.IO) { LiveMagisk.log() }.orEmpty().ifBlank { ctx.zh("（暂无日志）", "(no log)") } } }) { Text(ctx.zh("查看日志", "Show log")) }
                        OutlinedButton(onClick = {
                            val i = ctx.packageManager.getLaunchIntentForPackage("com.topjohnwu.magisk")
                            if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else toast(ctx.zh("Magisk 应用未安装（启动时会自动安装）", "Magisk app not installed (installed on start)"))
                        }) { Text(ctx.zh("打开 Magisk", "Open Magisk")) }
                    }
                }
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { auto = !auto; LiveMagisk.setAutoStart(ctx, auto) },
                    headlineContent = { Text(ctx.zh("开机自动启动", "Start after boot")) },
                    supportingContent = { Text(ctx.zh("Daphne 的 root 服务开机自启后自动运行一次（每次开机都会多一次软重启）。需要在设置里打开“开机启动”并用 root 启动。每次开机最多尝试一次，不会循环。", "Runs once after Daphne's root service autostarts (one extra soft restart per boot). Needs start-on-boot with root. At most one attempt per boot, so it cannot loop."), style = MaterialTheme.typography.bodySmall) },
                    trailingContent = { Switch(checked = auto, onCheckedChange = { auto = it; LiveMagisk.setAutoStart(ctx, it) }) }
                )
            }
        }
        if (output.isNotBlank()) item {
            SegmentedCard {
                SelectionContainer { Text(output, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }

    confirmDownload?.let { r ->
        AlertDialog(
            onDismissRequest = { confirmDownload = null },
            title = { Text(ctx.zh("下载 ${r.name}？", "Download ${r.name}?")) },
            text = { Text(ctx.zh("来源：github.com/topjohnwu/Magisk 最新 Release ${r.tag}，约 ${r.size / 1024 / 1024} MB。", "From the latest release ${r.tag} of github.com/topjohnwu/Magisk, about ${r.size / 1024 / 1024} MB.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDownload = null
                    busy = ctx.zh("正在下载 ${r.name}…", "Downloading ${r.name}…"); progress = 0f
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { LiveMagisk.inspect(ctx, LiveMagisk.download(ctx, r) { p -> progress = p }) }
                        }
                        progress = null; busy = null
                        res.onSuccess { picked = it; stage(it) }.onFailure { toast(it.message ?: it.toString()) }
                    }
                }) { Text(ctx.zh("下载", "Download")) }
            },
            dismissButton = { TextButton(onClick = { confirmDownload = null }) { Text(ctx.zh("取消", "Cancel")) } }
        )
    }
    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            icon = { Icon(Icons.Outlined.WarningAmber, null) },
            title = { Text(ctx.zh("启动实时 Magisk？", "Start live Magisk?")) },
            text = { Text(ctx.zh("屏幕会黑一下，Android 框架会重新启动（软重启），所有应用都会被关闭。这个功能没有在真机上测试过。如果长时间停在黑屏或开机动画，长按电源键重启手机即可恢复原状。", "The screen goes dark while the Android framework restarts (soft restart); every app is closed. This has not been tested on a real device. If it stays on a black screen or the boot animation, hold the power key to reboot and everything is back as before.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmStart = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { LiveMagisk.start() }
                        toast(if (ok) ctx.zh("已开始，框架即将重启…", "Started, the framework will restart…") else ctx.zh("启动失败，见日志", "Failed, see the log"))
                    }
                }) { Text(ctx.zh("启动", "Start")) }
            },
            dismissButton = { TextButton(onClick = { confirmStart = false }) { Text(ctx.zh("取消", "Cancel")) } }
        )
    }
}

@Composable
private fun Check(ok: Boolean?, title: String, detail: String, warn: Boolean = false) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(
                when { ok == true -> Icons.Outlined.CheckCircle; warn -> Icons.Outlined.WarningAmber; ok == false -> Icons.Outlined.Error; else -> Icons.Outlined.HelpOutline },
                null,
                tint = when { ok == true -> Color(0xFF34C759); warn -> Color(0xFFFF9F0A); ok == false -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurfaceVariant }
            )
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail, style = MaterialTheme.typography.bodySmall) }
    )
}
