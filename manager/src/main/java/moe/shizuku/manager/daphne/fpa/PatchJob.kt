package moe.shizuku.manager.daphne.fpa

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import `fun`.fpa.patcher.AppPatchHandler
import `fun`.fpa.patcher.PatchConfig
import `fun`.fpa.patcher.SignConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.io.Writer
import java.util.zip.ZipFile

/** What to patch: the APKs, copied into Daphne's cache so the patch never depends on the originals. */
data class PatchSource(
    val packageName: String,
    val label: String,
    val versionName: String,
    val base: File,
    val splits: List<File>,
    /** Options read from an APK that was already patched by FPA/Daphne, to start a repatch from. */
    val previous: org.json.JSONObject?
)

data class PatchOptions(
    val bypass: Int = Fpa.BYPASS_SECCOMP,
    val hookCore: Int = PatchConfig.HOOK_CORE_LSPLANT,
    val key: SignConfig,
    val officialApk: File? = null,
    val dynamic: Boolean = false
)

enum class StageStatus { PENDING, RUNNING, DONE, FAILED }

class PatchJob(private val ctx: Context, val source: PatchSource, val options: PatchOptions) {
    val stages = mutableStateListOf(
        StageStatus.PENDING, StageStatus.PENDING, StageStatus.PENDING, StageStatus.PENDING, StageStatus.PENDING
    )
    val details = mutableStateListOf("", "", "", "", "")
    val log = mutableStateOf("")
    val finished = mutableStateOf(false)
    val success = mutableStateOf(false)
    var output: File? = null; private set
    var outputSplits: List<File> = emptyList(); private set
    val hasSplits get() = source.splits.isNotEmpty()

    fun run() {
        val buf = StringWriter()
        val writer = object : Writer() {
            override fun write(cbuf: CharArray, off: Int, len: Int) { buf.write(cbuf, off, len); log.value = buf.toString() }
            override fun flush() {}
            override fun close() {}
        }
        val out = File(ctx.cacheDir, "fpa-out").apply { deleteRecursively(); mkdirs() }
        val target = File(out, "${source.packageName}_patched.apk")
        val cfg = PatchConfig().apply {
            sourceApkPath = source.base.absolutePath
            splitApkPaths = source.splits.map { it.absolutePath }.ifEmpty { null }
            targetApkPath = target.absolutePath
            signaturePath = options.key
            hook_core = options.hookCore
            bypass_sign_type = options.bypass
            useDynamicLoader = options.dynamic
            extra_app_apk_path = options.officialApk?.absolutePath
            inject_file_provider = false
            patch_version_code = runCatching {
                ctx.packageManager.getPackageArchiveInfo(source.base.absolutePath, 0)?.longVersionCode ?: 1L
            }.getOrDefault(1L)
        }
        val handler = AppPatchHandler(cfg, PrintWriter(writer, true)) { stage, status, detail ->
            val i = stage - 1
            if (i in stages.indices) {
                stages[i] = when (status) {
                    AppPatchHandler.STAGE_STATUS_RUNNING -> StageStatus.RUNNING
                    AppPatchHandler.STAGE_STATUS_SUCCESS -> StageStatus.DONE
                    AppPatchHandler.STAGE_STATUS_FAILED -> StageStatus.FAILED
                    else -> StageStatus.PENDING
                }
                details[i] = detail.orEmpty()
            }
        }
        val ok = runCatching { handler.startPatch() }.getOrElse { buf.write("\n$it"); log.value = buf.toString(); false }
        if (ok) {
            output = target
            outputSplits = cfg.splitApkPaths.orEmpty().map { File(it) }
        }
        success.value = ok
        finished.value = true
    }

    /** FPA's output name: Download/FPA/FPA_Patch_<app>_<version>.apk. */
    fun outputName(): String {
        val safe = source.label.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        val ver = source.versionName.replace(Regex("[^0-9A-Za-z._-]"), "")
        return "FPA_Patch_${safe}_$ver.apk"
    }

    companion object {
        @Volatile var current: PatchJob? = null

        private fun cacheDir(ctx: Context) = File(ctx.cacheDir, "fpa-src").apply { mkdirs() }

        /** A new source replaces the last one; nothing earlier is still needed unless a job runs. */
        private fun clearOld(ctx: Context) {
            if (current?.finished?.value == false) return
            current = null
            moe.shizuku.manager.daphne.CacheJanitor.clean(ctx)
        }

        /** Copies an installed app's base + split APKs into Daphne's cache. */
        fun fromInstalled(ctx: Context, pkg: String): PatchSource {
            clearOld(ctx)
            val pm = ctx.packageManager
            val pi = pm.getPackageInfo(pkg, 0)
            val ai = pi.applicationInfo!!
            val dir = File(cacheDir(ctx), pkg).apply { deleteRecursively(); mkdirs() }
            val base = File(dir, "base.apk").also { File(ai.sourceDir).copyTo(it, true) }
            val splits = ai.splitSourceDirs.orEmpty().mapIndexed { i, p -> File(dir, "split_$i.apk").also { File(p).copyTo(it, true) } }
            return PatchSource(pkg, ai.loadLabel(pm).toString(), pi.versionName.orEmpty(), base, splits, Fpa.configOf(base.absolutePath))
        }

        /** Copies an .apk (or .apks / .xapk: a zip of base.apk + splits) picked from storage. */
        fun fromUri(ctx: Context, uri: Uri): PatchSource {
            clearOld(ctx)
            val dir = File(cacheDir(ctx), "picked").apply { deleteRecursively(); mkdirs() }
            val raw = File(dir, "picked.bin")
            ctx.contentResolver.openInputStream(uri)!!.use { input -> raw.outputStream().use { input.copyTo(it) } }
            var base = raw
            val splits = mutableListOf<File>()
            val isBundle = runCatching {
                ZipFile(raw).use { z -> z.getEntry("AndroidManifest.xml") == null && z.entries().asSequence().any { it.name.endsWith(".apk") } }
            }.getOrDefault(false)
            if (isBundle) {
                ZipFile(raw).use { z ->
                    z.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".apk") }.forEach { e ->
                        val f = File(dir, e.name.substringAfterLast('/'))
                        z.getInputStream(e).use { input -> f.outputStream().use { input.copyTo(it) } }
                        if (f.name == "base.apk") base = f else splits += f
                    }
                }
                if (base == raw) error("no base.apk in the bundle")
            } else {
                base = File(dir, "base.apk"); raw.renameTo(base)
            }
            val pm = ctx.packageManager
            val info = pm.getPackageArchiveInfo(base.absolutePath, 0) ?: error("not an APK")
            info.applicationInfo?.let { it.sourceDir = base.absolutePath; it.publicSourceDir = base.absolutePath }
            val label = info.applicationInfo?.loadLabel(pm)?.toString() ?: info.packageName
            return PatchSource(info.packageName, label, info.versionName.orEmpty(), base, splits, Fpa.configOf(base.absolutePath))
        }

        /** The 预置官方 APK, copied into the cache. */
        fun officialFromUri(ctx: Context, uri: Uri): File {
            val f = File(cacheDir(ctx), "official.apk")
            ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
            ctx.packageManager.getPackageArchiveInfo(f.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES) ?: error("not an APK")
            return f
        }
    }
}
