/*
 * Daphne – 设备管理 (device-owner tools), GPL-3.0.
 *
 * Everything here runs in Daphne's own process with Daphne's own device-owner (or profile-owner)
 * privilege – the same privilege it shares with Dhizuku clients – through the public
 * DevicePolicyManager API. Feature set, restriction list and the per-call semantics follow:
 *   - OwnDroid (BinTianqi/OwnDroid 5f945cc, GPL-3.0): app management (hide / suspend / block
 *     uninstall / user-control-disabled / metered data / permission grant state / clear data /
 *     enable system app), user restrictions, system options, lock-screen and keyguard features,
 *     network (always-on VPN, private DNS), delegated scopes. In particular the
 *     "hide an app that is on the user-control-disabled list" work-around (remove it from the
 *     list, hide, put it back) is OwnDroid's.
 *   - InstallerX Revived (wxxsfxyzm/InstallerX-Revived 4c51e23, GPL-3.0,
 *     DhizukuPrivilegedService.setDefaultInstaller): locking the default installer with
 *     addPersistentPreferredActivity, generalised here to the launcher as well; silent install
 *     through a PackageInstaller session as device owner.
 *   - Dhizuku (iamr0s/Dhizuku, GPL-3.0): the keep-alive daemon (see dhizuku/DhizukuKeepAlive.kt).
 *   - Brik (Hotaro26/brik, Apache-2.0) / Buge App Manager (GPL-3.0): idea only – suspend + block
 *     uninstall as a pair ("锁定应用"); no code taken.
 */
package moe.shizuku.manager.daphne.owner

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import moe.shizuku.manager.daphne.dhizuku.DeviceOwner
import moe.shizuku.manager.daphne.fpa.SessionInstaller

/** Chinese UI with English fallback, without a resource entry for every restriction name. */
fun Context.zh(zh: String, en: String): String {
    val lang = resources.configuration.locales[0]?.language ?: "en"
    return if (lang == "zh") zh else en
}

data class Restriction(val key: String, val zh: String, val en: String, val minApi: Int = 0, val warn: Boolean = false)

/** The user restrictions worth a switch (OwnDroid's list, trimmed to what a phone owner uses). */
val RESTRICTIONS = listOf(
    Restriction("no_config_wifi", "禁止配置 WLAN", "Disallow Wi-Fi config"),
    Restriction("no_change_wifi_state", "禁止开关 WLAN", "Disallow Wi-Fi on/off", 33),
    Restriction("no_wifi_tethering", "禁止 WLAN 热点", "Disallow Wi-Fi hotspot", 33),
    Restriction("no_config_tethering", "禁止网络共享设置", "Disallow tethering config"),
    Restriction("no_config_mobile_networks", "禁止移动网络设置", "Disallow mobile network config"),
    Restriction("no_data_roaming", "禁止数据漫游", "Disallow data roaming", 24),
    Restriction("no_config_vpn", "禁止 VPN 设置", "Disallow VPN config"),
    Restriction("no_config_private_dns", "禁止私人 DNS 设置", "Disallow private DNS config", 29),
    Restriction("no_airplane_mode", "禁止飞行模式", "Disallow airplane mode", 28),
    Restriction("no_bluetooth", "禁止蓝牙", "Disallow Bluetooth", 26),
    Restriction("no_bluetooth_sharing", "禁止蓝牙分享", "Disallow Bluetooth sharing", 26),
    Restriction("no_sms", "禁止短信", "Disallow SMS"),
    Restriction("no_outgoing_calls", "禁止拨打电话", "Disallow outgoing calls"),
    Restriction("no_install_apps", "禁止安装应用", "Disallow installing apps"),
    Restriction("no_install_unknown_sources", "禁止安装未知来源应用", "Disallow unknown sources"),
    Restriction("no_install_unknown_sources_globally", "全局禁止未知来源", "Disallow unknown sources globally", 29),
    Restriction("no_uninstall_apps", "禁止卸载应用", "Disallow uninstalling apps"),
    Restriction("no_control_apps", "禁止控制应用（强停/清除数据）", "Disallow app control"),
    Restriction("disallow_config_default_apps", "禁止更改默认应用", "Disallow default apps config", 34),
    Restriction("no_factory_reset", "禁止恢复出厂设置", "Disallow factory reset"),
    Restriction("no_safe_boot", "禁止安全模式", "Disallow safe boot", 23),
    Restriction("no_debugging_features", "禁止调试功能（会断开 ADB 与 ADB 启动的服务）", "Disallow debugging (kills ADB and ADB-started services)", 0, true),
    Restriction("no_usb_file_transfer", "禁止 USB 文件传输", "Disallow USB file transfer"),
    Restriction("no_mount_physical_media", "禁止挂载外部存储", "Disallow external media"),
    Restriction("no_config_credentials", "禁止配置凭据", "Disallow credential config"),
    Restriction("no_modify_accounts", "禁止修改账户", "Disallow modifying accounts"),
    Restriction("no_add_user", "禁止添加用户", "Disallow adding users"),
    Restriction("no_remove_user", "禁止删除用户", "Disallow removing users"),
    Restriction("no_user_switch", "禁止切换用户", "Disallow user switch", 28),
    Restriction("no_config_screen_timeout", "禁止更改屏幕超时", "Disallow screen timeout config", 28),
    Restriction("no_config_brightness", "禁止调节亮度", "Disallow brightness config", 28),
    Restriction("no_config_date_time", "禁止更改日期时间", "Disallow date/time config", 28),
    Restriction("no_config_locale", "禁止更改语言", "Disallow locale config", 28),
    Restriction("no_config_location", "禁止位置设置", "Disallow location config", 28),
    Restriction("no_share_location", "禁止共享位置", "Disallow sharing location"),
    Restriction("no_adjust_volume", "禁止调节音量", "Disallow volume adjust"),
    Restriction("no_unmute_microphone", "禁止取消麦克风静音", "Disallow unmuting microphone"),
    Restriction("no_camera_toggle", "禁止相机隐私开关", "Disallow camera toggle", 31),
    Restriction("no_microphone_toggle", "禁止麦克风隐私开关", "Disallow microphone toggle", 31),
    Restriction("no_set_wallpaper", "禁止更换壁纸", "Disallow wallpaper", 24),
    Restriction("no_set_user_icon", "禁止更换用户头像", "Disallow user icon", 24),
    Restriction("no_create_windows", "禁止悬浮窗", "Disallow overlay windows"),
    Restriction("no_system_error_dialogs", "隐藏系统错误对话框", "Hide system error dialogs", 28),
    Restriction("no_autofill", "禁止自动填充", "Disallow autofill", 26),
    Restriction("no_printing", "禁止打印", "Disallow printing", 28),
    Restriction("no_content_capture", "禁止内容捕获", "Disallow content capture", 29),
    Restriction("no_network_reset", "禁止重置网络", "Disallow network reset"),
    Restriction("no_ambient_display", "禁止息屏显示", "Disallow ambient display", 28),
    Restriction("no_config_cell_broadcasts", "禁止小区广播设置", "Disallow cell broadcast config"),
    Restriction("no_fun", "禁止彩蛋", "Disallow easter eggs"),
)

data class DelegationScope(val key: String, val zh: String, val en: String, val minApi: Int)

val DELEGATIONS = listOf(
    DelegationScope("delegation-package-access", "隐藏/挂起应用", "Hide / suspend apps", 26),
    DelegationScope("delegation-block-uninstall", "禁止卸载", "Block uninstall", 26),
    DelegationScope("delegation-permission-grant", "授予运行时权限", "Grant runtime permissions", 26),
    DelegationScope("delegation-enable-system-app", "启用系统应用", "Enable system apps", 26),
    DelegationScope("delegation-install-existing-package", "安装已有应用", "Install existing packages", 28),
    DelegationScope("delegation-keep-uninstalled-packages", "保留已卸载应用", "Keep uninstalled packages", 28),
    DelegationScope("delegation-app-restrictions", "应用限制配置", "App restrictions", 26),
    DelegationScope("delegation-cert-install", "安装证书", "Install certificates", 26),
    DelegationScope("delegation-cert-selection", "选择证书", "Certificate selection", 29),
    DelegationScope("delegation-network-logging", "网络日志", "Network logging", 29),
    DelegationScope("delegation-security-logging", "安全日志", "Security logging", 31),
)

data class AppState(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val enabled: Boolean,
    val hidden: Boolean,
    val suspended: Boolean,
    val uninstallBlocked: Boolean,
    val userControlDisabled: Boolean,
    val meteredDisabled: Boolean,
)

/** Thin wrapper around DevicePolicyManager as Daphne (device or profile owner). */
class Owner(private val ctx: Context) {
    val dpm: DevicePolicyManager = ctx.getSystemService(DevicePolicyManager::class.java)
    val admin: ComponentName = DeviceOwner.component(ctx)
    val isOwner get() = DeviceOwner.isOwner(ctx)
    val isDeviceOwner get() = runCatching { dpm.isDeviceOwnerApp(ctx.packageName) }.getOrDefault(false)

    /** Runs a DPM call; null on success, the error message otherwise. */
    inline fun call(block: () -> Unit): String? = try { block(); null } catch (t: Throwable) { t.message ?: t.toString() }

    // ------------------------------------------------------------------ apps

    @SuppressLint("QueryPermissionsNeeded")
    fun apps(includeSystem: Boolean): List<AppState> {
        val pm = ctx.packageManager
        val ucd = if (Build.VERSION.SDK_INT >= 30) runCatching { dpm.getUserControlDisabledPackages(admin).toSet() }.getOrDefault(emptySet()) else emptySet()
        val metered = if (Build.VERSION.SDK_INT >= 28) runCatching { dpm.getMeteredDataDisabledPackages(admin).toSet() }.getOrDefault(emptySet()) else emptySet()
        @Suppress("DEPRECATION")
        val list = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
        return list.asSequence()
            .filter { it.packageName != ctx.packageName }
            .filter { ai ->
                // MATCH_UNINSTALLED_PACKAGES also lists packages removed for this user; keep
                // only installed ones and the ones this owner hid.
                val installed = (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                installed || runCatching { dpm.isApplicationHidden(admin, ai.packageName) }.getOrDefault(false)
            }
            .filter { includeSystem || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || isHidden(it.packageName) }
            .map { ai ->
                AppState(
                    pkg = ai.packageName,
                    label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.packageName),
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    enabled = ai.enabled,
                    hidden = isHidden(ai.packageName),
                    suspended = runCatching { dpm.isPackageSuspended(admin, ai.packageName) }.getOrDefault(false),
                    uninstallBlocked = runCatching { dpm.isUninstallBlocked(admin, ai.packageName) }.getOrDefault(false),
                    userControlDisabled = ai.packageName in ucd,
                    meteredDisabled = ai.packageName in metered,
                )
            }
            .sortedWith(compareBy<AppState> { !(it.hidden || it.suspended || it.uninstallBlocked) }.thenBy { it.label.lowercase() })
            .toList()
    }

    fun isHidden(pkg: String) = runCatching { dpm.isApplicationHidden(admin, pkg) }.getOrDefault(false)

    fun setHidden(pkg: String, hidden: Boolean): String? = call {
        // OwnDroid: a package on the user-control-disabled list cannot be hidden; take it off,
        // hide, put it back.
        val ucd = if (Build.VERSION.SDK_INT >= 30) dpm.getUserControlDisabledPackages(admin) else emptyList()
        if (pkg in ucd && Build.VERSION.SDK_INT >= 30) dpm.setUserControlDisabledPackages(admin, ucd - pkg)
        try {
            if (!dpm.setApplicationHidden(admin, pkg, hidden) && isHidden(pkg) != hidden) error("setApplicationHidden refused")
        } finally {
            if (pkg in ucd && Build.VERSION.SDK_INT >= 30) dpm.setUserControlDisabledPackages(admin, ucd)
        }
    }

    fun setSuspended(pkg: String, suspended: Boolean): String? = call {
        val failed = dpm.setPackagesSuspended(admin, arrayOf(pkg), suspended)
        if (failed.isNotEmpty()) error("setPackagesSuspended refused $pkg")
    }

    /**
     * Daphne 1.0.4 (Shizuku-Next "Dhizuku Labs" batch suspend, ported from ShizukuPlus): one
     * setPackagesSuspended call for many packages. Boot-critical packages are refused again here.
     * Returns the packages the platform refused, or the error.
     */
    fun setSuspendedBatch(pkgs: Collection<String>, suspended: Boolean): Pair<List<String>, String?> {
        val pm = ctx.packageManager
        val safe = pkgs.filterNot { p ->
            val ai = runCatching { pm.getApplicationInfo(p, 0) }.getOrNull()
            moe.shizuku.manager.manage.BootCriticalPackages.isBootCritical(p, ai)
        }
        val skipped = pkgs - safe.toSet()
        if (safe.isEmpty()) return skipped.toList() to null
        return try {
            val failed = dpm.setPackagesSuspended(admin, safe.toTypedArray(), suspended)
            (failed.toList() + skipped) to null
        } catch (t: Throwable) {
            pkgs.toList() to (t.message ?: t.toString())
        }
    }

    fun setUninstallBlocked(pkg: String, blocked: Boolean): String? = call {
        dpm.setUninstallBlocked(admin, pkg, blocked)
        if (dpm.isUninstallBlocked(admin, pkg) != blocked) error("setUninstallBlocked refused")
    }

    fun setUserControlDisabled(pkg: String, disabled: Boolean): String? = call {
        if (Build.VERSION.SDK_INT < 30) error("Android 11+")
        val cur = dpm.getUserControlDisabledPackages(admin)
        dpm.setUserControlDisabledPackages(admin, if (disabled) (cur + pkg).distinct() else cur - pkg)
    }

    fun setMeteredDisabled(pkg: String, disabled: Boolean): String? = call {
        if (Build.VERSION.SDK_INT < 28) error("Android 9+")
        val cur = dpm.getMeteredDataDisabledPackages(admin)
        val failed = dpm.setMeteredDataDisabledPackages(admin, if (disabled) (cur + pkg).distinct() else cur - pkg)
        if (pkg in failed) error("refused")
    }

    fun enableSystemApp(pkg: String): String? = call { dpm.enableSystemApp(admin, pkg) }

    fun clearData(pkg: String, done: (Boolean) -> Unit): String? = call {
        if (Build.VERSION.SDK_INT < 28) error("Android 9+")
        dpm.clearApplicationUserData(admin, pkg, ctx.mainExecutor) { _, ok -> done(ok) }
    }

    /** Silent as device owner (PackageInstaller lets the owner uninstall without the user). */
    fun uninstall(pkg: String): String? = call {
        val intent = Intent(ctx, SessionInstaller.Receiver::class.java).setAction(SessionInstaller.ACTION)
        val pi = PendingIntent.getBroadcast(ctx, pkg.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        ctx.packageManager.packageInstaller.uninstall(pkg, pi.intentSender)
    }

    data class Perm(val name: String, val label: String, val state: Int)

    /** The app's runtime (dangerous) permissions and their grant state as this owner set it. */
    fun permissions(pkg: String): List<Perm> {
        val pm = ctx.packageManager
        val info: PackageInfo = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS) }.getOrNull() ?: return emptyList()
        return info.requestedPermissions.orEmpty().distinct().mapNotNull { name ->
            val pi = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull() ?: return@mapNotNull null
            val base = if (Build.VERSION.SDK_INT >= 28) pi.protection else pi.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
            if (base != PermissionInfo.PROTECTION_DANGEROUS) return@mapNotNull null
            Perm(name, runCatching { pi.loadLabel(pm).toString() }.getOrDefault(name), runCatching { dpm.getPermissionGrantState(admin, pkg, name) }.getOrDefault(0))
        }.sortedBy { it.label }
    }

    fun setPermission(pkg: String, perm: String, state: Int): String? = call {
        if (!dpm.setPermissionGrantState(admin, pkg, perm, state)) error("refused")
    }

    // ------------------------------------------------------------------ install

    /** Silent install as device owner: no confirmation is shown for the owner's session. */
    fun install(apks: List<java.io.File>): String? = call { SessionInstaller.install(ctx, apks) }

    // ------------------------------------------------------------------ restrictions

    fun restrictions(): Set<String> = runCatching { dpm.getUserRestrictions(admin).keySet().filter { dpm.getUserRestrictions(admin).getBoolean(it) }.toSet() }.getOrDefault(emptySet())

    fun setRestriction(key: String, on: Boolean): String? = call {
        if (on) dpm.addUserRestriction(admin, key) else dpm.clearUserRestriction(admin, key)
    }

    // ------------------------------------------------------------------ system options

    data class SystemState(
        val camera: Boolean, val screenCapture: Boolean, val statusBar: Boolean?, val autoTime: Boolean?,
        val autoTimeZone: Boolean?, val muted: Boolean, val usbData: Boolean?, val stayOn: Boolean, val adb: Boolean,
        val location: Boolean?,
    )

    fun system(): SystemState = SystemState(
        camera = runCatching { dpm.getCameraDisabled(admin) }.getOrDefault(false),
        screenCapture = runCatching { dpm.getScreenCaptureDisabled(admin) }.getOrDefault(false),
        statusBar = if (Build.VERSION.SDK_INT >= 34) runCatching { dpm.isStatusBarDisabled }.getOrNull() else null,
        autoTime = if (Build.VERSION.SDK_INT >= 30) runCatching { dpm.getAutoTimeEnabled(admin) }.getOrNull() else null,
        autoTimeZone = if (Build.VERSION.SDK_INT >= 30) runCatching { dpm.getAutoTimeZoneEnabled(admin) }.getOrNull() else null,
        muted = runCatching { dpm.isMasterVolumeMuted(admin) }.getOrDefault(false),
        usbData = if (Build.VERSION.SDK_INT >= 31) runCatching { dpm.isUsbDataSignalingEnabled }.getOrNull() else null,
        stayOn = Settings.Global.getInt(ctx.contentResolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0,
        adb = Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0,
        location = if (Build.VERSION.SDK_INT >= 28) runCatching { ctx.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }.getOrNull() else null,
    )

    fun setCamera(disabled: Boolean) = call { dpm.setCameraDisabled(admin, disabled) }
    fun setScreenCapture(disabled: Boolean) = call { dpm.setScreenCaptureDisabled(admin, disabled) }
    fun setStatusBar(disabled: Boolean) = call { if (!dpm.setStatusBarDisabled(admin, disabled)) error("refused") }
    fun setAutoTime(on: Boolean) = call { if (Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeEnabled(admin, on) }
    fun setAutoTimeZone(on: Boolean) = call { if (Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeZoneEnabled(admin, on) }
    fun setMuted(on: Boolean) = call { dpm.setMasterVolumeMuted(admin, on) }
    fun setUsbData(on: Boolean) = call { if (Build.VERSION.SDK_INT >= 31) dpm.isUsbDataSignalingEnabled = on }
    fun setStayOn(on: Boolean) = call { dpm.setGlobalSetting(admin, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, if (on) "15" else "0") }
    fun setAdb(on: Boolean) = call { dpm.setGlobalSetting(admin, Settings.Global.ADB_ENABLED, if (on) "1" else "0") }
    fun setLocation(on: Boolean) = call { if (Build.VERSION.SDK_INT >= 30) dpm.setLocationEnabled(admin, on) else error("Android 11+") }

    fun lockNow() = call { dpm.lockNow() }
    fun reboot() = call { dpm.reboot(admin) }
    fun setKeyguardDisabled(disabled: Boolean) = call { if (!dpm.setKeyguardDisabled(admin, disabled)) error("refused (a secure lock screen is set?)") }

    // ------------------------------------------------------------------ lock screen

    val keyguardFeatures = listOf(
        DevicePolicyManager.KEYGUARD_DISABLE_SECURE_CAMERA to ("锁屏相机" to "Lock-screen camera"),
        DevicePolicyManager.KEYGUARD_DISABLE_SECURE_NOTIFICATIONS to ("锁屏通知" to "Lock-screen notifications"),
        DevicePolicyManager.KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS to ("锁屏通知内容" to "Notification contents"),
        DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT to ("指纹解锁" to "Fingerprint unlock"),
        DevicePolicyManager.KEYGUARD_DISABLE_TRUST_AGENTS to ("可信代理（Smart Lock）" to "Trust agents (Smart Lock)"),
        DevicePolicyManager.KEYGUARD_DISABLE_WIDGETS_ALL to ("锁屏小部件" to "Lock-screen widgets"),
    ) + (if (Build.VERSION.SDK_INT >= 28) listOf(DevicePolicyManager.KEYGUARD_DISABLE_FACE to ("人脸解锁" to "Face unlock")) else emptyList())

    fun keyguardDisabled(): Int = runCatching { dpm.getKeyguardDisabledFeatures(admin) }.getOrDefault(0)
    fun setKeyguardFeature(flag: Int, disabled: Boolean) = call {
        val cur = dpm.getKeyguardDisabledFeatures(admin)
        dpm.setKeyguardDisabledFeatures(admin, if (disabled) cur or flag else cur and flag.inv())
    }

    fun lockScreenInfo(): String = runCatching { dpm.deviceOwnerLockScreenInfo?.toString() }.getOrNull().orEmpty()
    fun setLockScreenInfo(text: String) = call { dpm.setDeviceOwnerLockScreenInfo(admin, text.ifBlank { null }) }
    fun maxTimeToLock(): Long = runCatching { dpm.getMaximumTimeToLock(admin) }.getOrDefault(0L)
    fun setMaxTimeToLock(ms: Long) = call { dpm.setMaximumTimeToLock(admin, ms) }
    fun supportMessage(): String = runCatching { dpm.getShortSupportMessage(admin)?.toString() }.getOrNull().orEmpty()
    fun setSupportMessage(text: String) = call { dpm.setShortSupportMessage(admin, text.ifBlank { null }) }

    // ------------------------------------------------------------------ network

    fun alwaysOnVpn(): String? = runCatching { dpm.getAlwaysOnVpnPackage(admin) }.getOrNull()
    fun alwaysOnLockdown(): Boolean = if (Build.VERSION.SDK_INT >= 29) runCatching { dpm.isAlwaysOnVpnLockdownEnabled(admin) }.getOrDefault(false) else false
    fun setAlwaysOnVpn(pkg: String?, lockdown: Boolean) = call { dpm.setAlwaysOnVpnPackage(admin, pkg, lockdown) }

    fun vpnApps(): List<Pair<String, String>> {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        return pm.queryIntentServices(Intent("android.net.VpnService"), 0).mapNotNull { it.serviceInfo?.packageName }.distinct()
            .map { it to runCatching { pm.getApplicationInfo(it, 0).loadLabel(pm).toString() }.getOrDefault(it) }
    }

    fun privateDns(): Pair<Int, String?> = if (Build.VERSION.SDK_INT >= 29) runCatching {
        dpm.getGlobalPrivateDnsMode(admin) to dpm.getGlobalPrivateDnsHost(admin)
    }.getOrDefault(0 to null) else 0 to null

    fun setPrivateDns(host: String?): String? = call {
        if (Build.VERSION.SDK_INT < 29) error("Android 10+")
        val r = if (host.isNullOrBlank()) dpm.setGlobalPrivateDnsModeOpportunistic(admin)
        else dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, host.trim())
        if (r != DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) error("error $r")
    }

    // ------------------------------------------------------------------ default apps (InstallerX)

    private fun installerFilter() = IntentFilter().apply {
        addAction(Intent.ACTION_MAIN); addAction(Intent.ACTION_VIEW)
        @Suppress("DEPRECATION") addAction(Intent.ACTION_INSTALL_PACKAGE)
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("content"); addDataScheme("file")
        addDataType("application/vnd.android.package-archive")
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
    }

    @Suppress("DEPRECATION")
    fun candidates(home: Boolean): List<Pair<ComponentName, String>> {
        val pm = ctx.packageManager
        val intent = if (home) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        else Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://x/y.apk"), "application/vnd.android.package-archive")
        return pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { ri ->
            ComponentName(ri.activityInfo.packageName, ri.activityInfo.name) to runCatching { ri.loadLabel(pm).toString() }.getOrDefault(ri.activityInfo.packageName)
        }.distinctBy { it.first }
    }

    private fun prefs() = ctx.getSharedPreferences("daphne_owner", Context.MODE_PRIVATE)
    fun lockedDefault(home: Boolean): String? = prefs().getString(if (home) "lock_home" else "lock_installer", null)

    fun lockDefault(home: Boolean, component: ComponentName?): String? = call {
        val key = if (home) "lock_home" else "lock_installer"
        prefs().getString(key, null)?.let { old ->
            ComponentName.unflattenFromString(old)?.let { dpm.clearPackagePersistentPreferredActivities(admin, it.packageName) }
        }
        if (component != null) dpm.addPersistentPreferredActivity(admin, if (home) homeFilter() else installerFilter(), component)
        prefs().edit().putString(key, component?.flattenToString()).apply()
    }

    // ------------------------------------------------------------------ delegation

    fun delegatedScopes(pkg: String): Set<String> = if (Build.VERSION.SDK_INT >= 26)
        runCatching { dpm.getDelegatedScopes(admin, pkg).toSet() }.getOrDefault(emptySet()) else emptySet()

    fun setDelegatedScopes(pkg: String, scopes: Collection<String>) = call {
        if (Build.VERSION.SDK_INT < 26) error("Android 8+")
        dpm.setDelegatedScopes(admin, pkg, scopes.toList())
    }

    fun delegates(): Map<String, Set<String>> {
        if (Build.VERSION.SDK_INT < 29) return emptyMap()
        val out = LinkedHashMap<String, MutableSet<String>>()
        DELEGATIONS.filter { Build.VERSION.SDK_INT >= it.minApi }.forEach { d ->
            runCatching { dpm.getDelegatePackages(admin, d.key) }.getOrNull()?.forEach { p -> out.getOrPut(p) { linkedSetOf() }.add(d.key) }
        }
        return out
    }

    @Suppress("unused")
    private val um get() = ctx.getSystemService(UserManager::class.java)

    @Suppress("unused")
    private fun sessionParamsSilent() = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
}
