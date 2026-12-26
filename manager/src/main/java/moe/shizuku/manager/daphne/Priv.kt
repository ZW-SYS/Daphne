package moe.shizuku.manager.daphne

import android.util.Log
import moe.shizuku.manager.utils.newShellProcess
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.util.concurrent.TimeUnit

/**
 * Daphne: one privileged shell command through Daphne's own running service (shell or root uid),
 * the same service every Shizuku/Stellar client uses. Returns (exit code, stdout+stderr) or null
 * when the service is not running.
 */
object Priv {
    private const val TAG = "DaphnePriv"

    fun available(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun uid(): Int = runCatching { Shizuku.getUid() }.getOrDefault(-1)

    fun exec(cmd: String, timeoutSec: Long = 30): Pair<Int, String>? {
        val p = newShellProcess("$cmd 2>&1") ?: return null
        return try {
            val out = StringBuilder()
            val reader = Thread {
                runCatching { out.append(p.inputStream.bufferedReader().readText()) }
            }.apply { isDaemon = true; start() }
            // Not Process#waitFor(long, TimeUnit): its default implementation polls exitValue() and
            // only expects IllegalThreadStateException, but a running remote process answers with
            // IllegalArgumentException("process hasn't exited") over the binder. That made every
            // command fail at once in 1.0.2/1.0.3 ("Daphne 服务未运行" while the service ran).
            val done = if (p is ShizukuRemoteProcess) p.waitForTimeout(timeoutSec, TimeUnit.SECONDS)
            else p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) runCatching { p.destroy() }
            reader.join(2000)
            (if (done) p.exitValue() else -1) to out.toString().trim()
        } catch (t: Throwable) {
            Log.w(TAG, "exec failed: $cmd", t)
            null
        }
    }

    fun ok(cmd: String): Boolean = exec(cmd)?.first == 0

    fun out(cmd: String): String? = exec(cmd)?.takeIf { it.first == 0 }?.second

    /** Single-quote a shell word. */
    fun q(word: String): String = "'" + word.replace("'", "'\\''") + "'"
}
