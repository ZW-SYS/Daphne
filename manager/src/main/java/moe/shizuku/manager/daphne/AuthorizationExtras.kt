package moe.shizuku.manager.daphne

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Parcel
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.dhizuku.DeviceOwner
import moe.shizuku.manager.daphne.dhizuku.DhizukuGrants
import moe.shizuku.manager.ui.component.SegmentedCard
import rikka.parcelablelist.ParcelableListSlice
import rikka.shizuku.Shizuku

/** Talks to the Stellar layer inside Daphne's server through manager-only Shizuku transactions. */
object StellarManager {
    const val FLAG_ASK = 0
    const val FLAG_GRANTED = 1
    const val FLAG_DENIED = 2

    data class App(
        val packageName: String,
        val uid: Int,
        val flag: Int,
        val follow: Int,
        val declaresFollow: Boolean,
        val running: Boolean
    )

    fun list(userId: Int = -1): List<App> {
        val binder = Shizuku.getBinder() ?: return emptyList()
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("moe.shizuku.server.IShizukuService")
            data.writeInt(userId)
            binder.transact(10101, data, reply, 0)
            reply.readException()
            @Suppress("UNCHECKED_CAST")
            val list = (ParcelableListSlice.CREATOR.createFromParcel(reply) as ParcelableListSlice<Bundle>).list.orEmpty()
            list.map {
                App(
                    it.getString("package") ?: "", it.getInt("uid"), it.getInt("flag"), it.getInt("follow"),
                    it.getBoolean("declaresFollow"), it.getBoolean("running")
                )
            }
        } catch (t: Throwable) {
            emptyList()
        } finally {
            data.recycle(); reply.recycle()
        }
    }

    fun setFlag(uid: Int, permission: String, flag: Int): Boolean {
        val binder = Shizuku.getBinder() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("moe.shizuku.server.IShizukuService")
            data.writeInt(uid)
            data.writeString(permission)
            data.writeInt(flag)
            binder.transact(10102, data, reply, 0)
            reply.readException()
            true
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle(); reply.recycle()
        }
    }
}

@Composable
private fun AppIconSmall(context: Context, pkg: String) {
    val bmp = remember(pkg) {
        runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(40.dp))
    else Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(40.dp))
}

private fun label(pm: PackageManager, pkg: String) =
    runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)

@Composable
fun TagChip(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/**
 * Shown at the top of the 授权 tab: Stellar clients (with a "Stellar" tag) and the built-in
 * Dhizuku server. Shizuku clients stay in the list below it.
 */
@Composable
fun DaphneAuthorizationExtras(query: String, refreshKey: Int) {
    val context = LocalContext.current
    val pm = context.packageManager
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<StellarManager.App>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshKey, version) {
        apps = withContext(Dispatchers.IO) { if (Priv.available()) StellarManager.list() else emptyList() }
    }
    val shown = apps.filter {
        query.isBlank() || it.packageName.contains(query, true) || label(pm, it.packageName).contains(query, true) ||
            PinyinMatcher.matches(label(pm, it.packageName), query)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DhizukuCard()
        AnimatedVisibility(visible = shown.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.daphne_stellar_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp)
                )
                for (app in shown) {
                    SegmentedCard {
                        Column {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                                leadingContent = { AppIconSmall(context, app.packageName) },
                                headlineContent = { Text(label(pm, app.packageName)) },
                                supportingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TagChip("Stellar")
                                        if (app.running) TagChip(stringResource(R.string.daphne_running))
                                        Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                    }
                                },
                                trailingContent = {
                                    Switch(
                                        checked = app.flag == StellarManager.FLAG_GRANTED,
                                        onCheckedChange = { on ->
                                            scope.launch(Dispatchers.IO) {
                                                StellarManager.setFlag(app.uid, "stellar",
                                                    if (on) StellarManager.FLAG_GRANTED else StellarManager.FLAG_DENIED)
                                                version++
                                            }
                                        }
                                    )
                                }
                            )
                            if (app.declaresFollow) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(R.string.daphne_stellar_follow), style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = app.follow == StellarManager.FLAG_GRANTED,
                                        onCheckedChange = { on ->
                                            scope.launch(Dispatchers.IO) {
                                                StellarManager.setFlag(app.uid, "follow_stellar_startup",
                                                    if (on) StellarManager.FLAG_GRANTED else StellarManager.FLAG_ASK)
                                                version++
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.daphne_shizuku_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun DhizukuCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var owner by remember { mutableStateOf(DeviceOwner.isOwner(context)) }
    var busy by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var grants by remember { mutableStateOf(DhizukuGrants.grantedUids()) }
    SegmentedCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.daphne_dhizuku_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(if (owner) R.string.daphne_dhizuku_active else R.string.daphne_dhizuku_inactive),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AssistChip(onClick = { expanded = !expanded }, label = { Text(stringResource(R.string.daphne_details)) })
            }
            AnimatedVisibility(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.daphne_dhizuku_explain), style = MaterialTheme.typography.bodySmall)
                    if (!owner) {
                        FilledTonalButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                val (ok, out) = withContext(Dispatchers.IO) { DeviceOwner.activate(context) }
                                owner = ok
                                busy = false
                                Toast.makeText(context, if (ok) context.getString(R.string.daphne_dhizuku_activated) else out.take(300), Toast.LENGTH_LONG).show()
                            }
                        }) { Text(stringResource(R.string.daphne_dhizuku_activate)) }
                    } else {
                        OutlinedButton(onClick = {
                            owner = !DeviceOwner.deactivate(context)
                        }) { Text(stringResource(R.string.daphne_dhizuku_deactivate)) }
                        var keep by remember { mutableStateOf(moe.shizuku.manager.daphne.dhizuku.DhizukuKeepAlive.isEnabled(context)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.daphne_dhizuku_keep_title), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.daphne_dhizuku_keep_summary), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = keep, onCheckedChange = {
                                keep = it
                                moe.shizuku.manager.daphne.dhizuku.DhizukuKeepAlive.setEnabled(context, it)
                                if (!it) moe.shizuku.manager.daphne.dhizuku.DhizukuKeepAlive.soften(context)
                            })
                        }
                        if (keep) TextButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                val report = withContext(Dispatchers.IO) { moe.shizuku.manager.daphne.dhizuku.DhizukuKeepAlive.harden(context) }
                                busy = false
                                Toast.makeText(context, report.take(400), Toast.LENGTH_LONG).show()
                            }
                        }) { Text(stringResource(R.string.daphne_dhizuku_keep_harden)) }
                    }
                    val pm = context.packageManager
                    for (uid in grants) {
                        val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: continue
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIconSmall(context, pkg)
                            Spacer(Modifier.width(12.dp))
                            Text(label(pm, pkg), modifier = Modifier.weight(1f))
                            TagChip("Dhizuku")
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = true, onCheckedChange = {
                                DhizukuGrants.setGranted(uid, false)
                                grants = DhizukuGrants.grantedUids()
                            })
                        }
                    }
                }
            }
        }
    }
}
