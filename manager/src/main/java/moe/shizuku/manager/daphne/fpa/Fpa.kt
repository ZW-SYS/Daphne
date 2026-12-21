/*
 * Daphne – 模块 (rootless Xposed), the manager side of FPA.
 *
 * FPA is HiCore / QTool's rootless Xposed framework (GPL-3.0; source published by its author at
 * t.me/QToolCI/663, mirrored at https://github.com/armv7a/FPA). Daphne ships FPA's runtime
 * (loader stub, core, LSPlant/Pine hook cores, Xposed API wrappers 89/100/101/102) built from that
 * source, and FPA's patcher (fun.fpa.patcher.AppPatchHandler, apkzlib, AXML) as-is. This file is
 * Daphne's own manager logic in its place: which apps are patched, which modules are installed,
 * and the per-app module scope, written where the patched app reads it
 * (/sdcard/Android/media/<pkg>/<sha1(pkg + ".scope")>, FPA's format), so Daphne does not need to
 * stay in the background.
 */
package moe.shizuku.manager.daphne.fpa

import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import `fun`.fpa.FPAApp
import `fun`.fpa.patcher.SignConfig
import moe.shizuku.manager.daphne.Priv
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import java.util.zip.ZipFile

data class PatchedApp(
    val packageName: String,
    val label: String,
    val versionName: String,
    val hookCore: Int,
    val coreVer: Int,
    val bypassSign: Int,
    val dynamic: Boolean,
    val apkPath: String
) {
    val coreName get() = if (hookCore == 1) "Pine" else "LSPlant"
}

data class XposedModule(
    val packageName: String,
    val label: String,
    val versionName: String,
    val description: String,
    val apkPath: String,
    val apiLevels: List<Int>,
    val defaultApi: Int,
    val modern: Boolean
)

data class ScopeEntry(val enabled: Boolean, val api: Int)

object Fpa {
    private const val TAG = "DaphneFpa"
    const val BYPASS_NONE = 0
    const val BYPASS_SECCOMP = 1
    const val BYPASS_HOOK = 2
    const val BYPASS_MIX = 3

    @Volatile private var listening = false

    fun init(ctx: Context) {
        if (FPAApp.appContext == null) FPAApp.appContext = ctx.applicationContext ?: ctx
        if (!listening) {
            listening = true
            // Sticky: runs at once when the service is already up, and again after each restart.
            runCatching { rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderListener) }
        }
    }

    private fun userId() = android.os.Process.myUid() / 100000

    // ---------------------------------------------------------------- patched apps

    private fun readConfig(apk: String): JSONObject? = runCatching {
        ZipFile(apk).use { z ->
            val e = z.getEntry("fpa/config.json") ?: return@runCatching null
            JSONObject(z.getInputStream(e).bufferedReader().readText())
        }
    }.getOrNull()

    fun isPatchedApk(apk: String) = readConfig(apk) != null

    @Suppress("DEPRECATION")
    fun patchedApps(ctx: Context): List<PatchedApp> {
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0).mapNotNull { ai ->
            val src = ai.sourceDir ?: return@mapNotNull null
            val cfg = readConfig(src) ?: return@mapNotNull null
            val pi = runCatching { pm.getPackageInfo(ai.packageName, 0) }.getOrNull()
            PatchedApp(
                packageName = ai.packageName,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.packageName),
                versionName = pi?.versionName.orEmpty(),
                hookCore = cfg.optInt("hook_core"),
                coreVer = cfg.optInt("ver"),
                bypassSign = cfg.optInt("bypass_sign_type"),
                dynamic = cfg.optBoolean("dynamic_mode"),
                apkPath = src
            )
        }.sortedBy { it.label.lowercase() }
    }

    /** The patch options an already patched APK was made with, to start a repatch from them. */
    fun configOf(apk: String): JSONObject? = readConfig(apk)

    // ---------------------------------------------------------------- modules

    @Suppress("DEPRECATION")
    fun modules(ctx: Context): List<XposedModule> {
        val pm = ctx.packageManager
        return pm.getInstalledPackages(PackageManager.GET_META_DATA).mapNotNull { pi -> moduleOf(ctx, pi) }
            .sortedBy { it.label.lowercase() }
    }

    @Suppress("DEPRECATION")
    fun module(ctx: Context, pkg: String): XposedModule? = runCatching {
        moduleOf(ctx, ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_META_DATA))
    }.getOrNull()

    /** Same detection as FPA's AppHelper.checkIsXposedModule. */
    private fun moduleOf(ctx: Context, pi: PackageInfo): XposedModule? {
        val ai = pi.applicationInfo ?: return null
        val apk = ai.sourceDir ?: return null
        val pm = ctx.packageManager
        var modernMin = 0
        var modernTarget = 0
        var modern = false
        var desc: String? = null
        runCatching {
            ZipFile(apk).use { z ->
                z.getEntry("META-INF/xposed/module.prop")?.let { e ->
                    val p = Properties(); z.getInputStream(e).use { p.load(it) }
                    modernMin = p.getProperty("minApiVersion")?.trim()?.toIntOrNull() ?: 0
                    modernTarget = p.getProperty("targetApiVersion")?.trim()?.toIntOrNull() ?: 0
                    if (modernTarget > 0 && (modernMin < 100 || modernMin > modernTarget)) modernMin = modernTarget
                    modern = true
                }
                if (modern && desc == null) {
                    // libxposed modules describe themselves with the app's description.
                    desc = runCatching { ai.loadDescription(pm)?.toString() }.getOrNull()
                }
            }
        }
        val legacy = ai.metaData?.let { md ->
            val v = md.get("xposedminversion")
            when (v) { is Int -> v; is String -> v.trim().toIntOrNull() ?: 0; else -> 0 }
        } ?: 0
        if (!modern && legacy == 0) return null
        if (legacy > 0) {
            desc = ai.metaData?.let { md ->
                val raw = md.get("xposeddescription")
                when (raw) {
                    is String -> raw
                    is Int -> runCatching { pm.getResourcesForApplication(ai).getString(raw) }.getOrNull()
                    else -> runCatching {
                        val res = md.getInt("xposeddescription")
                        if (res != 0) pm.getResourcesForApplication(ai).getString(res) else null
                    }.getOrNull()
                }
            } ?: desc
        }
        val levels = LinkedHashSet<Int>()
        if (legacy > 0) levels.add(legacy)
        if (modernTarget >= 100) {
            val first = if (modernMin >= 100) modernMin else modernTarget
            for (v in first..modernTarget) levels.add(v)
        } else if (modernMin >= 100) levels.add(modernMin)
        val list = levels.toList()
        val def = when {
            list.isEmpty() -> if (legacy > 0) legacy else modernMin
            modernTarget > 0 && modernTarget in list -> modernTarget
            modernMin > 0 && modernMin in list -> modernMin
            legacy > 0 && legacy in list -> legacy
            else -> list.last()
        }
        return XposedModule(
            packageName = pi.packageName,
            label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(pi.packageName),
            versionName = pi.versionName.orEmpty(),
            description = desc.orEmpty(),
            apkPath = apk,
            apiLevels = list,
            defaultApi = def,
            modern = modern
        )
    }

    // ---------------------------------------------------------------- scope

    private fun scopePrefs(ctx: Context) = ctx.getSharedPreferences("daphne_fpa_scope", Context.MODE_PRIVATE)

    /** Module package -> (enabled, api) for one patched app, as Daphne remembers it. */
    fun scope(ctx: Context, target: String): Map<String, ScopeEntry> {
        val raw = scopePrefs(ctx).getString(target, null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { k ->
                val e = o.getJSONObject(k); ScopeEntry(e.optBoolean("enabled"), e.optInt("api"))
            }
        }.getOrDefault(emptyMap())
    }

    internal fun saveScope(ctx: Context, target: String, map: Map<String, ScopeEntry>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, JSONObject().put("enabled", v.enabled).put("api", v.api)) }
        scopePrefs(ctx).edit().putString(target, o.toString()).apply()
    }

    fun scopeFileName(target: String): String =
        MessageDigest.getInstance("SHA-1").digest("$target.scope".toByteArray()).joinToString("") { "%02x".format(it) }

    fun scopeFilePath(target: String) =
        "/storage/emulated/${userId()}/Android/media/$target/${scopeFileName(target)}"

    /** The file FPA's core reads: {"scopes":[{packageName, apkPath, globalEnable, useApiLevel}]}. */
    private fun scopeJson(ctx: Context, target: String): String {
        val arr = JSONArray()
        scope(ctx, target).forEach { (pkg, e) ->
            if (!e.enabled) return@forEach
            val m = module(ctx, pkg) ?: return@forEach
            val api = if (e.api > 0) e.api else m.defaultApi
            arr.put(JSONObject().put("packageName", pkg).put("apkPath", m.apkPath).put("globalEnable", true).put("useApiLevel", api))
        }
        return JSONObject().put("scopes", arr).toString()
    }

    /**
     * Writes the scope file of [target]. Through Daphne's service (shell or root may write every
     * app's Android/media directory, and the target app may read its own), so Daphne needs no
     * all-files access; directly when Daphne happens to have that access. When neither works the
     * change stays in Daphne's prefs, the target is remembered as pending and written as soon as
     * the service is back ([flushPending]). Returns null when the file was written, otherwise a
     * message for the user.
     */
    fun syncScopeFile(ctx: Context, target: String): String? {
        val json = scopeJson(ctx, target)
        val path = scopeFilePath(target)
        val dir = path.substringBeforeLast('/')
        if (Priv.available()) {
            val b64 = Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)
            val r = Priv.exec("mkdir -p ${Priv.q(dir)} && echo ${Priv.q(b64)} | base64 -d > ${Priv.q(path)} && chmod 0664 ${Priv.q(path)}")
            if (r != null && r.first == 0) { setPending(ctx, target, false); return null }
            Log.w(TAG, "scope via service failed: ${r?.second}")
        }
        val direct = runCatching { File(dir).mkdirs(); File(path).writeText(json); true }.getOrDefault(false)
        if (direct) { setPending(ctx, target, false); return null }
        setPending(ctx, target, true)
        return ctx.getString(moe.shizuku.manager.R.string.daphne_fpa_scope_pending)
    }

    private fun pendingPrefs(ctx: Context) = ctx.getSharedPreferences("daphne_fpa", Context.MODE_PRIVATE)

    @Synchronized
    private fun setPending(ctx: Context, target: String, pending: Boolean) {
        val cur = pendingPrefs(ctx).getStringSet("pending_scope", emptySet()).orEmpty().toMutableSet()
        if (if (pending) cur.add(target) else cur.remove(target)) pendingPrefs(ctx).edit().putStringSet("pending_scope", cur).apply()
    }

    /** Writes every scope that could not be written while Daphne's service was down. */
    fun flushPending(ctx: Context) {
        if (!Priv.available()) return
        pendingPrefs(ctx).getStringSet("pending_scope", emptySet()).orEmpty().toList().forEach { runCatching { syncScopeFile(ctx, it) } }
    }

    private val binderListener = rikka.shizuku.Shizuku.OnBinderReceivedListener {
        FPAApp.appContext?.let { c -> Thread({ flushPending(c); XposedServicePush.onServiceAvailable(c) }, "daphne-fpa-flush").start() }
    }

    /**
     * The scope file as it is on disk, read through the service: the original FPA app (or a
     * module asking for scope) may have written it. Module package -> api level.
     */
    fun readScopeFile(target: String): Map<String, Int>? {
        val raw = (if (Priv.available()) Priv.out("cat ${Priv.q(scopeFilePath(target))}") else null)
            ?: runCatching { File(scopeFilePath(target)).readText() }.getOrNull()
            ?: return null
        return runCatching {
            val t = raw.trim()
            val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("scopes") ?: JSONArray()
            val out = LinkedHashMap<String, Int>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val pkg = o.optString("packageName").ifEmpty { o.optString("pkg") }
                if (pkg.isEmpty()) continue
                if (o.has("globalEnable") && !o.optBoolean("globalEnable", true)) continue
                out[pkg] = o.optInt("useApiLevel", 0)
            }
            out
        }.getOrNull()
    }

    /**
     * Daphne has nothing for [target] yet but a scope file exists (a patch made by FPA itself, or
     * Daphne's prefs were cleared): take the file over, so switching from FPA keeps the scopes.
     */
    fun importScopeIfUnknown(ctx: Context, target: String): Boolean {
        if (scopePrefs(ctx).contains(target)) return false
        val file = readScopeFile(target) ?: return false
        if (file.isEmpty()) return false
        saveScope(ctx, target, file.mapValues { ScopeEntry(true, it.value) })
        return true
    }

    /** Targets on which [module] is enabled (for the module's own IXposedService.getScope). */
    fun targetsOf(ctx: Context, module: String): List<String> =
        scopePrefs(ctx).all.keys.filter { scope(ctx, it)[module]?.enabled == true }

    fun setScope(ctx: Context, target: String, module: String, entry: ScopeEntry): String? {
        val m = scope(ctx, target).toMutableMap()
        m[module] = entry
        saveScope(ctx, target, m)
        return syncScopeFile(ctx, target)
    }

    // ---------------------------------------------------------------- signing keys

    private fun keysDir(ctx: Context) = File(ctx.filesDir, "fpa_keys").apply { mkdirs() }
    private fun keysFile(ctx: Context) = File(keysDir(ctx), "keys.json")

    data class KeyRef(val id: String, val config: SignConfig, val builtIn: Boolean)

    fun signingKeys(ctx: Context): List<KeyRef> {
        val list = mutableListOf<KeyRef>()
        list += KeyRef("fpa", SignConfig().apply {
            name = "FPAAppSign"; path = "asset://target-signing/public-test.p12"
            alias = "fpa-target-test"; key = "public-test"; aliasKey = "public-test"
        }, true)
        list += KeyRef("lspatch", SignConfig().apply {
            name = "LSPatchSign"; path = "asset://target-signing/lspatch.bks"
            alias = "key0"; key = "123456"; aliasKey = "123456"
        }, true)
        runCatching {
            val o = JSONObject(keysFile(ctx).readText())
            o.keys().forEach { id ->
                val e = o.getJSONObject(id)
                list += KeyRef(id, SignConfig().apply {
                    name = e.getString("name"); path = e.getString("path"); key = e.getString("key")
                    alias = e.getString("alias"); aliasKey = e.getString("aliasKey"); p_custom_id = id
                }, false)
            }
        }
        return list
    }

    /** Imports a keystore (JKS / PKCS12 / BKS); throws with the reason when it cannot be opened. */
    fun importKey(ctx: Context, bytes: ByteArray, name: String, storePass: String, alias: String, keyPass: String) {
        val cfg = SignConfig().apply { this.name = name; key = storePass; this.alias = alias; aliasKey = keyPass.ifEmpty { storePass } }
        `fun`.fpa.patcher.SigningKeys.load(bytes, cfg)
        val id = UUID.randomUUID().toString()
        val f = File(keysDir(ctx), id); f.writeBytes(bytes)
        val o = runCatching { JSONObject(keysFile(ctx).readText()) }.getOrDefault(JSONObject())
        o.put(id, JSONObject().put("name", name).put("path", f.absolutePath).put("key", cfg.key).put("alias", alias).put("aliasKey", cfg.aliasKey))
        keysFile(ctx).writeText(o.toString())
    }

    fun deleteKey(ctx: Context, id: String) {
        val o = runCatching { JSONObject(keysFile(ctx).readText()) }.getOrDefault(JSONObject())
        o.remove(id); keysFile(ctx).writeText(o.toString())
        File(keysDir(ctx), id).delete()
    }

    fun defaultKeyId(ctx: Context) = ctx.getSharedPreferences("daphne_fpa", 0).getString("key", "fpa") ?: "fpa"
    fun setDefaultKeyId(ctx: Context, id: String) = ctx.getSharedPreferences("daphne_fpa", 0).edit().putString("key", id).apply()

    // ---------------------------------------------------------------- output / install

    /** Copies [file] to Download/FPA/[name] (FPA's own output folder); returns the shown path, or throws. */
    fun copyToDownload(ctx: Context, file: File, name: String): String {
        val rel = Environment.DIRECTORY_DOWNLOADS + "/FPA"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, rel)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri: Uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore refused $name")
            ctx.contentResolver.openOutputStream(uri)!!.use { out -> FileInputStream(file).use { it.copyTo(out) } }
            values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FPA").apply { mkdirs() }
            FileOutputStream(File(dir, name)).use { out -> FileInputStream(file).use { it.copyTo(out) } }
        }
        return "Download/FPA/$name"
    }

    sealed class InstallResult {
        object Ok : InstallResult()
        object SignatureMismatch : InstallResult()
        data class Failed(val message: String) : InstallResult()
        object NoService : InstallResult()
    }

    /**
     * Silent install through Daphne's privileged service. The APKs are staged in Daphne's own
     * Android/media directory, which the shell can read (it cannot read Daphne's private cache).
     */
    fun installPrivileged(ctx: Context, apks: List<File>): InstallResult {
        if (!Priv.available()) return InstallResult.NoService
        val stage = File(ctx.externalMediaDirs.firstOrNull() ?: return InstallResult.NoService, "fpa-install")
        stage.deleteRecursively(); stage.mkdirs()
        val staged = apks.mapIndexed { i, f -> File(stage, if (i == 0) "base.apk" else "split_$i.apk").also { f.copyTo(it, true) } }
        val total = staged.sumOf { it.length() }
        try {
            val create = Priv.exec("pm install-create -r -d -t --user current -S $total") ?: return InstallResult.NoService
            val sid = Regex("\\[(\\d+)]").find(create.second)?.groupValues?.get(1)
                ?: return InstallResult.Failed(create.second)
            for (f in staged) {
                val w = Priv.exec("pm install-write -S ${f.length()} $sid ${Priv.q(f.name)} ${Priv.q(f.absolutePath)}", 120)
                if (w == null || w.first != 0) {
                    Priv.exec("pm install-abandon $sid")
                    return InstallResult.Failed(w?.second ?: "install-write failed")
                }
            }
            val c = Priv.exec("pm install-commit $sid", 180) ?: return InstallResult.Failed("install-commit failed")
            return when {
                c.second.contains("Success") -> InstallResult.Ok
                c.second.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || c.second.contains("signatures do not match", true) ->
                    InstallResult.SignatureMismatch
                else -> InstallResult.Failed(c.second)
            }
        } finally {
            stage.deleteRecursively()
        }
    }

    /** Stops [pkg] so the next start loads the changed scope (modules are loaded at app start). */
    fun forceStop(pkg: String): Boolean = Priv.ok("am force-stop ${Priv.q(pkg)}")

    /** Users of the device (id to name), through the service. */
    fun users(): List<Pair<Int, String>> {
        val out = Priv.out("pm list users") ?: return emptyList()
        return Regex("UserInfo\\{(\\d+):([^:}]*)").findAll(out).map { it.groupValues[1].toInt() to it.groupValues[2] }.toList()
    }

    /** FPA's 用户管理: makes an installed (patched) app available to another user / clone space. */
    fun installForUser(pkg: String, userId: Int): String? {
        val r = Priv.exec("pm install-existing --user $userId ${Priv.q(pkg)}") ?: return "no service"
        return if (r.first == 0 && !r.second.contains("Failure", true)) null else r.second
    }

    /** dexopt like FPA (verify), so a freshly patched app does not start on stale compiled code. */
    fun dexopt(pkg: String): Boolean = Priv.ok("cmd package compile -m verify -f ${Priv.q(pkg)}")

    fun uninstallPrivileged(pkg: String): Boolean =
        Priv.exec("pm uninstall --user current ${Priv.q(pkg)}")?.second?.contains("Success") == true

    fun isInstalled(ctx: Context, pkg: String) =
        runCatching { ctx.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    fun appLabel(ctx: Context, ai: ApplicationInfo) =
        runCatching { ai.loadLabel(ctx.packageManager).toString() }.getOrDefault(ai.packageName)
}
