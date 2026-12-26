/*
 * Daphne – 增强 → 设备管理 page (GPL-3.0). See Owner.kt for where the features come from.
 */
package moe.shizuku.manager.daphne.owner

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PhonelinkSetup
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.daphne.PinyinMatcher
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.daphne.dhizuku.DeviceOwner
import moe.shizuku.manager.daphne.fpa.PatchJob
import moe.shizuku.manager.ui.component.AppIcon
import moe.shizuku.manager.ui.component.SegmentedCard

private enum class OwnerRoute { HOME, APPS, BATCH, RESTRICTIONS, SYSTEM, LOCKSCREEN, NETWORK, DEFAULTS, DELEGATION }

/** 增强 → 设备管理. */
@Composable
fun OwnerPage(bottomPadding: Dp) {
    val ctx = LocalContext.current
    val owner = remember { Owner(ctx.applicationContext) }
    var isOwner by remember { mutableStateOf(owner.isOwner) }
    var route by rememberSaveable { mutableStateOf(OwnerRoute.HOME) }
    BackHandler(enabled = route != OwnerRoute.HOME) { route = OwnerRoute.HOME }
    val back = { route = OwnerRoute.HOME }
    if (!isOwner) { NotOwner(bottomPadding) { isOwner = owner.isOwner }; return }
    when (route) {
        OwnerRoute.HOME -> OwnerHome(owner, bottomPadding) { route = it }
        OwnerRoute.APPS -> AppsScreen(owner, bottomPadding, back)
        OwnerRoute.BATCH -> BatchSuspendScreen(owner, bottomPadding, back)
        OwnerRoute.RESTRICTIONS -> RestrictionsScreen(owner, bottomPadding, back)
        OwnerRoute.SYSTEM -> SystemScreen(owner, bottomPadding, back)
        OwnerRoute.LOCKSCREEN -> LockScreen(owner, bottomPadding, back)
        OwnerRoute.NETWORK -> NetworkScreen(owner, bottomPadding, back)
        OwnerRoute.DEFAULTS -> DefaultsScreen(owner, bottomPadding, back)
        OwnerRoute.DELEGATION -> DelegationScreen(owner, bottomPadding, back)
    }
}

private fun toast(ctx: android.content.Context, err: String?, ok: String? = null) {
    val msg = err?.let { ctx.zh("失败：", "Failed: ") + it } ?: ok ?: return
    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}

@Composable
private fun NotOwner(bottomPadding: Dp, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SegmentedCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AdminPanelSettings, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(ctx.zh("设备管理需要设备所有者", "Device management needs device owner"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(ctx.zh(
                    "这些功能直接使用 Daphne 自己的设备所有者权限（也就是它分享给 Dhizuku 应用的那份权限）。激活需要设备上没有登录任何账户；Daphne 服务运行时可一键执行 dpm set-device-owner。",
                    "These tools use Daphne's own device-owner privilege (the one it shares with Dhizuku apps). Activation needs a device without accounts; with Daphne's service running it is one tap (dpm set-device-owner)."),
                    style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val (ok, out) = withContext(Dispatchers.IO) { DeviceOwner.activate(ctx) }
                        busy = false
                        toast(ctx, if (ok) null else out.take(300), ctx.zh("已激活", "Activated"))
                        onChanged()
                    }
                }) { Text(ctx.zh("激活设备所有者", "Activate device owner")) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(title: String, onBack: () -> Unit) {
    TopAppBar(title = { Text(title, maxLines = 1) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } })
}

@Composable
private fun Entry(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    SegmentedCard {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(onClick = onClick),
            leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
            supportingContent = { Text(summary, style = MaterialTheme.typography.bodySmall) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) }
        )
    }
}

@Composable
private fun Toggle(title: String, summary: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        trailingContent = { Switch(checked = checked, enabled = enabled, onCheckedChange = onChange) }
    )
}

@Composable
private fun OwnerHome(owner: Owner, bottomPadding: Dp, open: (OwnerRoute) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var installing by remember { mutableStateOf(false) }
    val pickApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        installing = true
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    val src = PatchJob.fromUri(ctx, uri) // .apk / .apks / .xapk → base + splits
                    owner.install(listOf(src.base) + src.splits)
                }.getOrElse { it.message ?: it.toString() }
            }
            installing = false
            toast(ctx, err, ctx.zh("已提交安装（设备所有者静默安装）", "Install committed (silent, as device owner)"))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(ctx.zh(
                if (owner.isDeviceOwner) "Daphne 是设备所有者 · 功能移植自 OwnDroid / InstallerX Revived / Dhizuku（GPL-3.0）"
                else "Daphne 是资料所有者（部分功能仅设备所有者可用）",
                if (owner.isDeviceOwner) "Daphne is device owner · features ported from OwnDroid / InstallerX Revived / Dhizuku (GPL-3.0)"
                else "Daphne is profile owner (some tools need device owner)"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Entry(Icons.Outlined.Apps, ctx.zh("应用管理", "Apps"), ctx.zh("隐藏、挂起、禁止卸载、禁止强停、权限、清除数据、静默卸载", "Hide, suspend, block uninstall, user control, permissions, clear data, uninstall")) { open(OwnerRoute.APPS) } }
        item {
            SegmentedCard {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(enabled = !installing) { pickApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/zip", "*/*")) },
                    leadingContent = { Icon(Icons.Outlined.InstallMobile, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(ctx.zh("静默安装 APK", "Silent APK install"), fontWeight = FontWeight.Medium) },
                    supportingContent = { Text(ctx.zh("APK / APKS / XAPK，无需确认（InstallerX 式设备所有者安装）", "APK / APKS / XAPK without confirmation (InstallerX-style owner install)"), style = MaterialTheme.typography.bodySmall) },
                    trailingContent = { if (installing) CircularProgressIndicator(Modifier.width(24.dp)) }
                )
            }
        }
        item { Entry(Icons.Outlined.PauseCircle, ctx.zh("批量挂起应用", "Batch suspend apps"), ctx.zh("多选后一次挂起 / 取消挂起；系统界面、设置等关键应用自动排除（Shizuku-Next Dhizuku Labs）", "Suspend or unsuspend many apps at once; boot-critical apps are excluded (Shizuku-Next Dhizuku Labs)")) { open(OwnerRoute.BATCH) } }
        item { QuickPolicies(owner) }
        item { Entry(Icons.Outlined.Block, ctx.zh("用户限制", "User restrictions"), ctx.zh("禁止安装/卸载、WLAN、蓝牙、USB、恢复出厂等", "Install/uninstall, Wi-Fi, Bluetooth, USB, factory reset…")) { open(OwnerRoute.RESTRICTIONS) } }
        item { Entry(Icons.Outlined.Settings, ctx.zh("系统选项", "System options"), ctx.zh("相机、截屏、状态栏、自动时间、USB 数据、常亮、锁屏、重启", "Camera, screenshots, status bar, auto time, USB data, stay awake, lock, reboot")) { open(OwnerRoute.SYSTEM) } }
        item { Entry(Icons.Outlined.Lock, ctx.zh("锁屏与密码策略", "Lock screen & password"), ctx.zh("锁屏功能禁用、自动锁定时间、锁屏信息、支持消息", "Keyguard features, max time to lock, lock-screen info, support message")) { open(OwnerRoute.LOCKSCREEN) } }
        item { Entry(Icons.Outlined.Wifi, ctx.zh("网络", "Network"), ctx.zh("始终开启的 VPN（可锁定）、全局私人 DNS", "Always-on VPN (lockdown), global private DNS")) { open(OwnerRoute.NETWORK) } }
        item { Entry(Icons.Outlined.PushPin, ctx.zh("锁定默认应用", "Lock default apps"), ctx.zh("固定默认安装器 / 桌面，系统与其他应用无法更改", "Pin the default installer / launcher")) { open(OwnerRoute.DEFAULTS) } }
        item { Entry(Icons.Outlined.Group, ctx.zh("权限委派", "Delegated scopes"), ctx.zh("把部分设备所有者能力交给其他应用（隐藏应用、授予权限、证书…）", "Hand single owner powers to other apps")) { open(OwnerRoute.DELEGATION) } }
    }
}

// ------------------------------------------------------------------------------------ apps

@Composable
private fun AppsScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var system by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppState>?>(null) }
    var selected by remember { mutableStateOf<AppState?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(system, reload) { apps = withContext(Dispatchers.IO) { owner.apps(system) } }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("应用管理", "Apps"), onBack)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text(ctx.zh("搜索（支持拼音 / 首字母）", "Search")) })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            FilterChip(selected = system, onClick = { system = !system }, label = { Text(ctx.zh("显示系统应用", "Show system apps")) })
        }
        val list = apps?.filter { query.isBlank() || PinyinMatcher.matches(it.label, query, it.pkg) }
        if (list == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.pkg }) { a ->
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { selected = a },
                        leadingContent = { AppIcon(a.pkg) },
                        headlineContent = { Text(a.label, maxLines = 1) },
                        supportingContent = {
                            Column {
                                Text(a.pkg, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                val tags = listOfNotNull(
                                    ctx.zh("已隐藏", "Hidden").takeIf { a.hidden }, ctx.zh("已挂起", "Suspended").takeIf { a.suspended },
                                    ctx.zh("禁止卸载", "No uninstall").takeIf { a.uninstallBlocked }, ctx.zh("禁止强停", "No force stop").takeIf { a.userControlDisabled },
                                    ctx.zh("禁计量网络", "No metered").takeIf { a.meteredDisabled }, ctx.zh("已停用", "Disabled").takeIf { !a.enabled })
                                if (tags.isNotEmpty()) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { tags.forEach { TagChip(it) } }
                            }
                        }
                    )
                }
            }
        }
    }
    selected?.let { a -> AppDialog(owner, a, onDismiss = { selected = null; reload++ }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppDialog(owner: Owner, app: AppState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf(app) }
    var perms by remember { mutableStateOf<List<Owner.Perm>?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun apply(block: () -> String?, update: (AppState) -> AppState) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { block() }
            toast(ctx, err)
            if (err == null) st = update(st)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppIcon(app.pkg) },
        title = { Text(app.label, maxLines = 1) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(app.pkg, style = MaterialTheme.typography.bodySmall)
                Toggle(ctx.zh("隐藏", "Hide"), ctx.zh("从桌面与应用列表消失，数据保留", "Gone from launcher and app list, data kept"), st.hidden) { v -> apply({ owner.setHidden(app.pkg, v) }) { it.copy(hidden = v) } }
                Toggle(ctx.zh("挂起", "Suspend"), ctx.zh("图标变灰，无法打开", "Greyed out, cannot be opened"), st.suspended) { v -> apply({ owner.setSuspended(app.pkg, v) }) { it.copy(suspended = v) } }
                Toggle(ctx.zh("禁止卸载", "Block uninstall"), null, st.uninstallBlocked) { v -> apply({ owner.setUninstallBlocked(app.pkg, v) }) { it.copy(uninstallBlocked = v) } }
                if (Build.VERSION.SDK_INT >= 30) Toggle(ctx.zh("禁止用户强停/清除数据", "Disallow force stop / clear data"), ctx.zh("同时免受待机限制，适合保活", "Also exempt from standby limits (keep-alive)"), st.userControlDisabled) { v ->
                    apply({ owner.setUserControlDisabled(app.pkg, v) }) { it.copy(userControlDisabled = v) } }
                if (Build.VERSION.SDK_INT >= 28) Toggle(ctx.zh("禁止使用计量网络", "Block metered data"), null, st.meteredDisabled) { v -> apply({ owner.setMeteredDisabled(app.pkg, v) }) { it.copy(meteredDisabled = v) } }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { scope.launch { perms = withContext(Dispatchers.IO) { owner.permissions(app.pkg) } } }) { Text(ctx.zh("运行时权限", "Permissions")) }
                    if (app.system) OutlinedButton(onClick = { apply({ owner.enableSystemApp(app.pkg) }) { it } }) { Text(ctx.zh("启用系统应用", "Enable system app")) }
                    if (Build.VERSION.SDK_INT >= 28) OutlinedButton(onClick = {
                        confirm = ctx.zh("清除 ${app.label} 的全部数据？", "Clear all data of ${app.label}?") to {
                            owner.clearData(app.pkg) { ok -> scope.launch { toast(ctx, if (ok) null else "clear failed", ctx.zh("已清除", "Cleared")) } }?.let { toast(ctx, it) }
                            Unit
                        }
                    }) { Text(ctx.zh("清除数据", "Clear data")) }
                    OutlinedButton(onClick = {
                        confirm = ctx.zh("静默卸载 ${app.label}？", "Uninstall ${app.label} silently?") to { toast(ctx, owner.uninstall(app.pkg)) }
                    }) { Text(ctx.zh("卸载", "Uninstall")) }
                }
                perms?.let { list ->
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    if (list.isEmpty()) Text(ctx.zh("没有运行时权限", "No runtime permissions"), style = MaterialTheme.typography.bodySmall)
                    list.forEach { p ->
                        var state by remember(p.name) { mutableIntStateOf(p.state) }
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(p.label, style = MaterialTheme.typography.bodyMedium)
                            Text(p.name.substringAfterLast('.'), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT to ctx.zh("默认", "Default"),
                                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED to ctx.zh("允许", "Grant"),
                                    DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED to ctx.zh("拒绝", "Deny"),
                                ).forEach { (v, l) ->
                                    FilterChip(selected = state == v, onClick = {
                                        scope.launch {
                                            val err = withContext(Dispatchers.IO) { owner.setPermission(app.pkg, p.name, v) }
                                            toast(ctx, err); if (err == null) state = v
                                        }
                                    }, label = { Text(l) })
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(ctx.zh("完成", "Done")) } }
    )
    confirm?.let { (msg, action) ->
        AlertDialog(onDismissRequest = { confirm = null }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text(ctx.zh("确定", "OK")) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(ctx.zh("取消", "Cancel")) } })
    }
}

// ------------------------------------------------------------------------------------ restrictions

@Composable
private fun RestrictionsScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf(owner.restrictions()) }
    var warn by remember { mutableStateOf<Restriction?>(null) }
    fun set(r: Restriction, on: Boolean) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { owner.setRestriction(r.key, on) }
            toast(ctx, err); active = owner.restrictions()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("用户限制", "User restrictions"), onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp)) {
            item {
                Text(ctx.zh("开启即禁止该项。由 Daphne 设置的限制，在取消设备所有者后会一并解除。", "On = disallowed. Restrictions set by Daphne are lifted when it stops being owner."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            }
            items(RESTRICTIONS.filter { Build.VERSION.SDK_INT >= it.minApi }, key = { it.key }) { r ->
                Toggle(ctx.zh(r.zh, r.en), r.key, r.key in active) { on -> if (on && r.warn) warn = r else set(r, on) }
            }
        }
    }
    warn?.let { r ->
        AlertDialog(onDismissRequest = { warn = null }, title = { Text(ctx.zh(r.zh, r.en)) },
            text = { Text(ctx.zh("这会关闭 USB/无线调试：通过 ADB 启动的 Daphne 服务会立即停止，直到你在这里关掉该限制。", "This turns off USB/wireless debugging: an ADB-started Daphne service stops until you lift it here.")) },
            confirmButton = { TextButton(onClick = { warn = null; set(r, true) }) { Text(ctx.zh("仍然开启", "Turn on anyway")) } },
            dismissButton = { TextButton(onClick = { warn = null }) { Text(ctx.zh("取消", "Cancel")) } })
    }
}

// ------------------------------------------------------------------------------------ system

@Composable
private fun SystemScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(owner.system()) }
    var confirmReboot by remember { mutableStateOf(false) }
    fun run(block: () -> String?) { scope.launch { toast(ctx, withContext(Dispatchers.IO) { block() }); s = owner.system() } }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("系统选项", "System options"), onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp)) {
            item { Toggle(ctx.zh("禁用相机", "Disable camera"), null, s.camera) { v -> run { owner.setCamera(v) } } }
            item { Toggle(ctx.zh("禁止截屏/录屏", "Disable screen capture"), null, s.screenCapture) { v -> run { owner.setScreenCapture(v) } } }
            item { Toggle(ctx.zh("禁用状态栏下拉", "Disable status bar"), null, s.statusBar ?: false, enabled = owner.isDeviceOwner) { v -> run { owner.setStatusBar(v) } } }
            if (s.autoTime != null) item { Toggle(ctx.zh("自动时间", "Automatic time"), null, s.autoTime!!) { v -> run { owner.setAutoTime(v) } } }
            if (s.autoTimeZone != null) item { Toggle(ctx.zh("自动时区", "Automatic time zone"), null, s.autoTimeZone!!) { v -> run { owner.setAutoTimeZone(v) } } }
            item { Toggle(ctx.zh("全局静音", "Mute master volume"), null, s.muted) { v -> run { owner.setMuted(v) } } }
            if (s.usbData != null) item { Toggle(ctx.zh("USB 数据信号", "USB data signalling"), ctx.zh("关闭后仅能充电", "Off = charge only"), s.usbData!!) { v -> run { owner.setUsbData(v) } } }
            item { Toggle(ctx.zh("充电时保持亮屏", "Stay awake while charging"), null, s.stayOn) { v -> run { owner.setStayOn(v) } } }
            item { Toggle(ctx.zh("USB 调试（adb_enabled）", "USB debugging (adb_enabled)"), ctx.zh("关闭会停止 ADB 启动的服务", "Off stops ADB-started services"), s.adb) { v -> run { owner.setAdb(v) } } }
            if (s.location != null && Build.VERSION.SDK_INT >= 30) item { Toggle(ctx.zh("位置信息", "Location"), null, s.location!!) { v -> run { owner.setLocation(v) } } }
            item {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { run { owner.lockNow() } }) { Text(ctx.zh("立即锁屏", "Lock now")) }
                    OutlinedButton(enabled = owner.isDeviceOwner, onClick = { confirmReboot = true }) { Text(ctx.zh("重启设备", "Reboot")) }
                }
            }
        }
    }
    if (confirmReboot) AlertDialog(onDismissRequest = { confirmReboot = false }, text = { Text(ctx.zh("立即重启设备？", "Reboot now?")) },
        confirmButton = { TextButton(onClick = { confirmReboot = false; run { owner.reboot() } }) { Text(ctx.zh("重启", "Reboot")) } },
        dismissButton = { TextButton(onClick = { confirmReboot = false }) { Text(ctx.zh("取消", "Cancel")) } })
}

// ------------------------------------------------------------------------------------ lock screen

@Composable
private fun LockScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var flags by remember { mutableIntStateOf(owner.keyguardDisabled()) }
    var info by remember { mutableStateOf(owner.lockScreenInfo()) }
    var support by remember { mutableStateOf(owner.supportMessage()) }
    var minutes by remember { mutableStateOf((owner.maxTimeToLock() / 60000).takeIf { it > 0 }?.toString().orEmpty()) }
    fun run(block: () -> String?, ok: String? = null) { scope.launch { toast(ctx, withContext(Dispatchers.IO) { block() }, ok); flags = owner.keyguardDisabled() } }
    val saved = ctx.zh("已保存", "Saved")
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("锁屏与密码策略", "Lock screen & password"), onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Text(ctx.zh("锁屏时禁用", "Disable on the lock screen"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            items(owner.keyguardFeatures) { (flag, names) ->
                Toggle(ctx.zh(names.first, names.second), null, flags and flag != 0) { v -> run({ owner.setKeyguardFeature(flag, v) }) }
            }
            if (owner.isDeviceOwner) item { Toggle(ctx.zh("取消锁屏（无安全锁时）", "Disable keyguard (no secure lock)"), null, false) { v -> run({ owner.setKeyguardDisabled(v) }) } }
            item {
                OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit) }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text(ctx.zh("最长自动锁定时间（分钟，空 = 不限制）", "Max time to lock (minutes, empty = none)")) })
                TextButton(onClick = { run({ owner.setMaxTimeToLock((minutes.toLongOrNull() ?: 0L) * 60000) }, saved) }) { Text(ctx.zh("应用", "Apply")) }
            }
            if (owner.isDeviceOwner) item {
                OutlinedTextField(info, { info = it }, Modifier.fillMaxWidth(), label = { Text(ctx.zh("锁屏信息（如：拾到请联系…）", "Lock-screen info")) })
                TextButton(onClick = { run({ owner.setLockScreenInfo(info) }, saved) }) { Text(ctx.zh("应用", "Apply")) }
            }
            item {
                OutlinedTextField(support, { support = it }, Modifier.fillMaxWidth(), label = { Text(ctx.zh("被策略禁止时显示的提示", "Short support message")) })
                TextButton(onClick = { run({ owner.setSupportMessage(support) }, saved) }) { Text(ctx.zh("应用", "Apply")) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ network

@Composable
private fun NetworkScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var vpn by remember { mutableStateOf(owner.alwaysOnVpn()) }
    var lockdown by remember { mutableStateOf(owner.alwaysOnLockdown()) }
    val vpnApps = remember { owner.vpnApps() }
    var dns by remember { mutableStateOf(owner.privateDns().second.orEmpty()) }
    fun setVpn(p: String?, l: Boolean) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { owner.setAlwaysOnVpn(p, l) }
            toast(ctx, err); vpn = owner.alwaysOnVpn(); lockdown = owner.alwaysOnLockdown()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("网络", "Network"), onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp)) {
            item { Text(ctx.zh("始终开启的 VPN", "Always-on VPN"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            item {
                Row(Modifier.fillMaxWidth().clickable { setVpn(null, false) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = vpn == null, onClick = null); Spacer(Modifier.width(8.dp)); Text(ctx.zh("不使用", "None"))
                }
            }
            items(vpnApps) { (pkg, label) ->
                Row(Modifier.fillMaxWidth().clickable { setVpn(pkg, lockdown) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = vpn == pkg, onClick = null); Spacer(Modifier.width(8.dp)); AppIcon(pkg); Spacer(Modifier.width(8.dp)); Text(label)
                }
            }
            if (vpn != null) item { Toggle(ctx.zh("锁定模式（VPN 断开时禁止联网）", "Lockdown (block traffic without VPN)"), null, lockdown) { v -> setVpn(vpn, v) } }
            if (Build.VERSION.SDK_INT >= 29 && owner.isDeviceOwner) item {
                Text(ctx.zh("全局私人 DNS", "Global private DNS"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
                OutlinedTextField(dns, { dns = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(ctx.zh("主机名，如 dns.alidns.com（空 = 自动）", "Hostname, e.g. dns.google (empty = automatic)")) })
                TextButton(onClick = { scope.launch { toast(ctx, withContext(Dispatchers.IO) { owner.setPrivateDns(dns) }, ctx.zh("已应用", "Applied")) } }) { Text(ctx.zh("应用", "Apply")) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ default apps

@Composable
private fun DefaultsScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var installer by remember { mutableStateOf(owner.lockedDefault(false)) }
    var home by remember { mutableStateOf(owner.lockedDefault(true)) }
    val installers = remember { owner.candidates(false) }
    val homes = remember { owner.candidates(true) }
    fun lock(isHome: Boolean, c: ComponentName?) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { owner.lockDefault(isHome, c) }
            toast(ctx, err, ctx.zh("已更新", "Updated"))
            installer = owner.lockedDefault(false); home = owner.lockedDefault(true)
        }
    }
    @Composable
    fun group(title: String, isHome: Boolean, list: List<Pair<ComponentName, String>>, current: String?) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.fillMaxWidth().clickable { lock(isHome, null) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = current == null, onClick = null); Spacer(Modifier.width(8.dp)); Text(ctx.zh("不锁定（系统默认）", "Not locked"))
        }
        list.forEach { (c, label) ->
            Row(Modifier.fillMaxWidth().clickable { lock(isHome, c) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = current == c.flattenToString(), onClick = null); Spacer(Modifier.width(8.dp)); AppIcon(c.packageName); Spacer(Modifier.width(8.dp))
                Column { Text(label); Text(c.packageName, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("锁定默认应用", "Lock default apps"), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp)) {
            Text(ctx.zh("设备所有者设置的首选应用优先于用户设置，适合把 InstallerX 等固定为安装器（移植自 InstallerX Revived）。",
                "Owner-set preferred activities win over the user's choice – e.g. pin InstallerX as the installer (from InstallerX Revived)."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            group(ctx.zh("默认安装器", "Default installer"), false, installers, installer)
            group(ctx.zh("默认桌面", "Default launcher"), true, homes, home)
        }
    }
}

// ------------------------------------------------------------------------------------ delegation

@Composable
private fun DelegationScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var delegates by remember { mutableStateOf(owner.delegates()) }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var apps by remember { mutableStateOf<List<AppState>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("权限委派", "Delegated scopes"), onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Text(ctx.zh("被委派的应用可以直接调用对应的 DevicePolicyManager 接口（例如 Hail 用“隐藏/挂起应用”冻结），不需要 Dhizuku。",
                    "A delegate calls those DevicePolicyManager APIs itself (e.g. a freezer with “hide / suspend apps”), no Dhizuku needed."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(modifier = Modifier.padding(top = 6.dp), onClick = {
                    picking = true
                    scope.launch { apps = withContext(Dispatchers.IO) { owner.apps(false) } }
                }) { Text(ctx.zh("添加应用", "Add app")) }
            }
            items(delegates.keys.toList(), key = { it }) { pkg ->
                SegmentedCard {
                    ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { editing = pkg },
                        leadingContent = { AppIcon(pkg) },
                        headlineContent = { Text(pkg, maxLines = 1) },
                        supportingContent = { Text(delegates[pkg].orEmpty().joinToString { k -> DELEGATIONS.firstOrNull { it.key == k }?.let { ctx.zh(it.zh, it.en) } ?: k },
                            style = MaterialTheme.typography.bodySmall) })
                }
            }
        }
    }
    if (picking) AlertDialog(onDismissRequest = { picking = false }, title = { Text(ctx.zh("选择应用", "Pick an app")) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true)
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(apps.filter { query.isBlank() || PinyinMatcher.matches(it.label, query, it.pkg) }, key = { it.pkg }) { a ->
                        Row(Modifier.fillMaxWidth().clickable { picking = false; editing = a.pkg }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(a.pkg); Spacer(Modifier.width(8.dp)); Text(a.label, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { picking = false }) { Text(ctx.zh("取消", "Cancel")) } })
    editing?.let { pkg ->
        var chosen by remember(pkg) { mutableStateOf(owner.delegatedScopes(pkg)) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(pkg, maxLines = 1) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DELEGATIONS.filter { Build.VERSION.SDK_INT >= it.minApi }.forEach { d ->
                        Row(Modifier.fillMaxWidth().clickable { chosen = if (d.key in chosen) chosen - d.key else chosen + d.key }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = d.key in chosen, onCheckedChange = null); Spacer(Modifier.width(8.dp)); Text(ctx.zh(d.zh, d.en))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = pkg; editing = null
                    scope.launch {
                        toast(ctx, withContext(Dispatchers.IO) { owner.setDelegatedScopes(target, chosen) }, ctx.zh("已更新", "Updated"))
                        delegates = owner.delegates()
                    }
                }) { Text(ctx.zh("保存", "Save")) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(ctx.zh("取消", "Cancel")) } })
    }
}

@Suppress("unused")
private val unusedIcon = Icons.Outlined.PhonelinkSetup


// ------------------------------------------------------------------- Daphne 1.0.4: Dhizuku Labs items

/** Screen capture and USB file transfer at a glance (Shizuku-Next DhizukuAdminControls). */
@Composable
private fun QuickPolicies(owner: Owner) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var capture by remember { mutableStateOf(runCatching { owner.dpm.getScreenCaptureDisabled(owner.admin) }.getOrDefault(false)) }
    var usb by remember { mutableStateOf("no_usb_file_transfer" in owner.restrictions()) }
    SegmentedCard {
        Column {
            Toggle(ctx.zh("禁止截屏 / 录屏", "Block screen capture"), ctx.zh("所有应用都无法截屏（需设备所有者）", "No app can take screenshots (device owner)"), capture, enabled = owner.isDeviceOwner) { on ->
                scope.launch {
                    val err = withContext(Dispatchers.IO) { owner.setScreenCapture(on) }
                    toast(ctx, err); if (err == null) capture = on
                }
            }
            Toggle(ctx.zh("禁止 USB 文件传输", "Block USB file transfer"), ctx.zh("连接电脑时不能用 MTP 传文件", "MTP file transfer is refused over USB"), usb, enabled = owner.isDeviceOwner) { on ->
                scope.launch {
                    val err = withContext(Dispatchers.IO) { owner.setRestriction("no_usb_file_transfer", on) }
                    toast(ctx, err); if (err == null) usb = on
                }
            }
        }
    }
}

@Composable
private fun BatchSuspendScreen(owner: Owner, bottomPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var system by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppState>?>(null) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val pm = ctx.packageManager
    LaunchedEffect(system, reload) {
        apps = withContext(Dispatchers.IO) {
            owner.apps(system).filterNot { a ->
                moe.shizuku.manager.manage.BootCriticalPackages.isBootCritical(a.pkg, runCatching { pm.getApplicationInfo(a.pkg, 0) }.getOrNull())
            }
        }
    }
    fun run(suspend: Boolean) {
        busy = true
        scope.launch {
            val (failed, err) = withContext(Dispatchers.IO) { owner.setSuspendedBatch(picked, suspend) }
            busy = false
            toast(ctx, err ?: failed.takeIf { it.isNotEmpty() }?.let { ctx.zh("以下应用未能处理：", "Refused: ") + it.joinToString() },
                ctx.zh("已处理 ${picked.size} 个应用", "Done: ${picked.size} apps"))
            picked = emptySet(); reload++
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(ctx.zh("批量挂起应用", "Batch suspend apps"), onBack)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text(ctx.zh("搜索（支持拼音 / 首字母）", "Search")) })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = system, onClick = { system = !system }, label = { Text(ctx.zh("显示系统应用", "Show system apps")) })
            Spacer(Modifier.weight(1f))
            FilledTonalButton(enabled = !busy && picked.isNotEmpty(), onClick = { run(true) }) { Text(ctx.zh("挂起", "Suspend")) }
            OutlinedButton(enabled = !busy && picked.isNotEmpty(), onClick = { run(false) }) { Text(ctx.zh("取消挂起", "Unsuspend")) }
        }
        Text(ctx.zh("已选 ${picked.size} 个 · 系统界面、设置、电话、权限控制器等关键应用不会出现在列表里", "${picked.size} selected · boot-critical apps are not listed"),
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = apps?.filter { query.isBlank() || PinyinMatcher.matches(it.label, query, it.pkg) }
        if (list == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPadding + 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.pkg }) { a ->
                val on = a.pkg in picked
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { picked = if (on) picked - a.pkg else picked + a.pkg },
                        leadingContent = { AppIcon(a.pkg) },
                        headlineContent = { Text(a.label, maxLines = 1) },
                        supportingContent = {
                            Column {
                                Text(a.pkg, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                if (a.suspended) Row(Modifier.padding(top = 4.dp)) { TagChip(ctx.zh("已挂起", "Suspended")) }
                            }
                        },
                        trailingContent = { Checkbox(checked = on, onCheckedChange = null) }
                    )
                }
            }
        }
    }
}
