package moe.shizuku.manager.daphne

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Daphne 1.0.4: FPA work files used to stay in the cache for good. Every patch copied the
 * target app's base + split APKs (fpa-src/<pkg>), wrote the patched APK (fpa-out), signed splits
 * (split_cache) and, for already-patched apps, an extracted original (<random>.apk). Patching a
 * few big apps (抖音, 快手 …) left hundreds of MB behind. The finished APK is already saved to
 * Download/FPA, so these copies are only needed while the 进度 screen is open.
 */
object CacheJanitor {
    private const val TAG = "DaphneCache"
    private val DIRS = listOf("fpa-src", "fpa-out", "split_cache", "patcher")

    /** Deletes FPA/inspect work files. Call only when no patch job is running or shown. */
    fun clean(ctx: Context): Long {
        val root = ctx.cacheDir ?: return 0
        var freed = 0L
        fun del(f: File) {
            val size = f.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            if (f.deleteRecursively()) freed += size
        }
        DIRS.map { File(root, it) }.filter { it.exists() }.forEach(::del)
        // Loose APKs: FPA's extracted originals, PackageInspect copies, downloaded updates.
        root.listFiles { f -> f.isFile && (f.name.endsWith(".apk") || f.name.endsWith(".apks") || f.name.endsWith(".xapk")) }
            ?.forEach(::del)
        ctx.externalCacheDir?.listFiles()?.forEach(::del)
        if (freed > 0) Log.i(TAG, "freed ${freed / 1024 / 1024} MB")
        return freed
    }

    fun size(ctx: Context): Long =
        listOfNotNull(ctx.cacheDir, ctx.externalCacheDir).sumOf { d -> d.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }
}
