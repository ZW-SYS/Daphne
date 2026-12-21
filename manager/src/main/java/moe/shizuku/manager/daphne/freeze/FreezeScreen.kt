package moe.shizuku.manager.daphne.freeze

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn as DialogList
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.PinyinMatcher
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.daphne.TagChip
import moe.shizuku.manager.ui.component.AppIcon
import moe.shizuku.manager.ui.component.RefreshBox
import moe.shizuku.manager.ui.component.SegmentedCard

private enum class FreezeFilter(val label: Int) {
    LIST(R.string.daphne_freeze_filter_list),
    USER(R.string.daphne_freeze_filter_user),
    SYSTEM(R.string.daphne_freeze_filter_system),
    FROZEN(R.string.daphne_freeze_filter_frozen)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FreezeScreen(bottomPadding: Dp, active: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<FreezeApp>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadedOnce by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(FreezeFilter.USER) }
    var mode by remember { mutableStateOf(Freezer.mode(context)) }
    var listed by remember { mutableStateOf(Freezer.list(context)) }
    var showModes by remember { mutableStateOf(false) }
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    val snackbar = remember { SnackbarHostState() }
    val serviceUp = Priv.available()
    val modeReady = mode.backend != FreezeBackend.IDLE && Freezer.unavailableReason(context, mode) == null

    LaunchedEffect(active, reload) {
        if (!active) return@LaunchedEffect
        loading = !loadedOnce
        apps = withContext(Dispatchers.IO) { Freezer.load(context) }
        loading = false
        loadedOnce = true
    }

    // Back from another app or the launcher: the states may have changed behind our back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, active) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME && active && loadedOnce) reload++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun replace(updated: FreezeApp) {
        apps = apps.map { if (it.packageName == updated.packageName) updated else it }
    }

    fun act(block: suspend () -> String?) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { block() }
            if (err != null) snackbar.showSnackbar(err.take(200))
            reload++
        }
    }

    /** Freeze/unfreeze one app: the item flips at once, then shows the state the system reports. */
    fun toggle(app: FreezeApp) {
        if (busy[app.packageName] == true) return
        val freeze = !app.frozen
        busy[app.packageName] = true
        replace(Freezer.optimistic(app, mode, freeze))
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                if (freeze) Freezer.freeze(context, app.packageName, mode) else Freezer.unfreeze(context, app.packageName, mode)
            }
            val real = withContext(Dispatchers.IO) { Freezer.query(context, app.packageName) }
            replace(real ?: app)
            busy.remove(app.packageName)
            if (err != null) snackbar.showSnackbar(context.getString(R.string.daphne_freeze_failed, app.label, err.take(160)))
        }
    }

    val shown = apps.filter { a ->
        when (filter) {
            FreezeFilter.LIST -> a.packageName in listed
            FreezeFilter.USER -> !a.system
            FreezeFilter.SYSTEM -> a.system
            FreezeFilter.FROZEN -> a.frozen
        } && PinyinMatcher.matches(a.label, query, a.packageName)
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.daphne_tab_freeze)) })

        // The fix for Hail's search: a plain text field (KeyboardType.Text), so letters, pinyin
        // and Chinese can be typed; digits additionally match T9 keys.
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text(stringResource(R.string.daphne_freeze_search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, null) }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search, autoCorrectEnabled = false),
            shape = MaterialTheme.shapes.extraLarge,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary
            )
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(FreezeFilter.entries.toList()) { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(stringResource(f.label)) })
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip(
                onClick = { showModes = true },
                label = { Text(stringResource(R.string.daphne_work_mode_current, stringResource(mode.label)), maxLines = 1) },
                leadingIcon = { Icon(Icons.Outlined.Tune, null) }
            )
        }

        if (showModes) {
            AlertDialog(
                onDismissRequest = { showModes = false },
                title = { Text(stringResource(R.string.daphne_work_mode)) },
                text = {
                    DialogList(Modifier.heightIn(max = 460.dp)) {
                        items(FreezeMode.entries.toList()) { m ->
                            val reason = Freezer.unavailableReason(context, m)
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = reason == null) { mode = m; Freezer.setMode(context, m); showModes = false }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = mode == m, onClick = null, enabled = reason == null)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(stringResource(m.label),
                                        color = if (reason == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                                    if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showModes = false }) { Text(stringResource(android.R.string.ok)) } }
            )
        }

        AnimatedVisibility(!serviceUp) {
            SegmentedCard(Modifier.padding(16.dp, 8.dp)) {
                Text(stringResource(R.string.daphne_service_not_running), Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.error)
            }
        }

        if (listed.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    act { val n = Freezer.freezeAll(context); context.getString(R.string.daphne_freeze_done_all, n) }
                }, modifier = Modifier.weight(1f), enabled = modeReady) {
                    Icon(Icons.Filled.AcUnit, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.daphne_freeze_all))
                }
                FilledTonalButton(onClick = {
                    act { val n = Freezer.unfreezeAll(context); context.getString(R.string.daphne_unfreeze_done_all, n) }
                }, modifier = Modifier.weight(1f), enabled = modeReady) {
                    Icon(Icons.Outlined.LocalFireDepartment, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.daphne_unfreeze_all))
                }
            }
        }

        RefreshBox(isRefreshing = loading, onRefresh = { reload++ }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (shown.isEmpty() && loadedOnce) {
                    item {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.daphne_freeze_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(shown, key = { it.packageName }) { app ->
                    val pinned = app.packageName in listed
                    val tint by animateColorAsState(
                        if (app.frozen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        label = "frozenTint"
                    )
                    val iconScale by animateFloatAsState(if (app.frozen) 0.88f else 1f, label = "iconScale")
                    SegmentedCard(color = tint, modifier = Modifier.animateItem()) {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.combinedClickable(
                                onClick = { act { if (!Freezer.launch(context, app)) context.getString(R.string.daphne_freeze_no_launcher) else null } },
                                onLongClick = { Freezer.setInList(context, app.packageName, !pinned); listed = Freezer.list(context) }
                            ),
                            leadingContent = { Box(Modifier.scale(iconScale)) { AppIcon(app.packageName) } },
                            headlineContent = { Text(app.label, maxLines = 1) },
                            supportingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    when {
                                        app.hidden -> TagChip(stringResource(R.string.daphne_freeze_state_hidden))
                                        app.suspended -> TagChip(stringResource(R.string.daphne_freeze_state_suspended))
                                        app.disabled -> TagChip(stringResource(R.string.daphne_freeze_state_disabled))
                                        app.stopped && !app.system -> TagChip(stringResource(R.string.daphne_freeze_state_stopped))
                                    }
                                    if (app.system) TagChip(stringResource(R.string.daphne_freeze_filter_system))
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { Freezer.setInList(context, app.packageName, !pinned); listed = Freezer.list(context) }) {
                                        Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                            contentDescription = stringResource(R.string.daphne_freeze_filter_list),
                                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (busy[app.packageName] == true) {
                                        CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                                    }
                                    Surface(
                                        onClick = { toggle(app) },
                                        enabled = busy[app.packageName] != true && (app.frozen || modeReady),
                                        shape = MaterialTheme.shapes.large,
                                        color = if (app.frozen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = if (app.frozen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                    ) {
                                        Text(
                                            stringResource(if (app.frozen) R.string.daphne_unfreeze else R.string.daphne_freeze),
                                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPadding + 8.dp))
    }
}
