/*
 * Daphne – 冻结 (app freezer). A port of the core of Hail (aistra0528/Hail, GPL-3.0) onto Daphne's
 * own privileged service: no separate Shizuku/Dhizuku connection is needed, the commands run in
 * the same shell/root process every client uses.
 */
package moe.shizuku.manager.daphne.freeze

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.utils.ShizukuSystemApis

/** How an app is frozen, as in Hail's working modes. */
enum class FreezeMode(val key: String) {
    /** `pm disable-user` – the app disappears from the launcher, data kept. Most compatible. */
    DISABLE("disable"),
    /** `pm hide` – the app looks uninstalled to everything but its data. */
    HIDE("hide"),
    /** `pm suspend` – greyed-out icon, cannot be opened, notifications hidden. */
    SUSPEND("suspend");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DISABLE
    }
}

data class FreezeApp(
    val packageName: String,
    val label: String,
    val system: Boolean,
    val disabled: Boolean,
    val hidden: Boolean,
    val suspended: Boolean,
    val info: ApplicationInfo
) {
    val frozen get() = disabled || hidden || suspended
}

object Freezer {
    private const val PREFS = "daphne_freezer"
    private const val KEY_LIST = "list"
    private const val KEY_MODE = "mode"

    private const val MATCH_UNINSTALLED_PACKAGES = 0x00002000
    private const val MATCH_DISABLED_COMPONENTS = 0x00000200
    private const val PRIVATE_FLAG_HIDDEN = 1
    private const val FLAG_SUSPENDED = 1 shl 30

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(ctx: Context) = FreezeMode.of(prefs(ctx).getString(KEY_MODE, null))
    fun setMode(ctx: Context, m: FreezeMode) = prefs(ctx).edit().putString(KEY_MODE, m.key).apply()

    /** The user's "冻结列表" – the apps one tap freezes or unfreezes together. */
    fun list(ctx: Context): Set<String> = prefs(ctx).getStringSet(KEY_LIST, emptySet()).orEmpty()
    fun setInList(ctx: Context, pkg: String, inList: Boolean) {
        val s = list(ctx).toMutableSet()
        if (inList) s.add(pkg) else s.remove(pkg)
        prefs(ctx).edit().putStringSet(KEY_LIST, s).apply()
    }

    private fun isHidden(ai: ApplicationInfo): Boolean = runCatching {
        val f = ApplicationInfo::class.java.getDeclaredField("privateFlags")
        f.isAccessible = true
        (f.getInt(ai) and PRIVATE_FLAG_HIDDEN) != 0
    }.getOrDefault(false)

    /** Every app of the current user, hidden ones included (read through the privileged service when it runs). */
    fun load(ctx: Context): List<FreezeApp> {
        val pm = ctx.packageManager
        val userId = android.os.Process.myUid() / 100000
        val flags = (MATCH_UNINSTALLED_PACKAGES or MATCH_DISABLED_COMPONENTS).toLong()
        val viaService: List<PackageInfo>? = if (Priv.available()) {
            runCatching { ShizukuSystemApis.getInstalledPackages(flags, userId) }.getOrNull()?.takeIf { it.isNotEmpty() }
        } else null
        val pkgs: List<PackageInfo> = viaService ?: runCatching {
            @Suppress("DEPRECATION") pm.getInstalledPackages(flags.toInt())
        }.getOrDefault(emptyList())
        return pkgs.mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            if (pi.packageName == ctx.packageName) return@mapNotNull null
            // A package that is truly uninstalled for this user but kept data is not ours to show.
            if ((ai.flags and ApplicationInfo.FLAG_INSTALLED) == 0) return@mapNotNull null
            val label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(pi.packageName)
            FreezeApp(
                packageName = pi.packageName,
                label = label,
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                disabled = !ai.enabled,
                hidden = isHidden(ai),
                suspended = (ai.flags and FLAG_SUSPENDED) != 0,
                info = ai
            )
        }.sortedWith(compareBy({ !it.frozen }, { it.label.lowercase() }))
    }

    private fun user(): Int = android.os.Process.myUid() / 100000

    /** Freezes [pkg] with [mode]. Returns the command output on failure, null on success. */
    fun freeze(pkg: String, mode: FreezeMode): String? {
        val q = Priv.q(pkg)
        val cmd = when (mode) {
            FreezeMode.DISABLE -> "pm disable-user --user ${user()} $q"
            FreezeMode.HIDE -> "pm hide --user ${user()} $q"
            FreezeMode.SUSPEND -> "pm suspend --user ${user()} $q"
        }
        val r = Priv.exec("am force-stop --user ${user()} $q; $cmd") ?: return "service not running"
        return if (r.first == 0 && !r.second.contains("Error", true) && !r.second.contains("Exception")) null else r.second
    }

    /** Undoes every kind of freeze, whichever was used. */
    fun unfreeze(pkg: String): String? {
        val q = Priv.q(pkg)
        val u = user()
        val r = Priv.exec("pm unhide --user $u $q; pm unsuspend --user $u $q; pm enable --user $u $q") ?: return "service not running"
        return if (r.first == 0) null else r.second
    }

    fun launch(ctx: Context, app: FreezeApp): Boolean {
        if (app.frozen) unfreeze(app.packageName)
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }

    fun freezeAll(ctx: Context): Int = list(ctx).count { freeze(it, mode(ctx)) == null }
    fun unfreezeAll(ctx: Context): Int = list(ctx).count { unfreeze(it) == null }

    @Suppress("unused")
    fun isInstalled(pm: PackageManager, pkg: String) =
        runCatching { pm.getApplicationInfo(pkg, MATCH_UNINSTALLED_PACKAGES); true }.getOrDefault(false)
}
