/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 * If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Daphne – Stellar compatibility layer.
 * Parts of this file are derived from roro2239/Stellar (server module: StellarService.kt,
 * BinderSender.kt, binder/BinderDistributor.kt, ext/FollowStellarStartupExt.kt,
 * api/RemotePtyProcessHolder.kt) and roro2239/Stellar-API (shared/StellarApiConstants.kt),
 * MPL-2.0. Re-implemented on top of the Shizuku server so that one privileged process serves
 * both the Shizuku API and the Stellar API.
 */
package moe.daphne.stellar

import android.content.IContentProvider
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.AtomicFile
import com.stellar.api.BinderContainer
import com.stellar.server.IRemotePtyProcess
import com.stellar.server.IRemoteProcess
import com.stellar.server.IStellarApplication
import com.stellar.server.IStellarService
import com.stellar.server.IUserServiceCallback
import moe.shizuku.server.IShizukuServiceConnection
import org.json.JSONArray
import org.json.JSONObject
import rikka.hidden.compat.ActivityManagerApis
import rikka.hidden.compat.DeviceIdleControllerApis
import rikka.hidden.compat.PackageManagerApis
import rikka.rish.RishHost
import rikka.shizuku.ShizukuApiConstants
import rikka.shizuku.server.ServerConstants
import rikka.shizuku.server.ShizukuService
import rikka.shizuku.server.api.IContentProviderUtils
import rikka.shizuku.server.util.Android17Compat
import rikka.shizuku.server.util.InstalledPackagesCompat
import rikka.shizuku.server.util.Logger
import rikka.shizuku.server.util.OsUtils
import rikka.shizuku.server.util.UserHandleCompat
import rikka.shizuku.server.util.UsersCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Wire constants of the Stellar API (roro2239/Stellar-API shared/StellarApiConstants.kt, api 1.0.3). */
object StellarConstants {
    const val SERVER_VERSION = 103
    const val BINDER_DESCRIPTOR = "com.stellar.server.IStellarService"
    const val BINDER_TRANSACTION_transact = 1

    const val PERMISSION_KEY = "roro.stellar.permissions"
    const val PERMISSION_STELLAR = "stellar"
    const val PERMISSION_FOLLOW_STARTUP = "follow_stellar_startup"
    val PERMISSIONS = arrayOf(PERMISSION_STELLAR, PERMISSION_FOLLOW_STARTUP)

    /** What the current Stellar-API listens for. */
    const val ACTION_FOLLOW_STARTUP = "roro.stellar.intent.action.FOLLOW_STELLAR_STARTUP"
    /** What the Stellar integration guide documents; sent as well for older clients. */
    const val ACTION_STELLAR_STARTED = "roro.stellar.action.STELLAR_STARTED"

    const val BIND_APPLICATION_SERVER_VERSION = "stellar:attach-reply-version"
    const val BIND_APPLICATION_SERVER_UID = "stellar:attach-reply-uid"
    const val BIND_APPLICATION_SERVER_SECONTEXT = "stellar:attach-reply-secontext"
    const val BIND_APPLICATION_PERMISSION_GRANTED = "stellar:attach-reply-permission-granted"
    const val BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE =
        "stellar:attach-reply-should-show-request-permission-rationale"

    const val REQUEST_PERMISSION_REPLY_ALLOWED = "stellar:request-permission-reply-allowed"
    const val REQUEST_PERMISSION_REPLY_IS_ONETIME = "stellar:request-permission-reply-is-onetime"
    const val REQUEST_PERMISSION_REPLY_PERMISSION = "stellar:request-permission-reply-permission"

    const val ATTACH_APPLICATION_PACKAGE_NAME = "stellar:attach-package-name"
    const val ATTACH_APPLICATION_API_VERSION = "stellar:attach-api-version"

    const val PROVIDER_SUFFIX = ".stellar"
    const val EXTRA_BINDER = "roro.stellar.manager.intent.extra.BINDER"

    // UserServiceArgs keys (Stellar-API userservice/UserServiceArgs.kt)
    const val ARG_PACKAGE_NAME = "stellar:userservice-package"
    const val ARG_CLASS_NAME = "stellar:userservice-class"
    const val ARG_PROCESS_NAME_SUFFIX = "stellar:userservice-process-suffix"
    const val ARG_DEBUG = "stellar:userservice-debug"
    const val ARG_USE_32_BIT = "stellar:userservice-use32bit"
    const val ARG_VERSION_CODE = "stellar:userservice-version"
    const val ARG_TAG = "stellar:userservice-tag"
    const val ARG_SERVICE_MODE = "stellar:userservice-mode"
    const val ARG_VERIFICATION_TOKEN = "stellar:userservice-verification-token"

    // Daphne-internal: how the manager's dialog tells the server a decision was about Stellar.
    const val DAPHNE_EXTRA_PERMISSION = "daphne.stellar.permission"
    const val DAPHNE_REPLY_PERMISSION = "daphne:stellar-permission"

    const val FLAG_ASK = 0
    const val FLAG_GRANTED = 1
    const val FLAG_DENIED = 2
}

/** Persistent per-uid Stellar grants, kept next to Shizuku's own shizuku.json. */
object StellarConfig {
    private val LOGGER = Logger("StellarConfig")
    private val FILE = AtomicFile(File("/data/user_de/0/com.android.shell/daphne_stellar.json"))

    class Entry(val uid: Int) {
        val packages: MutableSet<String> = LinkedHashSet()
        val flags: MutableMap<String, Int> = LinkedHashMap()
    }

    private val entries = ConcurrentHashMap<Int, Entry>()

    init {
        load()
    }

    @Synchronized
    private fun load() {
        try {
            val text = FILE.readFully().toString(Charsets.UTF_8)
            val root = JSONObject(text)
            val arr = root.optJSONArray("apps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val e = Entry(o.getInt("uid"))
                o.optJSONArray("packages")?.let { p -> for (j in 0 until p.length()) e.packages.add(p.getString(j)) }
                o.optJSONObject("flags")?.let { f -> f.keys().forEach { k -> e.flags[k] = f.getInt(k) } }
                entries[e.uid] = e
            }
        } catch (_: IOException) {
        } catch (t: Throwable) {
            LOGGER.w(t, "load")
        }
    }

    @Synchronized
    private fun save() {
        var out: FileOutputStream? = null
        try {
            val arr = JSONArray()
            for (e in entries.values) {
                val f = JSONObject()
                e.flags.forEach { (k, v) -> f.put(k, v) }
                arr.put(JSONObject().put("uid", e.uid).put("packages", JSONArray(e.packages.toList())).put("flags", f))
            }
            out = FILE.startWrite()
            out.write(JSONObject().put("version", 1).put("apps", arr).toString().toByteArray())
            FILE.finishWrite(out)
        } catch (t: Throwable) {
            if (out != null) FILE.failWrite(out)
            LOGGER.w(t, "save")
        }
    }

    fun getFlag(uid: Int, permission: String): Int = entries[uid]?.flags?.get(permission) ?: StellarConstants.FLAG_ASK

    fun setFlag(uid: Int, packages: Collection<String>, permission: String, flag: Int) {
        val e = entries.getOrPut(uid) { Entry(uid) }
        synchronized(this) {
            e.packages.addAll(packages)
            if (flag == StellarConstants.FLAG_ASK) e.flags.remove(permission) else e.flags[permission] = flag
            if (e.flags.isEmpty()) entries.remove(uid)
        }
        save()
    }

    fun all(): List<Entry> = entries.values.toList()

    fun removePackageUid(uid: Int) {
        if (entries.remove(uid) != null) save()
    }
}

/** A Stellar client process that attached to Daphne. */
class StellarClient(
    val uid: Int,
    val pid: Int,
    val app: IStellarApplication,
    val packageName: String,
    val apiVersion: Int
) {
    /** One-time decisions only live as long as this process. */
    val onetime = ConcurrentHashMap<String, Boolean>()

    fun dispatchResult(requestCode: Int, permission: String, allowed: Boolean, onetime: Boolean) {
        val b = Bundle()
        b.putBoolean(StellarConstants.REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
        b.putBoolean(StellarConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME, onetime)
        b.putString(StellarConstants.REQUEST_PERMISSION_REPLY_PERMISSION, permission)
        try {
            app.dispatchRequestPermissionResult(requestCode, b)
        } catch (t: Throwable) {
            StellarCompat.LOGGER.w(t, "dispatchRequestPermissionResult to %s", packageName)
        }
    }
}

/** Stellar's IRemoteProcess on a java.lang.Process (same behaviour as Shizuku's RemoteProcessHolder). */
class StellarRemoteProcess(private val process: Process, token: IBinder?) : IRemoteProcess.Stub() {
    private var input: ParcelFileDescriptor? = null
    private var output: ParcelFileDescriptor? = null

    init {
        try {
            token?.linkToDeath({ if (alive()) destroy() }, 0)
        } catch (_: Throwable) {
        }
    }

    override fun getOutputStream(): ParcelFileDescriptor {
        if (output == null) output = ParcelFileDescriptorUtilCompat.pipeTo(process.outputStream)
        return output!!
    }

    override fun getInputStream(): ParcelFileDescriptor {
        if (input == null) input = ParcelFileDescriptorUtilCompat.pipeFrom(process.inputStream)
        return input!!
    }

    override fun getErrorStream(): ParcelFileDescriptor = ParcelFileDescriptorUtilCompat.pipeFrom(process.errorStream)

    override fun waitFor(): Int = try { process.waitFor() } catch (e: InterruptedException) { throw IllegalStateException(e.message) }

    override fun exitValue(): Int = process.exitValue()

    override fun destroy() = process.destroy()

    override fun alive(): Boolean = try { process.exitValue(); false } catch (_: IllegalThreadStateException) { true }

    override fun waitForTimeout(timeout: Long, unit: String?): Boolean {
        val u = runCatching { TimeUnit.valueOf(unit ?: "MILLISECONDS") }.getOrDefault(TimeUnit.MILLISECONDS)
        return process.waitFor(timeout, u)
    }
}

object ParcelFileDescriptorUtilCompat {
    fun pipeFrom(input: java.io.InputStream): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        Thread { transfer(input, out) }.start()
        return pipe[0]
    }

    fun pipeTo(output: java.io.OutputStream): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val input = ParcelFileDescriptor.AutoCloseInputStream(pipe[0])
        Thread { transfer(input, output) }.start()
        return pipe[1]
    }

    private fun transfer(i: java.io.InputStream, o: java.io.OutputStream) {
        try {
            val buf = ByteArray(8192)
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                o.write(buf, 0, n)
                o.flush()
            }
        } catch (_: IOException) {
        } finally {
            runCatching { i.close() }
            runCatching { o.close() }
        }
    }
}

/** Derived from Stellar server api/RemotePtyProcessHolder.kt (MPL-2.0). */
class StellarPtyProcess(private val host: RishHost, token: IBinder?) : IRemotePtyProcess.Stub() {
    private val ptmxFd = ParcelFileDescriptor.fromFd(host.ptmx)

    init {
        try {
            token?.linkToDeath({ destroy() }, 0)
        } catch (_: Throwable) {
        }
    }

    override fun getPtyFd(): ParcelFileDescriptor = ptmxFd
    override fun resize(size: Long) = host.setWindowSize(size)
    override fun waitFor(): Int {
        while (host.exitCode == Int.MAX_VALUE) Thread.sleep(50)
        return host.exitCode
    }

    override fun destroy() {
        runCatching { ptmxFd.close() }
    }
}

/**
 * The second binder Daphne's privileged process serves: the Stellar API. It shares the process,
 * the user-service machinery and the manager's authorization dialog with the Shizuku API.
 */
class StellarCompat(private val shizuku: ShizukuService) : IStellarService.Stub() {

    companion object {
        val LOGGER = Logger("DaphneStellar")

        @Volatile
        var instance: StellarCompat? = null
            private set

        fun create(shizuku: ShizukuService): StellarCompat = StellarCompat(shizuku).also { instance = it }

        /** Whether [pi] is a Stellar client: the meta-data the Stellar-API documents, or its provider. */
        @JvmStatic
        fun isStellarClient(pi: PackageInfo?): Boolean {
            if (pi == null) return false
            val ai = pi.applicationInfo ?: return false
            val declared = ai.metaData?.getString(StellarConstants.PERMISSION_KEY)
                ?.split(',')?.map { it.trim() }.orEmpty()
            if (declared.contains(StellarConstants.PERMISSION_STELLAR)) return true
            val authority = pi.packageName + StellarConstants.PROVIDER_SUFFIX
            return pi.providers?.any { p ->
                p.authority?.split(';')?.contains(authority) == true || p.name == "roro.stellar.StellarProvider"
            } == true
        }

        @JvmStatic
        fun declaresFollowStartup(pi: PackageInfo?): Boolean {
            val declared = pi?.applicationInfo?.metaData?.getString(StellarConstants.PERMISSION_KEY) ?: return false
            return declared.split(',').map { it.trim() }.contains(StellarConstants.PERMISSION_FOLLOW_STARTUP)
        }
    }

    private val clients = ConcurrentHashMap<Long, StellarClient>()
    private val logs = ArrayDeque<String>()
    private val userServiceTokens = ConcurrentHashMap<String, Bundle>()

    private fun key(uid: Int, pid: Int) = (uid.toLong() shl 32) or (pid.toLong() and 0xffffffffL)

    private fun log(msg: String) {
        LOGGER.i(msg)
        synchronized(logs) {
            logs.addLast("${System.currentTimeMillis()} $msg")
            while (logs.size > 300) logs.removeFirst()
        }
    }

    private fun findClient(uid: Int, pid: Int): StellarClient? = clients[key(uid, pid)]
    private fun clientsOf(uid: Int) = clients.values.filter { it.uid == uid }

    private fun isManager(uid: Int): Boolean = shizuku.isDaphneManagerUid(uid)

    // ---------------------------------------------------------------- permissions

    private fun isGranted(uid: Int, pid: Int, permission: String): Boolean {
        if (uid == OsUtils.getUid() || isManager(uid)) return true
        findClient(uid, pid)?.onetime?.get(permission)?.let { return it }
        return StellarConfig.getFlag(uid, permission) == StellarConstants.FLAG_GRANTED
    }

    private fun enforce(func: String) {
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        if (!isGranted(uid, pid, StellarConstants.PERMISSION_STELLAR)) {
            throw SecurityException("Permission Denial: $func from pid=$pid, uid=$uid is not allowed (Daphne/Stellar)")
        }
    }

    private fun enforceManager(func: String) {
        if (!isManager(Binder.getCallingUid())) throw SecurityException("$func is only for the Daphne manager")
    }

    override fun getVersion(): Int = StellarConstants.SERVER_VERSION
    override fun getUid(): Int = OsUtils.getUid()
    override fun getSELinuxContext(): String? = OsUtils.getSELinuxContext()
    override fun getVersionName(): String = "1.0.0-daphne"
    override fun getVersionCode(): Int = 1

    override fun checkPermission(permission: String?): Int {
        enforce("checkPermission")
        return Android17Compat.checkPermission(permission, OsUtils.getUid())
    }

    override fun shouldShowRequestPermissionRationale(): Boolean {
        val uid = Binder.getCallingUid()
        return StellarConfig.getFlag(uid, StellarConstants.PERMISSION_STELLAR) == StellarConstants.FLAG_DENIED
    }

    override fun getSupportedPermissions(): Array<String> = StellarConstants.PERMISSIONS

    override fun checkSelfPermission(permission: String?): Boolean =
        isGranted(Binder.getCallingUid(), Binder.getCallingPid(), permission ?: StellarConstants.PERMISSION_STELLAR)

    override fun requestPermission(permission: String?, requestCode: Int) {
        val perm = permission ?: StellarConstants.PERMISSION_STELLAR
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        val userId = UserHandleCompat.getUserId(uid)
        val client = findClient(uid, pid) ?: throw IllegalStateException("not attached")
        if (perm !in StellarConstants.PERMISSIONS) throw IllegalArgumentException("unknown permission $perm")

        if (isGranted(uid, pid, perm)) {
            client.dispatchResult(requestCode, perm, true, false)
            return
        }
        // A denial is remembered the way Stellar does: the client is told at once and the user
        // can change it from Daphne's authorization screen.
        if (StellarConfig.getFlag(uid, perm) == StellarConstants.FLAG_DENIED) {
            client.dispatchResult(requestCode, perm, false, false)
            return
        }
        val ai: ApplicationInfo = Android17Compat.getApplicationInfo(client.packageName, 0, userId) ?: run {
            client.dispatchResult(requestCode, perm, false, true)
            return
        }
        val manager = ShizukuService.MANAGER_APPLICATION_ID
        val intent = Intent(ServerConstants.requestPermissionAction(manager))
            .setPackage(manager)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            .putExtra("uid", uid)
            .putExtra("pid", pid)
            .putExtra("requestCode", requestCode)
            .putExtra("applicationInfo", ai)
            .putExtra(StellarConstants.DAPHNE_EXTRA_PERMISSION, perm)
        log("requestPermission $perm from ${client.packageName} uid=$uid pid=$pid code=$requestCode")
        ActivityManagerApis.startActivityNoThrow(intent, null, userId)
    }

    /** Called by the manager (through the Shizuku binder or this one) with the user's decision. */
    fun onPermissionDecision(requestUid: Int, requestPid: Int, requestCode: Int, data: Bundle) {
        val perm = data.getString(StellarConstants.DAPHNE_REPLY_PERMISSION)
            ?: data.getString(StellarConstants.REQUEST_PERMISSION_REPLY_PERMISSION)
            ?: StellarConstants.PERMISSION_STELLAR
        val allowed = data.getBoolean(StellarConstants.REQUEST_PERMISSION_REPLY_ALLOWED,
            data.getBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED))
        val onetime = data.getBoolean(StellarConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME,
            data.getBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME))
        log("decision $perm uid=$requestUid pid=$requestPid allowed=$allowed onetime=$onetime")

        val records = clientsOf(requestUid)
        if (onetime) {
            records.filter { it.pid == requestPid }.forEach { it.onetime[perm] = allowed }
        } else {
            val packages = records.map { it.packageName }.ifEmpty { PackageManagerApis.getPackagesForUidNoThrow(requestUid) }
            StellarConfig.setFlag(requestUid, packages, perm,
                if (allowed) StellarConstants.FLAG_GRANTED else StellarConstants.FLAG_DENIED)
            records.forEach { it.onetime.remove(perm) }
        }
        records.filter { it.pid == requestPid }.forEach { it.dispatchResult(requestCode, perm, allowed, onetime) }
    }

    override fun dispatchPermissionConfirmationResult(requestUid: Int, requestPid: Int, requestCode: Int, data: Bundle?) {
        if (!isManager(Binder.getCallingUid()) || data == null) return
        onPermissionDecision(requestUid, requestPid, requestCode, data)
    }

    override fun getFlagForUid(uid: Int, permission: String): Int {
        enforceManager("getFlagForUid")
        return StellarConfig.getFlag(uid, permission)
    }

    override fun updateFlagForUid(uid: Int, permission: String, flag: Int) {
        enforceManager("updateFlagForUid")
        setFlagFromManager(uid, permission, flag)
    }

    fun setFlagFromManager(uid: Int, permission: String, flag: Int) {
        StellarConfig.setFlag(uid, PackageManagerApis.getPackagesForUidNoThrow(uid), permission, flag)
        clientsOf(uid).forEach { it.onetime.remove(permission) }
        if (permission == StellarConstants.PERMISSION_STELLAR && flag != StellarConstants.FLAG_GRANTED) {
            for (c in clientsOf(uid)) {
                ActivityManagerApis.forceStopPackageNoThrow(c.packageName, UserHandleCompat.getUserId(uid))
            }
        }
    }

    override fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int) {
        enforce("grantRuntimePermission")
        Android17Compat.grantRuntimePermission(packageName, permissionName, userId)
    }

    override fun revokeRuntimePermission(packageName: String, permissionName: String, userId: Int) {
        enforce("revokeRuntimePermission")
        Android17Compat.revokeRuntimePermission(packageName, permissionName, userId)
    }

    // ---------------------------------------------------------------- processes

    override fun newProcess(cmd: Array<String?>?, env: Array<String?>?, dir: String?): IRemoteProcess {
        enforce("newProcess")
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        val process = try {
            Runtime.getRuntime().exec(cmd?.filterNotNull()?.toTypedArray() ?: emptyArray(),
                env?.filterNotNull()?.toTypedArray(), dir?.let { File(it) })
        } catch (e: IOException) {
            throw IllegalStateException(e.message)
        }
        log("newProcess uid=$uid ${cmd?.firstOrNull()}")
        return StellarRemoteProcess(process, findClient(uid, pid)?.app?.asBinder())
    }

    override fun newPtyProcess(cmd: Array<String?>?, env: Array<String?>?, dir: String?): IRemotePtyProcess {
        enforce("newPtyProcess")
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        val tty = 7.toByte() // ATTY_IN | ATTY_OUT | ATTY_ERR (rikka.rish.RishConstants)
        val host = RishHost(cmd?.filterNotNull()?.toTypedArray() ?: arrayOf("/system/bin/sh"),
            env?.filterNotNull()?.toTypedArray(), dir ?: "", tty, null, null, null)
        host.start()
        log("newPtyProcess uid=$uid")
        return StellarPtyProcess(host, findClient(uid, pid)?.app?.asBinder())
    }

    // ---------------------------------------------------------------- system properties

    override fun getSystemProperty(name: String?, defaultValue: String?): String {
        enforce("getSystemProperty")
        return try {
            val c = Class.forName("android.os.SystemProperties")
            c.getMethod("get", String::class.java, String::class.java).invoke(null, name, defaultValue) as String
        } catch (t: Throwable) {
            defaultValue ?: ""
        }
    }

    override fun setSystemProperty(name: String?, value: String?) {
        enforce("setSystemProperty")
        try {
            val c = Class.forName("android.os.SystemProperties")
            c.getMethod("set", String::class.java, String::class.java).invoke(null, name, value)
        } catch (t: Throwable) {
            throw IllegalStateException("setprop $name failed: ${t.cause?.message ?: t.message}")
        }
    }

    // ---------------------------------------------------------------- attach

    override fun attachApplication(application: IStellarApplication?, args: Bundle?) {
        if (application == null || args == null) return
        val pkg = args.getString(StellarConstants.ATTACH_APPLICATION_PACKAGE_NAME) ?: return
        val apiVersion = args.getInt(StellarConstants.ATTACH_APPLICATION_API_VERSION, -1)
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        if (!PackageManagerApis.getPackagesForUidNoThrow(uid).contains(pkg)) {
            throw SecurityException("Request package $pkg does not belong to uid $uid")
        }
        val record = clients.getOrPut(key(uid, pid)) { StellarClient(uid, pid, application, pkg, apiVersion) }
        try {
            application.asBinder().linkToDeath({ clients.remove(key(uid, pid)) }, 0)
        } catch (_: Throwable) {
        }
        log("attachApplication $pkg uid=$uid pid=$pid api=$apiVersion")
        val reply = Bundle()
        reply.putInt(StellarConstants.BIND_APPLICATION_SERVER_UID, OsUtils.getUid())
        reply.putInt(StellarConstants.BIND_APPLICATION_SERVER_VERSION, StellarConstants.SERVER_VERSION)
        reply.putString(StellarConstants.BIND_APPLICATION_SERVER_SECONTEXT, OsUtils.getSELinuxContext())
        if (!isManager(uid)) {
            reply.putBoolean(StellarConstants.BIND_APPLICATION_PERMISSION_GRANTED,
                isGranted(uid, pid, StellarConstants.PERMISSION_STELLAR))
            reply.putBoolean(StellarConstants.BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE, false)
        }
        try {
            record.app.bindApplication(reply)
        } catch (t: Throwable) {
            LOGGER.w(t, "bindApplication")
        }
    }

    override fun exit() {
        enforceManager("exit")
        shizuku.exit()
    }

    // ---------------------------------------------------------------- user services

    /**
     * Stellar user services run on Shizuku's user-service machinery: same starter, same process
     * handling. Only the callback shape differs, which this adapts.
     */
    override fun startUserService(args: Bundle?, callback: IUserServiceCallback?): String? {
        enforce("startUserService")
        if (args == null || callback == null) return null
        val pkg = args.getString(StellarConstants.ARG_PACKAGE_NAME) ?: return null
        val cls = args.getString(StellarConstants.ARG_CLASS_NAME) ?: return null
        val tag = args.getString(StellarConstants.ARG_TAG)
        val verification = args.getString(StellarConstants.ARG_VERIFICATION_TOKEN) ?: ""
        val options = Bundle().apply {
            putParcelable(ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, android.content.ComponentName(pkg, cls))
            putString(ShizukuApiConstants.USER_SERVICE_ARG_TAG, "stellar:" + (tag ?: cls))
            putInt(ShizukuApiConstants.USER_SERVICE_ARG_VERSION_CODE, args.getLong(StellarConstants.ARG_VERSION_CODE, 0L).toInt())
            putString(ShizukuApiConstants.USER_SERVICE_ARG_PROCESS_NAME, args.getString(StellarConstants.ARG_PROCESS_NAME_SUFFIX, "userservice"))
            putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_DEBUGGABLE, args.getBoolean(StellarConstants.ARG_DEBUG))
            putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_USE_32_BIT_APP_PROCESS, args.getBoolean(StellarConstants.ARG_USE_32_BIT))
            putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_DAEMON, args.getInt(StellarConstants.ARG_SERVICE_MODE, 0) == 1)
        }
        val conn = object : IShizukuServiceConnection.Stub() {
            override fun connected(service: IBinder?) {
                try {
                    if (service != null) callback.onServiceConnected(service, verification)
                    else callback.onServiceStartFailed(-1, "null binder")
                } catch (_: Throwable) {
                }
            }

            override fun died() {
                try {
                    callback.onServiceDisconnected()
                } catch (_: Throwable) {
                }
            }
        }
        val token = "$pkg:${tag ?: cls}"
        options.putBinder("daphne:conn", conn.asBinder())
        userServiceTokens[token] = options
        return try {
            shizuku.userServiceManager.addUserService(conn, options, ShizukuApiConstants.SERVER_VERSION)
            log("startUserService $token")
            token
        } catch (t: Throwable) {
            userServiceTokens.remove(token)
            try {
                callback.onServiceStartFailed(-1, t.message ?: t.toString())
            } catch (_: Throwable) {
            }
            null
        }
    }

    override fun stopUserService(token: String?) {
        enforce("stopUserService")
        val options = userServiceTokens.remove(token ?: return) ?: return
        val conn = IShizukuServiceConnection.Stub.asInterface(options.getBinder("daphne:conn"))
        options.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_REMOVE, true)
        try {
            shizuku.userServiceManager.removeUserService(conn, options)
        } catch (t: Throwable) {
            LOGGER.w(t, "stopUserService")
        }
    }

    override fun attachUserService(binder: IBinder?, options: Bundle?) {
        // Stellar's own starter is not used: user services come back through Shizuku's starter.
        enforceManager("attachUserService")
    }

    override fun getUserServiceCount(): Int = userServiceTokens.size

    override fun getLogs(): List<String> {
        enforceManager("getLogs")
        return synchronized(logs) { logs.toList() }
    }

    override fun clearLogs() {
        enforceManager("clearLogs")
        synchronized(logs) { logs.clear() }
    }

    override fun getLogsForUid(uid: Int): List<String> {
        enforceManager("getLogsForUid")
        return synchronized(logs) { logs.filter { it.contains("uid=$uid") } }
    }

    override fun isShizukuCompatEnabled(): Boolean = true
    override fun setShizukuCompatEnabled(enabled: Boolean) {}
    override fun isDaemonEnabled(): Boolean = false
    override fun setDaemonEnabled(enabled: Boolean) {}

    override fun getSystemService(name: String?): IBinder? {
        enforce("getSystemService")
        return if (name == null) null else android.os.ServiceManager.getService(name)
    }

    // ---------------------------------------------------------------- raw transact

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == StellarConstants.BINDER_TRANSACTION_transact) {
            data.enforceInterface(StellarConstants.BINDER_DESCRIPTOR)
            transactRemote(data, reply, flags)
            return true
        }
        return super.onTransact(code, data, reply, flags)
    }

    private fun transactRemote(data: Parcel, reply: Parcel?, flags: Int) {
        enforce("transactRemote")
        val target = data.readStrongBinder()
        val targetCode = data.readInt()
        // StellarBinderWrapper always writes the flags word after the code.
        val targetFlags = data.readInt()
        val newData = Parcel.obtain()
        try {
            newData.appendFrom(data, data.dataPosition(), data.dataAvail())
            val id = Binder.clearCallingIdentity()
            try {
                target.transact(targetCode, newData, reply, targetFlags)
            } finally {
                Binder.restoreCallingIdentity(id)
            }
        } finally {
            newData.recycle()
        }
    }

    // ---------------------------------------------------------------- distribution

    /** Hands the Stellar binder to [packageName]'s "<pkg>.stellar" provider (Stellar BinderDistributor). */
    fun sendBinderToApp(packageName: String, userId: Int): Boolean {
        try {
            DeviceIdleControllerApis.addPowerSaveTempWhitelistApp(packageName, 30_000L, userId, 316, "shell")
        } catch (_: Throwable) {
        }
        val name = packageName + StellarConstants.PROVIDER_SUFFIX
        var provider: IContentProvider? = null
        val token: IBinder? = null
        return try {
            provider = ActivityManagerApis.getContentProviderExternal(name, userId, token, name)
            if (provider == null || !provider.asBinder().pingBinder()) return false
            val extra = Bundle()
            extra.putParcelable(StellarConstants.EXTRA_BINDER, BinderContainer(this))
            val reply = IContentProviderUtils.callCompat(provider, null, name, "sendBinder", null, extra)
            log("sendBinder -> $packageName u$userId ${if (reply != null) "ok" else "null"}")
            reply != null
        } catch (t: Throwable) {
            LOGGER.w(t, "sendBinder to %s", packageName)
            false
        } finally {
            if (provider != null) runCatching { ActivityManagerApis.removeContentProviderExternal(name, token) }
        }
    }

    /** Called from Shizuku's BinderSender when an app process comes up. */
    fun onAppStarted(uid: Int) {
        val userId = UserHandleCompat.getUserId(uid)
        for (pkg in PackageManagerApis.getPackagesForUidNoThrow(uid)) {
            if (pkg == ShizukuService.MANAGER_APPLICATION_ID) continue
            val pi = Android17Compat.getPackageInfo(pkg,
                (PackageManager.GET_META_DATA or PackageManager.GET_PROVIDERS).toLong(), userId)
            if (isStellarClient(pi) && sendBinderToApp(pkg, userId)) return
        }
    }

    /** Start-up pass: running Stellar apps get the binder; follow-startup holders get it and the broadcast. */
    fun onServerStarted(isRunning: (String, Int) -> Boolean) {
        for (userId in UsersCompat.getUserIdsNoThrow()) {
            val pkgs = InstalledPackagesCompat.getInstalledPackagesNoThrow(
                (PackageManager.GET_META_DATA or PackageManager.GET_PROVIDERS).toLong(), userId)
            for (pi in pkgs) {
                if (pi.packageName == ShizukuService.MANAGER_APPLICATION_ID || !isStellarClient(pi)) continue
                val uid = pi.applicationInfo?.uid ?: continue
                val follow = StellarConfig.getFlag(uid, StellarConstants.PERMISSION_FOLLOW_STARTUP) == StellarConstants.FLAG_GRANTED
                if (follow || isRunning(pi.packageName, userId)) {
                    sendBinderToApp(pi.packageName, userId)
                }
                if (follow) broadcastStarted(pi.packageName, userId)
            }
        }
        for (c in clients.values) {
            try {
                c.app.onServiceStarted()
            } catch (_: Throwable) {
            }
        }
    }

    private fun broadcastStarted(packageName: String, userId: Int) {
        for (action in arrayOf(StellarConstants.ACTION_FOLLOW_STARTUP, StellarConstants.ACTION_STELLAR_STARTED)) {
            try {
                ActivityManagerApis.broadcastIntent(
                    Intent(action).setPackage(packageName).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or 0x01000000 /*FLAG_RECEIVER_INCLUDE_BACKGROUND*/),
                    userId
                )
                log("broadcast $action -> $packageName u$userId")
            } catch (t: Throwable) {
                LOGGER.w(t, "broadcast %s to %s", action, packageName)
            }
        }
    }

    /** For the manager's authorization list: every Stellar app of [userId] with its flags. */
    fun describeApps(userId: Int): ArrayList<Bundle> {
        val list = ArrayList<Bundle>()
        val users = if (userId == -1) UsersCompat.getUserIdsNoThrow() else listOf(userId)
        for (u in users) {
            for (pi in InstalledPackagesCompat.getInstalledPackagesNoThrow(
                (PackageManager.GET_META_DATA or PackageManager.GET_PROVIDERS).toLong(), u)) {
                if (pi.packageName == ShizukuService.MANAGER_APPLICATION_ID || !isStellarClient(pi)) continue
                val uid = pi.applicationInfo?.uid ?: continue
                list.add(Bundle().apply {
                    putString("package", pi.packageName)
                    putInt("uid", uid)
                    putInt("flag", StellarConfig.getFlag(uid, StellarConstants.PERMISSION_STELLAR))
                    putInt("follow", StellarConfig.getFlag(uid, StellarConstants.PERMISSION_FOLLOW_STARTUP))
                    putBoolean("declaresFollow", declaresFollowStartup(pi))
                    putBoolean("running", clientsOf(uid).isNotEmpty())
                })
            }
        }
        return list
    }
}
