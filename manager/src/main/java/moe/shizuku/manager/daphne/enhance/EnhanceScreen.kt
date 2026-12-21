package moe.shizuku.manager.daphne.enhance

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbPairingTutorialActivity
import moe.shizuku.manager.daphne.PinyinMatcher
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.starter.StarterActivity
import moe.shizuku.manager.ui.Detail
import moe.shizuku.manager.ui.component.AppIcon
import moe.shizuku.manager.ui.component.SegmentedCard
import moe.shizuku.manager.ui.screen.LabsScreen

/** The 增强 tab: 硬件与体验 (Daphne), 设备管理 (Daphne, device owner) and 工具箱 (Shizuku-Next's Labs, unchanged). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhanceTab(bottomPadding: Dp, onOpenDetail: (Detail) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            val labels = listOf(R.string.daphne_enhance_hw, R.string.daphne_enhance_owner, R.string.daphne_enhance_tools)
            labels.forEachIndexed { i, l ->
                SegmentedButton(
                    selected = page == i,
                    onClick = { page = i },
                    shape = SegmentedButtonDefaults.itemShape(i, labels.size)
                ) { Text(stringResource(l)) }
            }
        }
        AnimatedContent(targetState = page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "enhancePage") { p ->
            when (p) {
                0 -> HardwarePage(bottomPadding)
                1 -> moe.shizuku.manager.daphne.owner.OwnerPage(bottomPadding)
                else -> LabsScreen(bottomPadding = bottomPadding, onOpenDetail = onOpenDetail)
            }
        }
    }
}

private enum class Support { UNKNOWN, YES, NO, LOCKED }

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, summary: String, checked: Boolean, enabled: Boolean, badge: String? = null,
                      onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title); if (badge != null) TagChip(badge)
            }
        },
        supportingContent = { Text(summary, style = MaterialTheme.typography.bodySmall) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HardwarePage(bottomPadding: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Hardware.prefs(context) }
    val up = Priv.available()
    var probe by remember { mutableIntStateOf(0) }

    var bypass by remember { mutableStateOf<Knob?>(null) }
    var bypassSupport by remember { mutableStateOf(Support.UNKNOWN) }
    var limitSysfs by remember { mutableStateOf<String?>(null) }
    var limitSetting by remember { mutableStateOf<Knob?>(null) }
    var fpsSupported by remember { mutableStateOf<Boolean?>(null) }
    var checks by remember { mutableStateOf<List<Check>>(emptyList()) }
    var bridge by remember { mutableStateOf(false) }

    var bypassOn by remember { mutableStateOf(prefs.getBoolean("bypass", false)) }
    var limitOn by remember { mutableStateOf(prefs.getBoolean("limit", false) || prefs.getBoolean("limit_soft", false)) }
    var limitValue by remember { mutableIntStateOf(prefs.getInt("limit_value", 80)) }
    var boostOn by remember { mutableStateOf(prefs.getBoolean("boost", false)) }
    var fpsOn by remember { mutableStateOf(prefs.getBoolean("fps", false)) }
    var outdoorOn by remember { mutableStateOf(prefs.getBoolean("outdoor", false)) }
    var pickGames by remember { mutableStateOf(false) }
    var manualPort by remember { mutableStateOf("") }

    LaunchedEffect(probe, up) {
        withContext(Dispatchers.IO) {
            if (up) {
                bypass = Hardware.findBypass()
                bypassSupport = when {
                    bypass != null -> Support.YES
                    Hardware.bypassPresentButLocked() -> Support.LOCKED
                    else -> Support.NO
                }
                limitSysfs = Hardware.findLimitSysfs()
                limitSetting = Hardware.findLimitSetting()
                fpsSupported = Hardware.frameCount() != null
                bridge = RootBridge.present()
            }
            checks = Doctor.run(context)
        }
    }

    fun toast(ok: Boolean) = Toast.makeText(context,
        if (ok) R.string.daphne_applied else R.string.daphne_not_supported_here, Toast.LENGTH_SHORT).show()

    fun io(block: () -> Boolean) = scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching(block).getOrDefault(false) }
        toast(ok)
        probe++
    }

    val unsupported = stringResource(R.string.daphne_not_supported_here)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SegmentedCard {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Hardware.romName() + " · " + Build.MANUFACTURER + " " + Build.MODEL, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (!up) stringResource(R.string.daphne_service_not_running)
                            else stringResource(R.string.daphne_enhance_running_as, if (Priv.uid() == 0) "root" else "adb shell"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // ---------------------------------------------------------------- 硬件与体验
        item { SectionTitle(stringResource(R.string.daphne_enhance_hw)) }
        item {
            SegmentedCard {
                Column {
                    ToggleRow(Icons.Outlined.BatteryChargingFull, stringResource(R.string.daphne_bypass),
                        when (bypassSupport) {
                            Support.YES -> stringResource(R.string.daphne_bypass_summary) + "\n" + (bypass?.vendor ?: "")
                            Support.LOCKED -> stringResource(R.string.daphne_bypass_locked)
                            Support.NO -> unsupported
                            Support.UNKNOWN -> stringResource(R.string.daphne_bypass_summary)
                        },
                        checked = bypassOn, enabled = up && bypassSupport == Support.YES,
                        badge = if (bypassSupport == Support.NO || bypassSupport == Support.LOCKED) unsupported else null
                    ) { on ->
                        bypassOn = on; prefs.edit().putBoolean("bypass", on).apply()
                        io { bypass?.let { Hardware.write(it, on) } ?: false }
                    }

                    ToggleRow(Icons.Outlined.BatterySaver, stringResource(R.string.daphne_limit),
                        when {
                            limitSysfs != null -> stringResource(R.string.daphne_limit_sysfs, limitValue)
                            limitSetting != null -> stringResource(R.string.daphne_limit_setting, limitSetting!!.vendor)
                            bypass != null -> stringResource(R.string.daphne_limit_soft, limitValue)
                            else -> unsupported
                        },
                        checked = limitOn, enabled = up && (limitSysfs != null || limitSetting != null || bypass != null),
                        badge = if (up && limitSysfs == null && limitSetting == null && bypass == null) unsupported else null
                    ) { on ->
                        limitOn = on
                        when {
                            limitSysfs != null -> {
                                prefs.edit().putBoolean("limit", on).apply()
                                io { Priv.ok("echo ${if (on) limitValue else 100} > ${Priv.q(limitSysfs!!)}") }
                            }
                            limitSetting != null -> {
                                prefs.edit().putBoolean("limit", on).apply()
                                io { Hardware.write(limitSetting!!, on) }
                            }
                            else -> {
                                prefs.edit().putBoolean("limit_soft", on).apply()
                                DaphneBoostService.refresh(context)
                            }
                        }
                    }
                    AnimatedVisibility(limitOn && (limitSysfs != null || (limitSetting == null && bypass != null))) {
                        FlowRow(Modifier.padding(start = 72.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (v in listOf(75, 80, 85, 90)) {
                                FilterChip(selected = limitValue == v, onClick = {
                                    limitValue = v; prefs.edit().putInt("limit_value", v).apply()
                                    if (limitSysfs != null) io { Priv.ok("echo $v > ${Priv.q(limitSysfs!!)}") }
                                }, label = { Text("$v%") })
                            }
                        }
                    }

                    ToggleRow(Icons.Outlined.SportsEsports, stringResource(R.string.daphne_boost),
                        stringResource(R.string.daphne_boost_summary, Hardware.boostApps(context).size),
                        checked = boostOn, enabled = up
                    ) { on ->
                        boostOn = on; prefs.edit().putBoolean("boost", on).apply()
                        if (on) scope.launch(Dispatchers.IO) { Priv.exec("appops set ${context.packageName} GET_USAGE_STATS allow") }
                        DaphneBoostService.refresh(context)
                    }
                    Row(Modifier.padding(start = 72.dp, bottom = 8.dp)) {
                        AssistChip(onClick = { pickGames = true }, label = { Text(stringResource(R.string.daphne_boost_pick)) })
                    }

                    ToggleRow(Icons.Outlined.Speed, stringResource(R.string.daphne_fps),
                        if (fpsSupported == false) stringResource(R.string.daphne_fps_fallback) else stringResource(R.string.daphne_fps_summary),
                        checked = fpsOn, enabled = up
                    ) { on ->
                        fpsOn = on; prefs.edit().putBoolean("fps", on).apply()
                        if (on && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) {
                            scope.launch(Dispatchers.IO) {
                                if (!Priv.ok("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")) {
                                    withContext(Dispatchers.Main) {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                }
                                withContext(Dispatchers.Main) { DaphneBoostService.refresh(context) }
                            }
                        } else DaphneBoostService.refresh(context)
                    }

                    ToggleRow(Icons.Outlined.WbSunny, stringResource(R.string.daphne_outdoor), stringResource(R.string.daphne_outdoor_summary),
                        checked = outdoorOn, enabled = up
                    ) { on ->
                        outdoorOn = on; prefs.edit().putBoolean("outdoor", on).apply()
                        io { Hardware.setOutdoor(context, on) }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- 无线调试
        item { SectionTitle(stringResource(R.string.daphne_wireless)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Wifi, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.daphne_wireless_wizard), style = MaterialTheme.typography.titleMedium)
                    }
                    if (Hardware.isHuaweiOrHonor) {
                        Text(stringResource(R.string.daphne_wireless_huawei), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.daphne_wireless_steps), style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { Wireless.openDeveloperOptions(context) }) {
                            Icon(Icons.Outlined.DeveloperMode, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.daphne_open_devopts))
                        }
                        OutlinedButton(onClick = { io { Wireless.enableWirelessDebugging(context) } }) {
                            Text(stringResource(R.string.daphne_enable_wadb))
                        }
                        OutlinedButton(onClick = {
                            if (Build.VERSION.SDK_INT >= 30) runCatching { context.startActivity(Intent(context, AdbPairingTutorialActivity::class.java)) }
                            else Wireless.openDeveloperOptions(context)
                        }) { Text(stringResource(R.string.daphne_pairing_wizard)) }
                        OutlinedButton(onClick = { Wireless.openAccessibility(context) }) {
                            Text(stringResource(R.string.daphne_auto_pair))
                        }
                    }
                    // Offline start (wess09/shizuku-m): after one activation adb keeps listening on the
                    // fixed TCP port, so Daphne can start itself over 127.0.0.1 without Wi-Fi.
                    val tcpPort = ShizukuSettings.getTcpPort()
                    OutlinedButton(onClick = {
                        scope.launch {
                            val open = withContext(Dispatchers.IO) { Wireless.isLoopbackPortOpen(tcpPort) }
                            if (open) {
                                context.startActivity(Intent(context, StarterActivity::class.java)
                                    .putExtra(StarterActivity.EXTRA_PORT, tcpPort))
                            } else {
                                Toast.makeText(context, context.getString(R.string.daphne_offline_not_ready, tcpPort), Toast.LENGTH_LONG).show()
                            }
                        }
                    }) { Text(stringResource(R.string.daphne_offline_start, tcpPort)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualPort, onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                            label = { Text(stringResource(R.string.daphne_manual_port)) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(enabled = manualPort.toIntOrNull() in 1..65535, onClick = {
                            context.startActivity(Intent(context, StarterActivity::class.java)
                                .putExtra(StarterActivity.EXTRA_PORT, manualPort.toInt()))
                        }) { Text(stringResource(R.string.daphne_start)) }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- 服务医生
        item { SectionTitle(stringResource(R.string.daphne_doctor)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.MedicalServices, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.daphne_doctor_summary), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { probe++ }) { Text(stringResource(R.string.daphne_recheck)) }
                    }
                    for (c in checks) {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    when (c.ok) { true -> Icons.Outlined.CheckCircle; false -> Icons.Outlined.ErrorOutline; null -> Icons.Outlined.Info },
                                    null,
                                    tint = when (c.ok) { true -> Color(0xFF34C759); false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.onSurfaceVariant }
                                )
                            },
                            headlineContent = { Text(stringResource(c.title)) },
                            supportingContent = { Text(c.detail, style = MaterialTheme.typography.bodySmall) },
                            trailingContent = {
                                Row {
                                    if (c.fix != null) TextButton(onClick = { io { c.fix.invoke() } }) { Text(stringResource(R.string.daphne_fix)) }
                                    else if (c.open != null) TextButton(onClick = { runCatching { context.startActivity(c.open) } }) { Text(stringResource(R.string.daphne_open)) }
                                }
                            }
                        )
                    }
                }
            }
        }

        // ---------------------------------------------------------------- Root 兼容桥
        item { SectionTitle(stringResource(R.string.daphne_rootbridge)) }
        item {
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.daphne_rootbridge_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TagChip(stringResource(R.string.daphne_experimental))
                    }
                    Text(stringResource(R.string.daphne_rootbridge_summary, RootBridge.DIR), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = up, onClick = { io { RootBridge.deploy(context) } }) {
                            Text(stringResource(if (bridge) R.string.daphne_redeploy else R.string.daphne_deploy))
                        }
                        if (bridge) OutlinedButton(onClick = { io { RootBridge.remove() } }) { Text(stringResource(R.string.daphne_remove)) }
                    }
                }
            }
        }
    }

    if (pickGames) GamePicker(onDismiss = { pickGames = false })
}

@Composable
private fun GamePicker(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(Hardware.boostApps(context)) }
    var query by remember { mutableStateOf("") }
    val apps = remember {
        val pm = context.packageManager
        pm.getInstalledApplications(0)
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null && it.packageName != context.packageName }
            .map { it.packageName to it.loadLabel(pm).toString() }
            .sortedWith(compareBy({ (it.first !in Hardware.boostApps(context)) }, { it.second.lowercase() }))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.daphne_boost_pick)) },
        text = {
            Column {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.daphne_freeze_search_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(380.dp)) {
                    items(apps.filter { PinyinMatcher.matches(it.second, query, it.first) }, key = { it.first }) { (pkg, label) ->
                        Row(Modifier.fillMaxWidth().clickable {
                            chosen = if (pkg in chosen) chosen - pkg else chosen + pkg
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg)
                            Spacer(Modifier.width(12.dp))
                            Text(label, modifier = Modifier.weight(1f), maxLines = 1)
                            Checkbox(checked = pkg in chosen, onCheckedChange = { c -> chosen = if (c) chosen + pkg else chosen - pkg })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { Hardware.setBoostApps(context, chosen); onDismiss() }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}
