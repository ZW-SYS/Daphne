package moe.shizuku.manager.daphne.fpa

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import fpa.remote.IRemoteAccessService
import org.json.JSONObject
import java.io.File
import java.io.Serializable

/**
 * content://moe.shizuku.privileged.api.fpa.FrameworkBridge – what FPA's core in a patched app
 * calls on start (RemoteAccessBridge, authority changed for Daphne). It is a provider, so the call
 * starts Daphne's process by itself: Daphne does not have to be running. Two jobs, as in FPA:
 * refresh the caller's scope file (module APK paths change when a module updates) and hand out
 * the remote-preferences/remote-files service the Xposed API wrappers read.
 */
class FpaBridgeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "getRemoteAccessBinder") return super.call(method, arg, extras)
        val ctx = context ?: return null
        Fpa.init(ctx)
        val uid = Binder.getCallingUid()
        val pkg = extras?.getString("appPackageName")
        if (pkg != null && ctx.packageManager.getPackagesForUid(uid)?.contains(pkg) == true) {
            val token = Binder.clearCallingIdentity()
            try {
                Fpa.syncScopeFile(ctx, pkg)
            } catch (t: Throwable) {
                Log.w(TAG, "scope sync for $pkg", t)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
        return Bundle().apply { putBinder("binder", RemoteAccess.get(ctx)) }
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    private companion object { const val TAG = "DaphneFpaBridge" }
}

/**
 * Remote preferences and files per module, kept in Daphne's private storage. A patched app may
 * only reach the data of modules that are enabled in its own scope.
 */
class RemoteAccess private constructor(private val ctx: Context) : IRemoteAccessService.Stub() {
    companion object {
        @Volatile private var instance: RemoteAccess? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: RemoteAccess(ctx.applicationContext ?: ctx).also { instance = it } }
        private val SAFE = Regex("[A-Za-z0-9._-]{1,200}")
    }

    private fun root() = File(ctx.filesDir, "fpa_remote").apply { mkdirs() }

    private fun enforce(module: String?) {
        if (module == null || !SAFE.matches(module)) throw RemoteException("bad module")
        val uid = Binder.getCallingUid()
        if (uid == android.os.Process.myUid()) return
        val pkgs = ctx.packageManager.getPackagesForUid(uid).orEmpty()
        if (pkgs.none { Fpa.scope(ctx, it)[module]?.enabled == true } && module !in pkgs)
            throw RemoteException("module $module is not in the caller's scope")
    }

    private fun safe(name: String?): String {
        if (name == null || !SAFE.matches(name)) throw RemoteException("bad name")
        return name
    }

    private fun prefFile(module: String, group: String) = File(File(root(), module).apply { mkdirs() }, "${safe(group)}_pref.json")

    @Synchronized
    private fun read(f: File): LinkedHashMap<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return map
        o.keys().forEach { k ->
            val e = o.getJSONObject(k)
            map[k] = when (e.optString("t")) {
                "b" -> e.getBoolean("v"); "i" -> e.getInt("v"); "l" -> e.getLong("v")
                "f" -> e.getDouble("v").toFloat(); "s" -> e.getString("v")
                "ss" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toHashSet() }
                else -> null
            }
        }
        return map
    }

    @Synchronized
    private fun write(f: File, map: Map<String, Any?>) {
        val o = JSONObject()
        map.forEach { (k, v) ->
            val e = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                is Set<*> -> JSONObject().put("t", "ss").put("v", org.json.JSONArray(v.map { it.toString() }))
                else -> null
            }
            if (e != null) o.put(k, e)
        }
        f.writeText(o.toString())
    }

    override fun requestRemotePreferences(module: String?, group: String?): Bundle {
        enforce(module); return prefsBundle(module!!, group)
    }

    override fun updateRemotePreferences(module: String?, group: String?, diff: Bundle?) {
        enforce(module); applyDiff(module!!, group, diff)
    }

    override fun deleteRemotePreferences(module: String?, group: String?) {
        enforce(module); prefFile(module!!, group ?: "").delete()
    }

    // ---- shared with DaphneXposedService (the module's own side), which checks its caller itself

    /** {"map": HashMap (Serializable), "bundle": Bundle} – both shapes the Xposed API readers use. */
    internal fun prefsBundle(module: String, group: String?): Bundle {
        if (!SAFE.matches(module)) throw RemoteException("bad module")
        val map = read(prefFile(module, group ?: ""))
        val bundle = Bundle()
        map.forEach { (k, v) ->
            when (v) {
                is String -> bundle.putString(k, v); is Boolean -> bundle.putBoolean(k, v)
                is Int -> bundle.putInt(k, v); is Long -> bundle.putLong(k, v); is Float -> bundle.putFloat(k, v)
                is Set<*> -> bundle.putStringArrayList(k, ArrayList(v.map { it.toString() }))
            }
        }
        return Bundle().apply { putSerializable("map", HashMap(map) as Serializable); putBundle("bundle", bundle) }
    }

    /** Same diff shapes FPA's daemon accepts: clear / delete (list or array) / put (Bundle or Map). */
    @Suppress("DEPRECATION")
    internal fun applyDiff(module: String, group: String?, diff: Bundle?) {
        if (!SAFE.matches(module)) throw RemoteException("bad module")
        val f = prefFile(module, group ?: "")
        val map = if (diff?.getBoolean("clear") == true) LinkedHashMap() else read(f)
        (diff?.getStringArrayList("delete") ?: diff?.getStringArray("delete")?.toList())?.forEach { map.remove(it) }
        diff?.getBundle("put")?.let { b -> b.keySet().forEach { k -> normalize(b.get(k))?.let { map[k] = it } } }
        (runCatching { diff?.getSerializable("put") }.getOrNull() as? Map<*, *>)?.forEach { (k, v) ->
            if (k is String) normalize(v)?.let { map[k] = it }
        }
        write(f, map)
    }

    private fun normalize(v: Any?): Any? = when (v) {
        null -> null
        is String, is Boolean, is Int, is Long, is Float -> v
        is Double -> v.toFloat()
        is Short -> v.toInt(); is Byte -> v.toInt()
        is CharSequence -> v.toString()
        is Array<*> -> v.map { it.toString() }.toCollection(LinkedHashSet())
        is Collection<*> -> v.map { it.toString() }.toCollection(LinkedHashSet())
        else -> null
    }

    internal fun moduleFiles(module: String): Array<String> {
        if (!SAFE.matches(module)) throw RemoteException("bad module")
        return filesDir(module).list()?.sorted()?.toTypedArray() ?: emptyArray()
    }

    /** Read-write for the module itself (it writes the files the hooked app later reads). */
    internal fun openModuleFile(module: String, name: String?): ParcelFileDescriptor {
        if (!SAFE.matches(module)) throw RemoteException("bad module")
        val f = File(filesDir(module), safe(name))
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE)
    }

    internal fun deleteModuleFile(module: String, name: String?): Boolean {
        if (!SAFE.matches(module)) throw RemoteException("bad module")
        val f = File(filesDir(module), safe(name)); return !f.exists() || f.delete()
    }

    private fun filesDir(module: String) = File(File(root(), module), "files").apply { mkdirs() }

    override fun listRemoteFiles(module: String?): Array<String> {
        enforce(module); return filesDir(module!!).list() ?: emptyArray()
    }

    override fun openRemoteFile(module: String?, name: String?): ParcelFileDescriptor? {
        enforce(module)
        val f = File(filesDir(module!!), safe(name))
        return if (f.isFile) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
    }

    override fun deleteRemoteFile(module: String?, name: String?): Boolean {
        enforce(module); return File(filesDir(module!!), safe(name)).delete()
    }
}
