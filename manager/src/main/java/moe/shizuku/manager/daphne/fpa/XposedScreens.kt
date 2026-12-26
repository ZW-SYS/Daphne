package moe.shizuku.manager.daphne.fpa

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.PinyinMatcher
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.ui.component.AppIcon
import moe.shizuku.manager.ui.component.SegmentedCard
import java.io.File

private sealed interface Route {
    data object Home : Route
    data object PickApp : Route
    data object Keys : Route
    data class Config(val source: PatchSource) : Route
    data object Progress : Route
    data class Scope(val app: PatchedApp) : Route
    data object Export : Route
}

/** 模块 → Xposed: FPA's flow in Daphne's look. */
@Composable
fun XposedHome(bottomPadding: Dp, active: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        Fpa.init(context)
        // Modules' own settings pages need the framework's binder; push it whenever 模块 opens.
        withContext(Dispatchers.IO) { runCatching { XposedServicePush.pushAll(context) } }
    }
    var route by remember { mutableStateOf<Route>(Route.Home) }
    // Leaving a finished patch: its APK is in Download/FPA already, so drop the cache copies.
    fun leaveProgress() {
        val job = PatchJob.current
        if (job != null && job.finished.value) {
            PatchJob.current = null
            Thread({ runCatching { moe.shizuku.manager.daphne.CacheJanitor.clean(context.applicationContext) } }, "DaphneCache").start()
        }
        route = Route.Home
    }
    BackHandler(enabled = route != Route.Home && !(route == Route.Progress && PatchJob.current?.finished?.value == false)) {
        if (route == Route.Progress) leaveProgress() else route = Route.Home
    }
    when (val r = route) {
        Route.Home -> PatchedList(bottomPadding, active, onPick = { route = it })
        Route.PickApp -> AppPicker(bottomPadding, onBack = { route = Route.Home }, onSource = { route = Route.Config(it) })
        Route.Keys -> KeysScreen(bottomPadding, onBack = { route = Route.Home })
        is Route.Config -> ConfigScreen(r.source, bottomPadding, onBack = { route = Route.Home }, onStarted = { route = Route.Progress })
        Route.Progress -> ProgressScreen(bottomPadding, onBack = { leaveProgress() })
        is Route.Scope -> ScopeScreen(r.app, bottomPadding, onBack = { route = Route.Home }, onRepatch = { route = Route.Config(it) })
        Route.Export -> ExportScreen(bottomPadding, onBack = { route = Route.Home })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(title: String, onBack: (() -> Unit)?) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }
    )
}

@Composable
private fun PatchedList(bottomPadding: Dp, active: Boolean, onPick: (Route) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<PatchedApp>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var loadingApk by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (active) apps = withContext(Dispatchers.IO) { Fpa.patchedApps(context) } }
    val pickApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            loadingApk = true
            scope.launch {
                val src = withContext(Dispatchers.IO) { runCatching { PatchJob.fromUri(context, uri) } }
                loadingApk = false
                src.onSuccess { onPick(Route.Config(it)) }
                    .onFailure { Toast.makeText(context, it.message ?: it.toString(), Toast.LENGTH_LONG).show() }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottomPadding + 160.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(stringResource(R.string.daphne_fpa_credit), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
            val list = apps
            if (list == null || loadingApk) item { Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            else if (list.isEmpty()) item {
                SegmentedCard { Text(stringResource(R.string.daphne_fpa_empty), Modifier.padding(20.dp)) }
            }
            else items(list, key = { it.packageName }) { app ->
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onPick(Route.Scope(app)) },
                        leadingContent = { AppIcon(app.packageName) },
                        headlineContent = { Text("${app.label}(${app.coreName},${app.coreVer})", maxLines = 1, fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Column {
                                Text(app.versionName, style = MaterialTheme.typography.bodySmall)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    )
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomPadding + 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SmallFloatingActionButton(onClick = { onPick(Route.Keys) }) { Icon(Icons.Filled.Key, stringResource(R.string.daphne_fpa_sign_manager)) }
            SmallFloatingActionButton(onClick = { onPick(Route.Export) }) { Icon(Icons.Filled.Download, stringResource(R.string.daphne_fpa_export)) }
            Box {
                FloatingActionButton(onClick = { menu = true }) { Icon(Icons.Filled.Add, stringResource(R.string.daphne_fpa_add)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.daphne_fpa_pick_installed)) },
                        leadingIcon = { Icon(Icons.Filled.Apps, null) },
                        onClick = { menu = false; onPick(Route.PickApp) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.daphne_fpa_pick_apk)) },
                        leadingIcon = { Icon(Icons.Filled.FileOpen, null) },
                        onClick = { menu = false; pickApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/zip", "*/*")) })
                }
            }
        }
    }
}

private data class AppRow(val pkg: String, val label: String, val system: Boolean)

@Composable
private fun AppPicker(bottomPadding: Dp, onBack: () -> Unit, onSource: (PatchSource) -> Unit, title: Int = R.string.daphne_fpa_pick_installed, onlyPatched: Boolean = false, onApp: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<AppRow>?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        rows = withContext(Dispatchers.IO) {
            if (onlyPatched) Fpa.patchedApps(context).map { AppRow(it.packageName, it.label, false) }
            else {
                val pm = context.packageManager
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0).filter { it.packageName != context.packageName }
                    .map { AppRow(it.packageName, Fpa.appLabel(context, it), (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) }
                    .sortedWith(compareBy({ it.system }, { it.label.lowercase() }))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(title), onBack)
        // Plain text keyboard: letters, pinyin and Chinese all work (FPA's own search did too).
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text(stringResource(R.string.daphne_fpa_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, null) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
            shape = MaterialTheme.shapes.extraLarge
        )
        val list = rows
        if (list == null || busy) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(list.filter { PinyinMatcher.matches(it.label, query, it.pkg) }, key = { it.pkg }) { row ->
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            if (onApp != null) { onApp(row.pkg); return@clickable }
                            busy = true
                            scope.launch {
                                val src = withContext(Dispatchers.IO) { runCatching { PatchJob.fromInstalled(context, row.pkg) } }
                                busy = false
                                src.onSuccess(onSource).onFailure { Toast.makeText(context, it.message ?: it.toString(), Toast.LENGTH_LONG).show() }
                            }
                        },
                        leadingContent = { AppIcon(row.pkg) },
                        headlineContent = { Text(row.label, maxLines = 1) },
                        supportingContent = { Text(row.pkg, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ConfigScreen(source: PatchSource, bottomPadding: Dp, onBack: () -> Unit, onStarted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prev = source.previous
    var bypass by remember { mutableIntStateOf(prev?.optInt("bypass_sign_type", Fpa.BYPASS_SECCOMP) ?: Fpa.BYPASS_SECCOMP) }
    var core by remember { mutableIntStateOf(prev?.optInt("hook_core", 0) ?: 0) }
    var dynamic by remember { mutableStateOf(prev?.optBoolean("dynamic_mode") ?: false) }
    val keys = remember { Fpa.signingKeys(context) }
    var keyId by remember { mutableStateOf(Fpa.defaultKeyId(context).takeIf { id -> keys.any { it.id == id } } ?: "fpa") }
    var keyMenu by remember { mutableStateOf(false) }
    var official by remember { mutableStateOf<File?>(null) }
    val pickOfficial = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { PatchJob.officialFromUri(context, uri) } }
                .onSuccess { official = it }
                .onFailure { Toast.makeText(context, it.message ?: it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.daphne_fpa_patch_config), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SegmentedCard {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { AppIcon(source.packageName) },
                    headlineContent = { Text(source.label, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("${source.versionName}\n${source.packageName}" + if (source.splits.isNotEmpty()) "\n+${source.splits.size} split" else "") }
                )
            }
            if (prev != null || Fpa.isPatchedApk(source.base.absolutePath)) {
                Text(stringResource(R.string.daphne_fpa_repatch_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.daphne_fpa_bypass))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Fpa.BYPASS_NONE to R.string.daphne_fpa_bypass_none,
                            Fpa.BYPASS_SECCOMP to R.string.daphne_fpa_bypass_seccomp,
                            Fpa.BYPASS_HOOK to R.string.daphne_fpa_bypass_hook,
                            Fpa.BYPASS_MIX to R.string.daphne_fpa_bypass_mix
                        ).forEach { (v, l) -> FilterChip(selected = bypass == v, onClick = { bypass = v }, label = { Text(stringResource(l)) }) }
                    }
                    SectionTitle(stringResource(R.string.daphne_fpa_core))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = core == 0, onClick = { core = 0 }, label = { Text("LSPlant") })
                        FilterChip(selected = core == 1, onClick = { core = 1 }, label = { Text("Pine") })
                    }
                }
            }
            SegmentedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.daphne_fpa_sign))
                    Box {
                        OutlinedButton(onClick = { keyMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Key, null); Spacer(Modifier.width(8.dp))
                            Text(keys.firstOrNull { it.id == keyId }?.config?.name ?: keyId)
                        }
                        DropdownMenu(expanded = keyMenu, onDismissRequest = { keyMenu = false }) {
                            keys.forEach { k ->
                                DropdownMenuItem(text = { Text(k.config.name + if (k.builtIn) " · " + stringResource(R.string.daphne_fpa_keys_builtin) else "") },
                                    onClick = { keyId = k.id; keyMenu = false })
                            }
                        }
                    }
                    SectionTitle(stringResource(R.string.daphne_fpa_official))
                    Text(stringResource(R.string.daphne_fpa_official_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { pickOfficial.launch(arrayOf("*/*")) }) { Icon(Icons.Filled.FileOpen, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.daphne_fpa_pick_apk)) }
                        Spacer(Modifier.width(8.dp))
                        Text(if (official != null) "official.apk" else stringResource(R.string.daphne_fpa_official_none), Modifier.weight(1f), maxLines = 1)
                        if (official != null) IconButton(onClick = { official = null }) { Icon(Icons.Filled.Close, null) }
                    }
                }
            }
            SegmentedCard {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { dynamic = !dynamic },
                    headlineContent = { Text(stringResource(R.string.daphne_fpa_dynamic)) },
                    supportingContent = { Text(stringResource(R.string.daphne_fpa_dynamic_hint)) },
                    trailingContent = { Switch(checked = dynamic, onCheckedChange = { dynamic = it }) }
                )
            }
            Button(onClick = {
                val key = keys.first { it.id == keyId }.config
                val job = PatchJob(context.applicationContext, source, PatchOptions(bypass, core, key, official, dynamic))
                PatchJob.current = job
                Thread({ job.run() }, "DaphneFpaPatch").start()
                onStarted()
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.daphne_fpa_start)) }
        }
    }
}

@Composable
private fun ProgressScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val job = PatchJob.current ?: run { onBack(); return }
    val finished by job.finished
    val success by job.success
    var installing by remember { mutableStateOf(false) }
    var mismatch by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var savedPath by remember { mutableStateOf<String?>(null) }

    fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_LONG).show()
    fun apks() = listOfNotNull(job.output) + job.outputSplits

    // Like FPA: a successful patch lands in Download/FPA/FPA_Patch_*.apk without another tap.
    LaunchedEffect(finished, success) {
        if (finished && success && savedPath == null) {
            val out = job.output ?: return@LaunchedEffect
            withContext(Dispatchers.IO) { runCatching { Fpa.copyToDownload(context, out, job.outputName()) } }
                .onSuccess { savedPath = it }
        }
    }

    fun systemInstall() {
        // Without Daphne's service: Android's own installer through a PackageInstaller session.
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { SessionInstaller.install(context, apks()) } }
            r.onFailure { toast(context.getString(R.string.daphne_fpa_install_failed, it.message ?: it.toString())) }
        }
    }

    fun install(uninstallFirst: Boolean = false) {
        installing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                if (uninstallFirst) Fpa.uninstallPrivileged(job.source.packageName)
                Fpa.installPrivileged(context, apks())
            }
            installing = false
            when (r) {
                Fpa.InstallResult.Ok -> toast(context.getString(R.string.daphne_fpa_installed))
                Fpa.InstallResult.SignatureMismatch -> mismatch = true
                Fpa.InstallResult.NoService -> { toast(context.getString(R.string.daphne_fpa_no_service_install)); systemInstall() }
                is Fpa.InstallResult.Failed -> toast(context.getString(R.string.daphne_fpa_install_failed, r.message.take(300)))
            }
        }
    }

    val stageNames = listOf(
        R.string.daphne_fpa_stage_prepare, R.string.daphne_fpa_stage_manifest, R.string.daphne_fpa_stage_sign,
        R.string.daphne_fpa_stage_build, R.string.daphne_fpa_stage_split
    )
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.daphne_fpa_progress), if (finished) onBack else null)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SegmentedCard {
                    ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { AppIcon(job.source.packageName) },
                        headlineContent = { Text(job.source.label, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(job.source.packageName) })
                }
            }
            items(stageNames.indices.filter { it < 4 || job.hasSplits }.toList()) { i ->
                val st = job.stages[i]
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            when (st) {
                                StageStatus.RUNNING -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                StageStatus.DONE -> Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                                StageStatus.FAILED -> Icon(Icons.Filled.Error, null, tint = MaterialTheme.colorScheme.error)
                                StageStatus.PENDING -> Icon(Icons.Outlined.HourglassEmpty, null, tint = MaterialTheme.colorScheme.outline)
                            }
                        },
                        headlineContent = { Text(stringResource(stageNames[i])) },
                        supportingContent = {
                            Text(stringResource(when (st) {
                                StageStatus.DONE -> R.string.daphne_fpa_status_done
                                StageStatus.RUNNING -> R.string.daphne_fpa_status_running
                                StageStatus.FAILED -> R.string.daphne_fpa_status_failed
                                StageStatus.PENDING -> R.string.daphne_fpa_status_pending
                            }) + job.details[i].let { if (st == StageStatus.FAILED && it.isNotEmpty()) "：$it" else "" })
                        }
                    )
                }
            }
            if (finished && success) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    savedPath?.let { Text(stringResource(R.string.daphne_fpa_copied, it), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(modifier = Modifier.weight(1f), onClick = {
                            scope.launch {
                                val out = job.output ?: return@launch
                                withContext(Dispatchers.IO) { runCatching { Fpa.copyToDownload(context, out, job.outputName()) } }
                                    .onSuccess { savedPath = it; toast(context.getString(R.string.daphne_fpa_copied, it)) }
                                    .onFailure { toast(it.message ?: it.toString()) }
                            }
                        }) { Text(stringResource(R.string.daphne_fpa_copy_download)) }
                        Button(modifier = Modifier.weight(1f), enabled = !installing, onClick = { install() }) {
                            if (installing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Text(stringResource(R.string.daphne_fpa_install))
                        }
                    }
                }
            }
            if (finished && !success) item {
                Text(stringResource(R.string.daphne_fpa_failed, job.details.firstOrNull { it.isNotEmpty() && job.stages.contains(StageStatus.FAILED) }
                    ?: ""), color = MaterialTheme.colorScheme.error)
            }
            item {
                TextButton(onClick = { showLog = !showLog }) { Text(stringResource(R.string.daphne_fpa_log)) }
                AnimatedVisibility(showLog) {
                    SegmentedCard {
                        Text(job.log.value, Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (mismatch) AlertDialog(
        onDismissRequest = { mismatch = false },
        title = { Text(stringResource(R.string.daphne_fpa_sig_mismatch_title)) },
        text = { Text(stringResource(R.string.daphne_fpa_sig_mismatch, job.source.label)) },
        confirmButton = { TextButton(onClick = { mismatch = false; install(uninstallFirst = true) }) { Text(stringResource(R.string.daphne_fpa_uninstall_install)) } },
        dismissButton = { TextButton(onClick = { mismatch = false }) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@Composable
private fun ScopeScreen(app: PatchedApp, bottomPadding: Dp, onBack: () -> Unit, onRepatch: (PatchSource) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var modules by remember { mutableStateOf<List<XposedModule>?>(null) }
    var entries by remember { mutableStateOf(Fpa.scope(context, app.packageName)) }
    var apiFor by remember { mutableStateOf<XposedModule?>(null) }
    var busy by remember { mutableStateOf(false) }
    var users by remember { mutableStateOf<List<Pair<Int, String>>?>(null) }
    LaunchedEffect(Unit) {
        // Scopes an app got from FPA itself (or from before Daphne's prefs were cleared) come first.
        val imported = withContext(Dispatchers.IO) { Fpa.importScopeIfUnknown(context, app.packageName) }
        if (imported) {
            entries = Fpa.scope(context, app.packageName)
            Toast.makeText(context, R.string.daphne_fpa_imported, Toast.LENGTH_SHORT).show()
        }
        modules = withContext(Dispatchers.IO) { Fpa.modules(context) }
        // Bring the file in line with what Daphne remembers (module APK paths may have moved).
        withContext(Dispatchers.IO) { Fpa.syncScopeFile(context, app.packageName) }
    }
    fun set(m: XposedModule, e: ScopeEntry) {
        entries = entries + (m.packageName to e)
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                Fpa.setScope(context, app.packageName, m.packageName, e).also {
                    // A modern module's own UI shows the new scope at once.
                    if (m.modern) runCatching { XposedServicePush.push(context, m.packageName) }
                }
            }
            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.daphne_fpa_scope_title, app.label), onBack)
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(stringResource(R.string.daphne_fpa_scope_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val src = withContext(Dispatchers.IO) { runCatching { PatchJob.fromInstalled(context, app.packageName) } }
                            busy = false
                            src.onSuccess(onRepatch).onFailure { Toast.makeText(context, it.message ?: it.toString(), Toast.LENGTH_LONG).show() }
                        }
                    }) { Text(stringResource(R.string.daphne_fpa_repatch)) }
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.fromParts("package", app.packageName, null)))
                    }) { Text(stringResource(R.string.daphne_fpa_uninstall)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { Fpa.forceStop(app.packageName) }
                            if (ok) {
                                Toast.makeText(context, context.getString(R.string.daphne_fpa_restart_done, app.label), Toast.LENGTH_SHORT).show()
                                context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { runCatching { context.startActivity(it) } }
                            } else Toast.makeText(context, R.string.daphne_service_not_running, Toast.LENGTH_SHORT).show()
                        }
                    }) { Text(stringResource(R.string.daphne_fpa_restart_app)) }
                    TextButton(onClick = {
                        scope.launch {
                            val me = android.os.Process.myUid() / 100000
                            val list = withContext(Dispatchers.IO) { Fpa.users() }.filter { it.first != me }
                            if (list.isEmpty()) Toast.makeText(context, R.string.daphne_fpa_users_none, Toast.LENGTH_SHORT).show() else users = list
                        }
                    }) { Text(stringResource(R.string.daphne_fpa_other_users)) }
                    TextButton(onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { Fpa.dexopt(app.packageName) }
                            Toast.makeText(context, if (ok) R.string.daphne_fpa_dexopt_done else R.string.daphne_service_not_running, Toast.LENGTH_SHORT).show()
                        }
                    }) { Text(stringResource(R.string.daphne_fpa_dexopt)) }
                }
            }
            val list = modules
            if (list == null) item { Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            else if (list.isEmpty()) item { SegmentedCard { Text(stringResource(R.string.daphne_fpa_no_modules), Modifier.padding(20.dp)) } }
            else items(list, key = { it.packageName }) { m ->
                val e = entries[m.packageName] ?: ScopeEntry(false, 0)
                val api = if (e.api > 0) e.api else m.defaultApi
                SegmentedCard {
                    Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(m.packageName)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.label, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text(listOf(m.versionName, stringResource(R.string.daphne_fpa_api_list, m.apiLevels.joinToString(", ")))
                                    .filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = e.enabled, onCheckedChange = { set(m, e.copy(enabled = it)) })
                        }
                        if (m.description.isNotBlank()) Text(m.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, modifier = Modifier.padding(top = 6.dp))
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            TagChip(stringResource(R.string.daphne_fpa_use_api, api))
                            if (m.apiLevels.size > 1) TextButton(onClick = { apiFor = m }) { Text(stringResource(R.string.daphne_fpa_choose_api, "").trim()) }
                        }
                    }
                }
            }
        }
    }
    users?.let { list ->
        AlertDialog(
            onDismissRequest = { users = null },
            title = { Text(stringResource(R.string.daphne_fpa_other_users)) },
            text = {
                Column {
                    list.forEach { (id, name) ->
                        Row(Modifier.fillMaxWidth().clickable {
                            users = null
                            scope.launch {
                                val err = withContext(Dispatchers.IO) { Fpa.installForUser(app.packageName, id) }
                                Toast.makeText(context, err ?: context.getString(R.string.daphne_fpa_user_installed, id), Toast.LENGTH_LONG).show()
                            }
                        }.padding(vertical = 8.dp)) { Text("$id · $name") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { users = null }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
    apiFor?.let { m ->
        val cur = (entries[m.packageName]?.api ?: 0).let { if (it > 0) it else m.defaultApi }
        AlertDialog(
            onDismissRequest = { apiFor = null },
            title = { Text(stringResource(R.string.daphne_fpa_choose_api, m.label)) },
            text = {
                Column {
                    m.apiLevels.forEach { v ->
                        Row(Modifier.fillMaxWidth().clickable {
                            set(m, (entries[m.packageName] ?: ScopeEntry(false, 0)).copy(api = v)); apiFor = null
                        }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = v == cur, onClick = null)
                            Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.daphne_fpa_use_api, v))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { apiFor = null }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}

@Composable
private fun KeysScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    var keys by remember { mutableStateOf(Fpa.signingKeys(context)) }
    var def by remember { mutableStateOf(Fpa.defaultKeyId(context)) }
    var picked by remember { mutableStateOf<ByteArray?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) picked = runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
    }
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.daphne_fpa_sign_manager), onBack)
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { Text(stringResource(R.string.daphne_fpa_key_public_warn), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(keys, key = { it.id }) { k ->
                SegmentedCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Filled.Key, null) },
                        headlineContent = { Text(k.config.name) },
                        supportingContent = { Text(k.config.alias + if (k.builtIn) " · " + stringResource(R.string.daphne_fpa_keys_builtin) else "") },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (def == k.id) TagChip(stringResource(R.string.daphne_fpa_key_default))
                                else TextButton(onClick = { Fpa.setDefaultKeyId(context, k.id); def = k.id }) { Text(stringResource(R.string.daphne_fpa_key_set_default)) }
                                if (!k.builtIn) IconButton(onClick = {
                                    Fpa.deleteKey(context, k.id); if (def == k.id) { Fpa.setDefaultKeyId(context, "fpa"); def = "fpa" }
                                    keys = Fpa.signingKeys(context)
                                }) { Icon(Icons.Filled.Close, stringResource(R.string.daphne_fpa_key_delete)) }
                            }
                        }
                    )
                }
            }
            item {
                FilledTonalButton(onClick = { pick.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.daphne_fpa_key_import))
                }
            }
        }
    }
    picked?.let { bytes ->
        var name by remember { mutableStateOf("") }
        var store by remember { mutableStateOf("") }
        var alias by remember { mutableStateOf("") }
        var kp by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(stringResource(R.string.daphne_fpa_key_import)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.daphne_fpa_key_name)) }, singleLine = true)
                    OutlinedTextField(store, { store = it }, label = { Text(stringResource(R.string.daphne_fpa_key_store_pass)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(alias, { alias = it }, label = { Text(stringResource(R.string.daphne_fpa_key_alias)) }, singleLine = true)
                    OutlinedTextField(kp, { kp = it }, label = { Text(stringResource(R.string.daphne_fpa_key_pass)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { Fpa.importKey(context, bytes, name.ifBlank { alias }, store, alias, kp) }
                        .onSuccess { Toast.makeText(context, R.string.daphne_fpa_key_imported, Toast.LENGTH_SHORT).show(); keys = Fpa.signingKeys(context); picked = null }
                        .onFailure { Toast.makeText(context, context.getString(R.string.daphne_fpa_key_failed, it.message ?: it.toString()), Toast.LENGTH_LONG).show() }
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}

@Composable
private fun ExportScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AppPicker(bottomPadding, onBack, onSource = {}, title = R.string.daphne_fpa_select_app, onlyPatched = true, onApp = { pkg ->
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val ai = context.packageManager.getApplicationInfo(pkg, 0)
                    val label = Fpa.appLabel(context, ai).replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                    val ver = context.packageManager.getPackageInfo(pkg, 0).versionName.orEmpty()
                    Fpa.copyToDownload(context, File(ai.sourceDir), "FPA_Patch_${label}_${ver}_installed.apk")
                }
            }
            r.onSuccess { Toast.makeText(context, context.getString(R.string.daphne_fpa_export_done, it), Toast.LENGTH_LONG).show(); onBack() }
                .onFailure { Toast.makeText(context, it.message ?: it.toString(), Toast.LENGTH_LONG).show() }
        }
    })
}

@Suppress("unused")
private fun shareUri(ctx: android.content.Context, f: File) =
    FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
