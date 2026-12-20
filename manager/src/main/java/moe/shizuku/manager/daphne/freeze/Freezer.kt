/*
 * Daphne – 冻结 (app freezer). A port of Hail (aistra0528/Hail, GPL-3.0): the same working modes
 * (工作模式) as Hail's AppManager/HailData, with the Shizuku modes running through Daphne's own
 * privileged service, the Root modes through `su`, the device-owner/Dhizuku modes through
 * DevicePolicyManager while Daphne is the device owner (it is its own Dhizuku server), the Island
 * modes through Island/Insular's freeze API and the system-app modes in-process.
 */
package moe.shizuku.manager.daphne.freeze

import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.annotation.StringRes
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.daphne.dhizuku.DeviceOwner
import moe.shizuku.manager.utils.ShizukuSystemApis
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Who carries out a freeze, as in Hail's working modes. */
enum class FreezeBackend { IDLE, SHIZUKU, ROOT, DHIZUKU, OWNER, ISLAND, PRIVAPP }

/** What a freeze does to the app. */
enum class FreezeAction { NONE, STOP, DISABLE, HIDE, SUSPEND }

/** Hail's 工作模式, same keys as HailData (shizuku_disable, su_hide, owner_suspend …). */
enum class FreezeMode(val key: String, val backend: FreezeBackend, val action: FreezeAction, @StringRes val label: Int) {
    IDLE("default", FreezeBackend.IDLE, FreezeAction.NONE, R.string.daphne_mode_default),
    SHIZUKU_STOP("shizuku_stop", FreezeBackend.SHIZUKU, FreezeAction.STOP, R.string.daphne_mode_shizuku_stop),
    SHIZUKU_DISABLE("shizuku_disable", FreezeBackend.SHIZUKU, FreezeAction.DISABLE, R.string.daphne_mode_shizuku_disable),
    SHIZUKU_HIDE("shizuku_hide", FreezeBackend.SHIZUKU, FreezeAction.HIDE, R.string.daphne_mode_shizuku_hide),
    SHIZUKU_SUSPEND("shizuku_suspend", FreezeBackend.SHIZUKU, FreezeAction.SUSPEND, R.string.daphne_mode_shizuku_suspend),
    SU_STOP("su_stop", FreezeBackend.ROOT, FreezeAction.STOP, R.string.daphne_mode_su_stop),
    SU_DISABLE("su_disable", FreezeBackend.ROOT, FreezeAction.DISABLE, R.string.daphne_mode_su_disable),
    SU_HIDE("su_hide", FreezeBackend.ROOT, FreezeAction.HIDE, R.string.daphne_mode_su_hide),
    SU_SUSPEND("su_suspend", FreezeBackend.ROOT, FreezeAction.SUSPEND, R.string.daphne_mode_su_suspend),
    DHIZUKU_HIDE("dhizuku_hide", FreezeBackend.DHIZUKU, FreezeAction.HIDE, R.string.daphne_mode_dhizuku_hide),
    DHIZUKU_SUSPEND("dhizuku_suspend", FreezeBackend.DHIZUKU, FreezeAction.SUSPEND, R.string.daphne_mode_dhizuku_suspend),
    OWNER_HIDE("owner_hide", FreezeBackend.OWNER, FreezeAction.HIDE, R.string.daphne_mode_owner_hide),
    OWNER_SUSPEND("owner_suspend", FreezeBackend.OWNER, FreezeAction.SUSPEND, R.string.daphne_mode_owner_suspend),
    ISLAND_HIDE("island_hide", FreezeBackend.ISLAND, FreezeAction.HIDE, R.string.daphne_mode_island_hide),
    ISLAND_SUSPEND("island_suspend", FreezeBackend.ISLAND, FreezeAction.SUSPEND, R.string.daphne_mode_island_suspend),
    PRIVAPP_STOP("privapp_stop", FreezeBackend.PRIVAPP, FreezeAction.STOP, R.string.daphne_mode_privapp_stop),
    PRIVAPP_DISABLE("privapp_disable", FreezeBackend.PRIVAPP, FreezeAction.DISABLE, R.string.daphne_mode_privapp_disable);

    companion object {
        /** Daphne 1.0.0 stored only the action ("disable"/"hide"/"suspend"), always through Shizuku. */
        fun of(key: String?): FreezeMode = when (key) {
            null -> SHIZUKU_DISABLE
            "disable" -> SHIZUKU_DISABLE
            "hide" -> SHIZUKU_HIDE
            "suspend" -> SHIZUKU_SUSPEND
            else -> entries.firstOrNull { it.key == key } ?: SHIZUKU_DISABLE
        }
    }
}

data class FreezeApp(
    val packageName: String,
    val label: String,
    val system: Boolean,
    val disabled: Boolean,
    val hidden: Boolean,
    val suspended: Boolean,
    val stopped: Boolean,
    val info: ApplicationInfo
) {
    val frozen get() = disabled || hidden || suspended
}

/** `su` from the app's own process, for Hail's Root modes. */
object RootShell {
    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su",
        "/vendor/bin/su", "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su"
    )

    fun suPresent(): Boolean =
        SU_PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) } ||
            (System.getenv("PATH").orEmpty().split(':').any { runCatching { File(it, "su").exists() }.getOrDefault(false) })

    /** Root is reachable either through su or because Daphne's own service already runs as uid 0. */
    fun available(): Boolean = suPresent() || Priv.uid() == 0

    fun exec(cmd: String, timeoutSec: Long = 30): Pair<Int, String>? {
        if (!suPresent()) return if (Priv.uid() == 0) Priv.exec(cmd, timeoutSec) else null
        return try {
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            p.outputStream.bufferedWriter().use { it.write("$cmd\nexit\n") }
            val out = StringBuilder()
            val reader = Thread { runCatching { out.append(p.inputStream.bufferedReader().readText()) } }
                .apply { isDaemon = true; start() }
            val done = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) runCatching { p.destroy() }
            reader.join(2000)
            (if (done) p.exitValue() else -1) to out.toString().trim()
        } catch (t: Throwable) {
            Log.w("DaphneRoot", "su failed", t)
            null
        }
    }
}

/** Island / Insular freeze API, as Hail's HIsland. */
object IslandApi {
    const val PERMISSION_FREEZE_PACKAGE = "com.oasisfeng.island.permission.FREEZE_PACKAGE"
    const val PERMISSION_SUSPEND_PACKAGE = "com.oasisfeng.island.permission.SUSPEND_PACKAGE"
    private const val ACTION_SUSPEND = "com.oasisfeng.island.action.SUSPEND"
    private const val ACTION_UNSUSPEND = "com.oasisfeng.island.action.UNSUSPEND"
    private const val ACTION_FREEZE = "com.oasisfeng.island.action.FREEZE"
    private const val ACTION_UNFREEZE = "com.oasisfeng.island.action.UNFREEZE"
    private const val EXTRA_CALLER_ID = "caller"

    private val handler by lazy { Handler(HandlerThread("DaphneIsland").apply { start() }.looper) }

    fun ownerApp(ctx: Context): String? {
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java) ?: return null
        return listOf("com.oasisfeng.island", "com.oasisfeng.island.fdroid")
            .firstOrNull { runCatching { dpm.isProfileOwnerApp(it) }.getOrDefault(false) }
    }

    fun permission(action: FreezeAction) =
        if (action == FreezeAction.SUSPEND) PERMISSION_SUSPEND_PACKAGE else PERMISSION_FREEZE_PACKAGE

    fun granted(ctx: Context, action: FreezeAction) =
        ctx.checkSelfPermission(permission(action)) == PackageManager.PERMISSION_GRANTED

    fun set(ctx: Context, pkg: String, action: FreezeAction, frozen: Boolean): Boolean {
        val owner = ownerApp(ctx) ?: return false
        val act = when (action) {
            FreezeAction.SUSPEND -> if (frozen) ACTION_SUSPEND else ACTION_UNSUSPEND
            else -> if (frozen) ACTION_FREEZE else ACTION_UNFREEZE
        }
        val intent = Intent(act).apply {
            data = Uri.fromParts("package", pkg, null)
            setPackage(owner)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra(EXTRA_CALLER_ID, PendingIntent.getActivity(ctx, 0, Intent(), PendingIntent.FLAG_IMMUTABLE))
        }
        val latch = CountDownLatch(1)
        var ok = false
        ctx.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                ok = resultCode == Activity.RESULT_OK
                if (!ok) Log.i("DaphneIsland", resultData.orEmpty())
                latch.countDown()
            }
        }, handler, Activity.RESULT_OK, null, null)
        latch.await(3, TimeUnit.SECONDS)
        return ok
    }
}

object Freezer {
    private const val TAG = "DaphneFreezer"
    private const val PREFS = "daphne_freezer"
    private const val KEY_LIST = "list"
    private const val KEY_MODE = "mode"

    private const val MATCH_UNINSTALLED_PACKAGES = 0x00002000
    private const val MATCH_DISABLED_COMPONENTS = 0x00000200
    private const val PRIVATE_FLAG_HIDDEN = 1
    private const val FLAG_SUSPENDED = 1 shl 30
    private const val QUERY_FLAGS = (MATCH_UNINSTALLED_PACKAGES or MATCH_DISABLED_COMPONENTS).toLong()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The global working mode (工作模式). */
    fun mode(ctx: Context) = FreezeMode.of(prefs(ctx).getString(KEY_MODE, null))
    fun setMode(ctx: Context, m: FreezeMode) = prefs(ctx).edit().putString(KEY_MODE, m.key).apply()

    /** The user's "冻结列表" – the apps one tap freezes or unfreezes together. */
    fun list(ctx: Context): Set<String> = prefs(ctx).getStringSet(KEY_LIST, emptySet()).orEmpty()
    fun setInList(ctx: Context, pkg: String, inList: Boolean) {
        val s = list(ctx).toMutableSet()
        if (inList) s.add(pkg) else s.remove(pkg)
        prefs(ctx).edit().putStringSet(KEY_LIST, s).apply()
    }

    private fun user(): Int = android.os.Process.myUid() / 100000

    private fun isSystemApp(ctx: Context) = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

    /**
     * Null when [mode] can be used right now, otherwise the reason it cannot (shown under the
     * greyed-out entry in the 工作模式 dialog).
     */
    fun unavailableReason(ctx: Context, mode: FreezeMode): String? = when (mode.backend) {
        FreezeBackend.IDLE -> null
        FreezeBackend.SHIZUKU -> if (Priv.available()) null else ctx.getString(R.string.daphne_mode_reason_service)
        FreezeBackend.ROOT -> if (RootShell.available()) null else ctx.getString(R.string.daphne_mode_reason_root)
        FreezeBackend.DHIZUKU, FreezeBackend.OWNER ->
            if (DeviceOwner.isOwner(ctx)) null else ctx.getString(R.string.daphne_mode_reason_owner)
        FreezeBackend.ISLAND -> when {
            IslandApi.ownerApp(ctx) == null -> ctx.getString(R.string.daphne_mode_reason_island)
            else -> null
        }
        FreezeBackend.PRIVAPP -> {
            val perm = if (mode.action == FreezeAction.STOP) "android.permission.FORCE_STOP_PACKAGES"
            else "android.permission.CHANGE_COMPONENT_ENABLED_STATE"
            if (isSystemApp(ctx) && ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) null
            else ctx.getString(R.string.daphne_mode_reason_privapp)
        }
    }

    private fun isHidden(ai: ApplicationInfo): Boolean = runCatching {
        val f = ApplicationInfo::class.java.getDeclaredField("privateFlags")
        f.isAccessible = true
        (f.getInt(ai) and PRIVATE_FLAG_HIDDEN) != 0
    }.getOrDefault(false)

    private fun toApp(ctx: Context, pi: PackageInfo): FreezeApp? {
        val ai = pi.applicationInfo ?: return null
        if (pi.packageName == ctx.packageName) return null
        // A package that is truly uninstalled for this user but kept data is not ours to show.
        if ((ai.flags and ApplicationInfo.FLAG_INSTALLED) == 0) return null
        val label = runCatching { ai.loadLabel(ctx.packageManager).toString() }.getOrDefault(pi.packageName)
        return FreezeApp(
            packageName = pi.packageName,
            label = label,
            system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            disabled = !ai.enabled,
            hidden = isHidden(ai),
            suspended = (ai.flags and FLAG_SUSPENDED) != 0,
            stopped = (ai.flags and ApplicationInfo.FLAG_STOPPED) != 0,
            info = ai
        )
    }

    /**
     * Every app of the current user, hidden ones included. Read as the shell through Daphne's
     * service when it runs: the app's own PackageManager caches application info on the client
     * side, which is why 1.0.0 kept showing the old state right after a freeze.
     */
    fun load(ctx: Context): List<FreezeApp> {
        val viaService: List<PackageInfo>? = if (Priv.available()) {
            runCatching { ShizukuSystemApis.getInstalledPackagesAsShellOrNull(QUERY_FLAGS, user()) }
                .getOrNull()?.takeIf { it.isNotEmpty() }
        } else null
        val pkgs: List<PackageInfo> = viaService ?: runCatching {
            @Suppress("DEPRECATION") ctx.packageManager.getInstalledPackages(QUERY_FLAGS.toInt())
        }.getOrDefault(emptyList())
        return pkgs.mapNotNull { toApp(ctx, it) }
            .sortedWith(compareBy({ !it.frozen }, { it.label.lowercase() }))
    }

    /** The real current state of one package, read the same way as [load]. */
    fun query(ctx: Context, pkg: String): FreezeApp? {
        val pi = (if (Priv.available()) ShizukuSystemApis.getPackageInfoAsShell(pkg, QUERY_FLAGS, user()) else null)
            ?: runCatching {
                @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(pkg, QUERY_FLAGS.toInt())
            }.getOrNull()
            ?: return null
        return toApp(ctx, pi)
    }

    private fun shellOk(r: Pair<Int, String>?): String? = when {
        r == null -> "service not running"
        r.first == 0 && !r.second.contains("Error", true) && !r.second.contains("Exception") -> null
        else -> r.second.ifEmpty { "exit ${r.first}" }
    }

    private fun shellCommand(pkg: String, action: FreezeAction, frozen: Boolean): String? {
        val q = Priv.q(pkg)
        val u = user()
        return when (action) {
            FreezeAction.NONE -> null
            FreezeAction.STOP -> if (frozen) "am force-stop --user $u $q" else null
            FreezeAction.DISABLE -> if (frozen) "am force-stop --user $u $q; pm disable-user --user $u $q" else "pm enable --user $u $q"
            FreezeAction.HIDE -> if (frozen) "pm hide --user $u $q" else "pm unhide --user $u $q"
            FreezeAction.SUSPEND -> if (frozen) "am force-stop --user $u $q; pm suspend --user $u $q" else "pm unsuspend --user $u $q"
        }
    }

    private fun dpmSet(ctx: Context, pkg: String, action: FreezeAction, frozen: Boolean): String? {
        if (!DeviceOwner.isOwner(ctx)) return ctx.getString(R.string.daphne_mode_reason_owner)
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        val admin = DeviceOwner.component(ctx)
        return runCatching {
            when (action) {
                FreezeAction.HIDE -> {
                    dpm.setApplicationHidden(admin, pkg, frozen)
                    null
                }
                FreezeAction.SUSPEND -> dpm.setPackagesSuspended(admin, arrayOf(pkg), frozen)
                    .takeIf { it.isNotEmpty() }?.let { "setPackagesSuspended refused: ${it.joinToString()}" }
                else -> null
            }
        }.getOrElse { it.message ?: it.toString() }
    }

    private fun forceStopInProcess(ctx: Context, pkg: String): Boolean = runCatching {
        val am = ctx.getSystemService(ActivityManager::class.java)
        if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.invoke(am::class.java, am, "forceStopPackage", pkg)
        else am::class.java.getMethod("forceStopPackage", String::class.java).invoke(am, pkg)
        true
    }.getOrElse { Log.w(TAG, "forceStopPackage", it); false }

    private fun privapp(ctx: Context, pkg: String, action: FreezeAction, frozen: Boolean): String? = runCatching {
        when (action) {
            FreezeAction.STOP -> if (frozen && !forceStopInProcess(ctx, pkg)) "forceStopPackage failed" else null
            FreezeAction.DISABLE -> {
                if (frozen) forceStopInProcess(ctx, pkg)
                ctx.packageManager.setApplicationEnabledSetting(
                    pkg,
                    if (frozen) PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    0
                )
                null
            }
            else -> null
        }
    }.getOrElse { it.message ?: it.toString() }

    /** One backend, one action. Returns an error message, or null on success. */
    private fun run(ctx: Context, pkg: String, backend: FreezeBackend, action: FreezeAction, frozen: Boolean): String? =
        when (backend) {
            FreezeBackend.IDLE -> ctx.getString(R.string.daphne_mode_idle_hint)
            FreezeBackend.SHIZUKU -> shellCommand(pkg, action, frozen)?.let { shellOk(Priv.exec(it)) }
            FreezeBackend.ROOT -> shellCommand(pkg, action, frozen)?.let {
                RootShell.exec(it)?.let { r -> shellOk(r) } ?: ctx.getString(R.string.daphne_mode_reason_root)
            }
            FreezeBackend.DHIZUKU, FreezeBackend.OWNER -> dpmSet(ctx, pkg, action, frozen)
            FreezeBackend.ISLAND ->
                if (IslandApi.set(ctx, pkg, action, frozen)) null else ctx.getString(R.string.daphne_mode_island_failed)
            FreezeBackend.PRIVAPP -> privapp(ctx, pkg, action, frozen)
        }

    /** Freezes [pkg] with [mode]. Returns the error on failure, null on success. */
    fun freeze(ctx: Context, pkg: String, mode: FreezeMode = mode(ctx)): String? {
        if (pkg == ctx.packageName) return null
        unavailableReason(ctx, mode)?.let { return it }
        return run(ctx, pkg, mode.backend, mode.action, true)
    }

    /**
     * Undoes whatever freeze the package is in, whichever mode set it: first with the current
     * mode's backend, then with every other backend that is available, until the package reads
     * back as unfrozen.
     */
    fun unfreeze(ctx: Context, pkg: String, mode: FreezeMode = mode(ctx)): String? {
        val start = query(ctx, pkg)
        if (start != null && !start.frozen) return null
        val order = buildList {
            if (mode.backend != FreezeBackend.IDLE) add(mode.backend)
            addAll(listOf(FreezeBackend.SHIZUKU, FreezeBackend.ROOT, FreezeBackend.OWNER, FreezeBackend.ISLAND, FreezeBackend.PRIVAPP))
        }.distinct()
        var lastError: String? = null
        for (b in order) {
            val probe = FreezeMode.entries.firstOrNull { it.backend == b } ?: continue
            if (unavailableReason(ctx, probe) != null) continue
            val state = query(ctx, pkg) ?: start
            if (state != null && !state.frozen) return null
            if (state == null) {
                // State unreadable (no service, package invisible to this app): undo everything.
                lastError = null
                run(ctx, pkg, b, FreezeAction.HIDE, false)?.let { lastError = it }
                run(ctx, pkg, b, FreezeAction.SUSPEND, false)?.let { lastError = it }
                if (b in setOf(FreezeBackend.SHIZUKU, FreezeBackend.ROOT, FreezeBackend.PRIVAPP))
                    run(ctx, pkg, b, FreezeAction.DISABLE, false)?.let { lastError = it }
                if (lastError == null) return null
                continue
            }
            if (state.hidden) run(ctx, pkg, b, FreezeAction.HIDE, false)?.let { lastError = it }
            if (state.suspended) run(ctx, pkg, b, FreezeAction.SUSPEND, false)?.let { lastError = it }
            if (state.disabled && b in setOf(FreezeBackend.SHIZUKU, FreezeBackend.ROOT, FreezeBackend.PRIVAPP))
                run(ctx, pkg, b, FreezeAction.DISABLE, false)?.let { lastError = it }
        }
        val end = query(ctx, pkg)
        return if ((end != null && !end.frozen) || (end == null && lastError == null)) null else (lastError ?: ctx.getString(R.string.daphne_unfreeze_failed))
    }

    fun launch(ctx: Context, app: FreezeApp): Boolean {
        if (app.frozen) unfreeze(ctx, app.packageName)
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }

    fun freezeAll(ctx: Context): Int = list(ctx).count { freeze(ctx, it) == null }
    fun unfreezeAll(ctx: Context): Int = list(ctx).count { unfreeze(ctx, it) == null }

    /** What the list item should look like the moment the user taps, before the command returns. */
    fun optimistic(app: FreezeApp, mode: FreezeMode, freeze: Boolean): FreezeApp =
        if (!freeze) app.copy(disabled = false, hidden = false, suspended = false)
        else when (mode.action) {
            FreezeAction.DISABLE -> app.copy(disabled = true, stopped = true)
            FreezeAction.HIDE -> app.copy(hidden = true, stopped = true)
            FreezeAction.SUSPEND -> app.copy(suspended = true, stopped = true)
            FreezeAction.STOP -> app.copy(stopped = true)
            FreezeAction.NONE -> app
        }

    @Suppress("unused")
    val islandPermissions = arrayOf(IslandApi.PERMISSION_FREEZE_PACKAGE, IslandApi.PERMISSION_SUSPEND_PACKAGE)
}
