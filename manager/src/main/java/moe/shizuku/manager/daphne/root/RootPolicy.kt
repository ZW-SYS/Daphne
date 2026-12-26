package moe.shizuku.manager.daphne.root

import android.content.Context
import android.os.Parcel
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.server.ServerConstants
import java.util.concurrent.Executors

/**
 * Daphne 1.0.4: per-UID policy for apps that use Daphne's service (idea from Sui, GPL-3.0):
 *  - root  : default; the app gets whatever the service is (root when started with root)
 *  - shell : processes the app starts (newProcess / rish / SU bridge) run as uid 2000 under a
 *            root service; binder calls still go through the service as before
 *  - deny  : every call is refused and permission requests are answered "denied"
 *  - hide  : like deny, and the binder is never delivered to the app (it sees no service)
 * The manager keeps the rules and pushes them to the server, which persists and enforces them.
 * Also reads the server's command audit log (idea from ShizukuPlus / ShizukuX activity log).
 */
object RootPolicy {
    const val ROOT = "root"
    const val SHELL = "shell"
    const val DENY = "deny"
    const val HIDE = "hide"
    val all = listOf(ROOT, SHELL, DENY, HIDE)

    private const val TAG = "DaphneRootPolicy"
    private const val DESCRIPTOR = "moe.shizuku.server.IShizukuService"
    private const val PREFS = "daphne_root"
    private const val KEY_POLICIES = "uid_policies"
    private const val KEY_SU_PROMPT = "su_prompt"

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "daphne-uid-policy").apply { isDaemon = true } }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun policies(ctx: Context): Map<Int, String> {
        val raw = prefs(ctx).getString(KEY_POLICIES, "").orEmpty()
        return raw.split(';').mapNotNull { e ->
            val i = e.indexOf(':'); if (i <= 0) return@mapNotNull null
            val uid = e.substring(0, i).trim().toIntOrNull() ?: return@mapNotNull null
            val p = e.substring(i + 1).trim()
            if (p in all) uid to p else null
        }.toMap()
    }

    fun policyOf(ctx: Context, uid: Int): String = policies(ctx)[uid] ?: ROOT

    fun setPolicy(ctx: Context, uid: Int, policy: String) {
        val map = policies(ctx).toMutableMap()
        if (policy == ROOT) map.remove(uid) else map[uid] = policy
        prefs(ctx).edit().putString(KEY_POLICIES, map.entries.joinToString(";") { "${it.key}:${it.value}" }).commit()
        scheduleSync(ctx)
    }

    /** SU bridge: an app with no grant that runs su gets Daphne's permission dialog. */
    fun suPromptEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SU_PROMPT, false)
    fun setSuPrompt(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(KEY_SU_PROMPT, on).apply() }

    fun scheduleSync(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute { runCatching { syncNow(app) } }
    }

    fun syncNow(ctx: Context): Boolean {
        val serialized = policies(ctx).entries.joinToString(";") { "${it.key}:${it.value}" }
        return transact(ServerConstants.BINDER_TRANSACTION_daphneSetUidPolicies, write = { it.writeString(serialized) }) != null
    }

    data class AuditEntry(val time: Long, val uid: Int, val route: String, val outcome: String, val command: String)

    fun auditLog(): List<AuditEntry>? {
        val list = ArrayList<String>()
        transact(ServerConstants.BINDER_TRANSACTION_daphneGetAuditLog, read = { list.addAll(it.createStringArrayList().orEmpty()) }) ?: return null
        return list.mapNotNull { line ->
            val p = line.split('\t', limit = 5)
            if (p.size < 5) null else AuditEntry(p[0].toLongOrNull() ?: 0, p[1].toIntOrNull() ?: -1, p[2], p[3], p[4])
        }.reversed()
    }

    fun clearAuditLog(): Boolean = transact(ServerConstants.BINDER_TRANSACTION_daphneClearAuditLog) != null

    private fun transact(code: Int, read: (Parcel) -> Unit = {}, write: (Parcel) -> Unit = {}): Unit? {
        val binder = Shizuku.getBinder() ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            write(data)
            binder.transact(code, data, reply, 0)
            reply.readException()
            read(reply)
            Unit
        } catch (t: Throwable) {
            Log.w(TAG, "transaction $code failed", t)
            null
        } finally {
            reply.recycle(); data.recycle()
        }
    }

}
