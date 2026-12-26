package moe.shizuku.manager.daphne.root

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.utils.newShellProcess
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/**
 * Daphne 1.0.4: 实时 Magisk (live Magisk). Runs the official Magisk binaries without patching boot,
 * following topjohnwu/Magisk scripts/avd_setup.sh (GPL-3.0) — see assets/daphne_live_magisk.sh.
 * For phones whose built-in root can start Daphne as root but cannot install Magisk.
 * Nothing here is bundled: the user picks an official Magisk APK or Daphne downloads the latest
 * release from github.com/topjohnwu/Magisk after asking. NOT tested on a real device.
 */
object LiveMagisk {
    const val W = "/data/local/tmp/daphne-magisk"
    private const val TAG = "DaphneLiveMagisk"
    private const val PREFS = "daphne_live_magisk"
    private const val MAGISK_PKG = "com.topjohnwu.magisk"
    private const val RELEASES = "https://api.github.com/repos/topjohnwu/Magisk/releases/latest"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun autoStart(ctx: Context) = prefs(ctx).getBoolean("autostart", false)
    fun setAutoStart(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("autostart", on).apply() }

    data class Detection(val facts: Map<String, String>) {
        val uid get() = facts["uid"]?.toIntOrNull() ?: -1
        val isRoot get() = uid == 0
        val globalNs get() = facts["ns1"]?.let { it.isNotEmpty() && it == facts["nsself"] }
        val selinux get() = facts["selinux"].orEmpty()
        val context get() = facts["context"].orEmpty()
        val linker get() = facts.containsKey("linker") || facts.containsKey("linker64")
        val abi get() = facts["abi"].orEmpty()
        val magiskd get() = facts.containsKey("magiskd")
        val live get() = facts["live"]
        val staged get() = facts.containsKey("staged")
        val version get() = facts["version"]
        /** "ok" / "fail" after a policy test, null when never tested. */
        val policy get() = facts["policy"]
        val loadWritable get() = facts.containsKey("loadw")
    }

    private fun script(ctx: Context): String = ctx.assets.open("daphne_live_magisk.sh").use { it.readBytes() }.decodeToString()

    /** Runs the bundled script with [arg] through Daphne's service, without staging anything. */
    private fun runInline(ctx: Context, arg: String, timeout: Long = 30): Pair<Int, String>? {
        val b64 = Base64.encodeToString(script(ctx).toByteArray(), Base64.NO_WRAP)
        return Priv.exec("echo $b64 | base64 -d > /data/local/tmp/.daphne_live_detect.sh && sh /data/local/tmp/.daphne_live_detect.sh $arg; r=\$?; rm -f /data/local/tmp/.daphne_live_detect.sh; exit \$r", timeout)
    }

    fun detect(ctx: Context): Detection? {
        val out = runInline(ctx, "detect")?.second ?: return null
        val map = out.lineSequence().mapNotNull { l ->
            val i = l.indexOf('='); if (i <= 0) null else l.substring(0, i).trim() to l.substring(i + 1).trim()
        }.toMap()
        if (!map.containsKey("uid")) return null
        return Detection(map)
    }

    data class ApkInfo(val file: File, val version: String, val versionCode: Long, val files: List<String>)

    private val abi32 = mapOf("arm64-v8a" to "armeabi-v7a", "x86_64" to "x86")

    /** Checks that [apk] is a Magisk APK with binaries for this phone's ABI. */
    fun inspect(ctx: Context, apk: File): ApkInfo {
        @Suppress("DEPRECATION")
        val pi = ctx.packageManager.getPackageArchiveInfo(apk.path, 0)
            ?: error("不是有效的 APK / not an APK")
        if (pi.packageName != MAGISK_PKG) error("这不是 Magisk 官方 APK（包名 ${pi.packageName}）/ not the Magisk app")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val names = ZipFile(apk).use { z -> z.entries().asSequence().map { it.name }.toList() }
        val prefix = "lib/$abi/"
        val libs = names.filter { it.startsWith(prefix) && it.endsWith(".so") }.map { it.removePrefix(prefix).removePrefix("lib").removeSuffix(".so") }
        for (need in listOf("magisk", "magiskpolicy", "magiskinit", "magiskboot", "busybox")) {
            if (need !in libs) error("APK 缺少 $abi 的 $need（Magisk 版本太旧？）/ missing $need for $abi")
        }
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        return ApkInfo(apk, pi.versionName ?: "?", code, libs)
    }

    /** Copies a picked APK into Daphne's files. */
    fun importApk(ctx: Context, uri: Uri): File {
        val dir = File(ctx.filesDir, "livemagisk").apply { mkdirs() }
        val dst = File(dir, "magisk.apk")
        ctx.contentResolver.openInputStream(uri)!!.use { input -> dst.outputStream().use { input.copyTo(it) } }
        return dst
    }

    data class Release(val tag: String, val name: String, val url: String, val size: Long)

    /** Latest official release on GitHub (asset ending in .apk). */
    fun latestRelease(): Release {
        val c = URL(RELEASES).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.connectTimeout = 15000; c.readTimeout = 20000
        val json = JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val n = a.getString("name")
            if (n.endsWith(".apk") && n.startsWith("Magisk")) {
                return Release(json.getString("tag_name"), n, a.getString("browser_download_url"), a.optLong("size"))
            }
        }
        error("最新 Release 里没有 Magisk APK / no APK in the latest release")
    }

    fun download(ctx: Context, release: Release, progress: (Float) -> Unit): File {
        val dir = File(ctx.filesDir, "livemagisk").apply { mkdirs() }
        val tmp = File(dir, "download.part")
        var url = URL(release.url)
        var c: HttpURLConnection
        var hops = 0
        while (true) {
            c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            val code = c.responseCode
            if (code in 300..399 && hops++ < 5) { url = URL(url, c.getHeaderField("Location")); c.disconnect(); continue }
            if (code != 200) error("HTTP $code")
            break
        }
        val total = c.contentLengthLong.takeIf { it > 0 } ?: release.size
        c.inputStream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
        val dst = File(dir, "magisk.apk"); dst.delete(); tmp.renameTo(dst)
        return dst
    }

    private fun push(bytes: ByteArray, dest: String, mode: String): Boolean {
        val p = newShellProcess("mkdir -p $W && cat > $dest && chmod $mode $dest") ?: return false
        return runCatching { p.outputStream.use { it.write(bytes) }; p.waitFor() == 0 }.getOrDefault(false)
    }

    /** Extracts the binaries and scripts exactly like Magisk's build.py push_files and stages them in [W]. */
    fun stage(ctx: Context, info: ApkInfo): String? {
        if (!Priv.available()) return "Daphne 服务未运行 / service not running"
        Priv.exec("rm -rf $W && mkdir -p $W && chmod 700 $W")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        ZipFile(info.file).use { z ->
            for (e in z.entries().asSequence().toList()) {
                val n = e.name
                if (n.startsWith("lib/$abi/") && n.endsWith(".so")) {
                    val base = n.substringAfterLast('/').removePrefix("lib").removeSuffix(".so")
                    if (!push(z.getInputStream(e).use { it.readBytes() }, "$W/$base", "755")) return "复制 $base 失败 / copy failed"
                }
            }
            abi32[abi]?.let { a32 ->
                z.getEntry("lib/$a32/libmagisk.so")?.let { e ->
                    push(z.getInputStream(e).use { it.readBytes() }, "$W/magisk32", "755")
                }
            }
        }
        if (!push(info.file.readBytes(), "$W/magisk.apk", "644")) return "复制 magisk.apk 失败"
        if (!push(script(ctx).toByteArray(), "$W/live.sh", "700")) return "复制脚本失败"
        push("${info.version} (${info.versionCode})".toByteArray(), "$W/version", "644")
        return null
    }

    fun testPolicy(): Pair<Int, String>? = Priv.exec("sh $W/live.sh test", 60)

    /** Starts the live setup detached from Daphne's service (the framework restart kills the service). */
    fun start(): Boolean {
        val r = Priv.exec("cd $W && (./busybox setsid ./busybox sh $W/live.sh run </dev/null >$W/live.log 2>&1 &) ; echo started", 15)
        return r?.second?.contains("started") == true
    }

    fun log(): String? = Priv.exec("cat $W/live.log 2>/dev/null | tail -n 200")?.second

    fun unstage(): Boolean = Priv.ok("rm -rf $W")

    private fun bootId(): String? = runCatching { File("/proc/sys/kernel/random/boot_id").readText().trim() }.getOrNull()

    /**
     * Called when Daphne's service is up. With 开机自动启动 on, a root service and staged files,
     * starts live Magisk once per boot (boot_id), so the soft restart it causes cannot loop.
     */
    fun onServiceRunning(ctx: Context) {
        val app = ctx.applicationContext
        if (!autoStart(app)) return
        Thread({
            try {
                Thread.sleep(5000)
                if (Priv.uid() != 0) return@Thread
                val id = bootId() ?: return@Thread
                val p = prefs(app)
                if (p.getString("last_boot_id", null) == id) return@Thread
                val d = detect(app) ?: return@Thread
                if (!d.staged || d.magiskd) return@Thread
                p.edit().putString("last_boot_id", id).commit()
                Log.i(TAG, "auto start for boot $id")
                start()
            } catch (t: Throwable) {
                Log.w(TAG, "auto start failed", t)
            }
        }, "daphne-live-magisk").apply { isDaemon = true }.start()
    }
}
