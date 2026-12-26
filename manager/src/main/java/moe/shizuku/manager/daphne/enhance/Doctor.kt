/*
 * Daphne – 服务医生 (Service Doctor). The idea and the list of checks follow thejaustin/ShizukuPlus
 * (Apache-2.0) "Service Doctor"; re-implemented compactly for Daphne.
 * Also: Root 兼容桥 (SU Bridge) deployment, script from ShizukuPlus (Apache-2.0).
 */
package moe.shizuku.manager.daphne.enhance

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.utils.newShellProcess

data class Check(
    val title: Int,
    val ok: Boolean?,
    val detail: String,
    /** Fixes through the service; null = nothing automatic. Returns true when fixed. */
    val fix: (() -> Boolean)? = null,
    /** Opens a system screen where the user can fix it by hand. */
    val open: Intent? = null
)

object Doctor {
    private val OEM_AUTOSTART = listOf(
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
        ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
    )

    fun autostartIntent(ctx: Context): Intent? = OEM_AUTOSTART.map { Intent().setComponent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        .firstOrNull { it.resolveActivity(ctx.packageManager) != null }

    fun run(ctx: Context): List<Check> {
        val list = ArrayList<Check>()
        val up = Priv.available()
        val uid = if (up) Priv.uid() else -1
        list += Check(R.string.daphne_doc_service, up,
            if (!up) ctx.getString(R.string.daphne_service_not_running)
            else ctx.getString(R.string.daphne_doc_service_uid, if (uid == 0) "root" else if (uid == 2000) "adb shell" else uid.toString()))

        val pm = ctx.getSystemService(PowerManager::class.java)
        val ignoring = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        list += Check(R.string.daphne_doc_battery, ignoring,
            ctx.getString(if (ignoring) R.string.daphne_doc_ok else R.string.daphne_doc_battery_bad),
            fix = if (up && !ignoring) ({ Priv.ok("cmd deviceidle whitelist +${ctx.packageName}") }) else null,
            open = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        val dev = Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        list += Check(R.string.daphne_doc_devopts, dev, ctx.getString(if (dev) R.string.daphne_doc_ok else R.string.daphne_doc_devopts_bad),
            open = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        if (Build.VERSION.SDK_INT >= 30) {
            val wifiAdb = Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0) == 1
            list += Check(R.string.daphne_doc_wadb, wifiAdb, ctx.getString(if (wifiAdb) R.string.daphne_doc_ok else R.string.daphne_doc_wadb_bad),
                fix = if (!wifiAdb) ({ Wireless.enableWirelessDebugging(ctx) }) else null)
        }

        if (Build.VERSION.SDK_INT >= 31 && up) {
            val max = Priv.out("device_config get activity_manager max_phantom_processes")?.trim()
            val monitor = Priv.out("settings get global settings_enable_monitor_phantom_procs")?.trim()
            val ok = (max?.toIntOrNull() ?: 32) >= 1000 || monitor == "false"
            list += Check(R.string.daphne_doc_phantom, ok,
                ctx.getString(if (ok) R.string.daphne_doc_ok else R.string.daphne_doc_phantom_bad),
                fix = if (!ok) ({
                    Priv.exec("device_config set_sync_disabled_for_tests persistent; " +
                        "device_config put activity_manager max_phantom_processes 2147483647; " +
                        "settings put global settings_enable_monitor_phantom_procs false")
                    true
                }) else null)
        }

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
            list += Check(R.string.daphne_doc_notif, granted, ctx.getString(if (granted) R.string.daphne_doc_ok else R.string.daphne_doc_notif_bad),
                fix = if (up && !granted) ({ Priv.ok("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS") }) else null)
        }

        val auto = autostartIntent(ctx)
        if (auto != null) {
            list += Check(R.string.daphne_doc_autostart, null, ctx.getString(R.string.daphne_doc_autostart_hint, Hardware.romName()), open = auto)
        }
        if (Hardware.isHuaweiOrHonor) {
            list += Check(R.string.daphne_doc_huawei, null, ctx.getString(R.string.daphne_doc_huawei_hint))
        }
        return list
    }
}

object Wireless {
    /** Turns wireless debugging on: with our own WRITE_SECURE_SETTINGS grant, else through the service. */
    fun enableWirelessDebugging(ctx: Context): Boolean {
        val direct = runCatching { Settings.Global.putInt(ctx.contentResolver, "adb_wifi_enabled", 1) }.getOrDefault(false)
        if (direct) return true
        return Priv.ok("settings put global adb_wifi_enabled 1")
    }

    /** Developer options, with Huawei/Honor/OEM fallbacks (HarmonyOS & MagicOS ignore some intents). */
    fun openDeveloperOptions(ctx: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity")),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.DevelopmentSettings")),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$DevelopmentSettingsActivity")),
            Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
        )
        for (i in candidates) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(i); true }.getOrDefault(false)) return
        }
    }

    fun openAccessibility(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun isLoopbackPortOpen(port: Int): Boolean = runCatching {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 500) }
        true
    }.getOrDefault(false)

    @Suppress("unused")
    fun appDetails(ctx: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
}

object RootBridge {
    const val DIR = "/data/local/tmp/daphne/bin"

    private fun push(ctx: Context, asset: String, dest: String, mode: String): Boolean {
        val bytes = runCatching { ctx.assets.open(asset).use { it.readBytes() } }.getOrNull() ?: return false
        val p = newShellProcess("mkdir -p $DIR && cat > $dest && chmod $mode $dest") ?: return false
        return runCatching {
            p.outputStream.use { it.write(bytes) }
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    fun deploy(ctx: Context): Boolean {
        val ok = push(ctx, "rish_shizuku.dex", "$DIR/rish_shizuku.dex", "400") &&
            push(ctx, "rish", "$DIR/rish", "755") &&
            push(ctx, "daphne_su", "$DIR/su", "755")
        if (ok) Priv.exec("sed -i 's/MANAGER_PKG/${ctx.packageName}/' $DIR/rish")
        return ok
    }

    fun present(): Boolean = Priv.ok("test -x $DIR/su")

    /** Daphne 1.0.4: the bridge only hands over to a system su when this flag file exists. */
    fun prefersSystemSu(): Boolean = Priv.ok("test -f $DIR/prefer_system_su")
    fun setPreferSystemSu(on: Boolean): Boolean =
        Priv.ok(if (on) "touch $DIR/prefer_system_su" else "rm -f $DIR/prefer_system_su")
    fun remove(): Boolean = Priv.ok("rm -rf /data/local/tmp/daphne/bin")
}
