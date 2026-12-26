/*
 * Daphne – built-in Dhizuku server (GPL-3.0).
 *
 * Dhizuku clients (Dhizuku-API, MIT) find their server by asking DevicePolicyManager which app is
 * the device/profile owner, then call "<owner>.dhizuku_server.provider" and start
 * "<owner>.action.REQUEST_DHIZUKU_PERMISSION". So once Daphne is the device owner, every Dhizuku
 * client talks to Daphne without any compat package. The server side is the official
 * Dhizuku-SERVER_API library (io.github.iamr0s:Dhizuku-SERVER_API, MIT); the grant store and the
 * "only uids that really called the provider may raise a prompt" rule follow the approach of
 * thejaustin/ShizukuPlus (Apache-2.0) and iamr0s/Dhizuku (GPL-3.0).
 */
package moe.shizuku.manager.daphne.dhizuku

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rosan.dhizuku.aidl.IDhizukuClient
import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener
import com.rosan.dhizuku.server_api.DhizukuProvider
import com.rosan.dhizuku.server_api.DhizukuService
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuApplication
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.daphne.Priv
import java.util.concurrent.ConcurrentHashMap

/**
 * Which apps may use Daphne as their Dhizuku server.
 *
 * 1.0.0 lost every grant when Daphne was swiped from recents: the provider is the first thing a
 * Dhizuku client touches after Daphne's process died, and providers are created (and can be
 * called) before Application.onCreate has run, so the old store, which went through
 * ShizukuApplication.appContext, threw on that first call and every check answered "denied".
 * Now the store needs nothing but a Context, lives in one small file in device-protected storage
 * (so the provider process, the UI process and direct boot all read the same thing, without a
 * SharedPreferences cache going stale between processes), and a grant is (uid, package, signing
 * certificate): a reinstall of the same app keeps it, a different app taking the uid does not.
 */
object DhizukuGrants {
    private const val FILE = "daphne_dhizuku_grants.json"
    private const val LEGACY_PREFS = "daphne_dhizuku_grants"
    private const val LEGACY_KEY = "granted"

    private fun storage(ctx: Context): Context =
        (ctx.applicationContext ?: ctx).let { if (it.isDeviceProtectedStorage) it else it.createDeviceProtectedStorageContext() }

    private fun file(ctx: Context) = android.util.AtomicFile(java.io.File(storage(ctx).filesDir, FILE))

    private fun ctxOrApp(ctx: Context?): Context = ctx ?: ShizukuApplication.appContext

    private fun signature(ctx: Context, pkg: String): String? = runCatching {
        val pm = ctx.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) null else if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val first = sigs?.firstOrNull() ?: return@runCatching null
        java.security.MessageDigest.getInstance("SHA-256").digest(first.toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    @Synchronized
    private fun read(ctx: Context): org.json.JSONArray {
        val f = file(ctx)
        val arr = runCatching { org.json.JSONArray(String(f.readFully(), Charsets.UTF_8)) }.getOrNull()
        if (arr != null) return arr
        // Migrate 1.0.0's "uid:pkg:firstInstallTime" set once.
        val out = org.json.JSONArray()
        runCatching {
            storage(ctx).getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                .getStringSet(LEGACY_KEY, emptySet()).orEmpty().forEach { e ->
                    val parts = e.split(':')
                    val uid = parts.getOrNull(0)?.toIntOrNull() ?: return@forEach
                    val pkg = parts.getOrNull(1) ?: return@forEach
                    out.put(org.json.JSONObject().put("uid", uid).put("pkg", pkg).put("sig", signature(ctx, pkg) ?: ""))
                }
        }
        if (out.length() > 0) write(ctx, out)
        return out
    }

    @Synchronized
    private fun write(ctx: Context, arr: org.json.JSONArray) {
        val f = file(ctx)
        val os = f.startWrite()
        try {
            os.write(arr.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(os)
        } catch (t: Throwable) {
            f.failWrite(os); throw t
        }
    }

    fun isGranted(uid: Int, context: Context? = null): Boolean = runCatching {
        val ctx = ctxOrApp(context)
        val pkgs = ctx.packageManager.getPackagesForUid(uid)?.toSet() ?: return@runCatching false
        val arr = read(ctx)
        (0 until arr.length()).map { arr.getJSONObject(it) }.any { g ->
            g.optInt("uid", -1) == uid && g.optString("pkg") in pkgs && run {
                val want = g.optString("sig")
                // Signature unreadable (package visibility, early boot): uid + package still match.
                want.isEmpty() || signature(ctx, g.optString("pkg")).let { it == null || it == want }
            }
        }
    }.getOrDefault(false)

    @Synchronized
    fun setGranted(uid: Int, granted: Boolean, context: Context? = null) {
        val ctx = ctxOrApp(context)
        val arr = read(ctx)
        val keep = org.json.JSONArray()
        for (i in 0 until arr.length()) arr.getJSONObject(i).let { if (it.optInt("uid", -1) != uid) keep.put(it) }
        if (granted) {
            ctx.packageManager.getPackagesForUid(uid).orEmpty().forEach { pkg ->
                keep.put(org.json.JSONObject().put("uid", uid).put("pkg", pkg).put("sig", signature(ctx, pkg) ?: ""))
            }
        }
        write(ctx, keep)
    }

    fun grantedUids(context: Context? = null): Set<Int> = runCatching {
        val arr = read(ctxOrApp(context))
        (0 until arr.length()).map { arr.getJSONObject(it).optInt("uid", -1) }.filter { it >= 0 }.toSet()
    }.getOrDefault(emptySet())
}

class DaphneDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, R.string.daphne_dhizuku_admin_enabled, Toast.LENGTH_SHORT).show()
        DhizukuKeepAlive.ensure(context, "admin enabled")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        DhizukuKeepAlive.ensure(context, "provisioning complete")
    }
}

class DaphneDhizukuService(context: Context, admin: ComponentName, client: IDhizukuClient?) :
    DhizukuService(context, admin, client) {
    private val appContext: Context = context.applicationContext ?: context

    override fun checkCallingPermission(func: String?, callingUid: Int, callingPid: Int): Boolean =
        DhizukuGrants.isGranted(callingUid, appContext)
}

class DaphneDhizukuProvider : DhizukuProvider() {
    override fun onCreateService(client: IDhizukuClient?): DhizukuService? {
        val ctx = context ?: return null
        if (!DeviceOwner.isOwner(ctx)) return null
        return DaphneDhizukuService(ctx, DeviceOwner.component(ctx), client)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        connectedUids.add(Binder.getCallingUid())
        // A client connecting is the moment the binder it gets must stay alive (see DhizukuKeepAlive).
        context?.let { c -> runCatching { DhizukuKeepAlive.ensure(c, "client") } }
        return super.call(method, arg, extras)
    }

    companion object {
        /** Only an app that really called the provider may raise a permission prompt. */
        val connectedUids: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    }
}

object DeviceOwner {
    fun component(context: Context) = ComponentName(context, DaphneDeviceAdminReceiver::class.java)

    fun isOwner(context: Context): Boolean = runCatching {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        dpm.isDeviceOwnerApp(context.packageName) || dpm.isProfileOwnerApp(context.packageName)
    }.getOrDefault(false)

    /**
     * Becomes device owner the way Dhizuku's "激活（通过 Shizuku）" does (iamr0s/Dhizuku, GPL-3.0):
     * user_setup_complete is set to 0 for a moment, so DevicePolicyManagerService skips its
     * "no accounts / no other users" checks for the shell caller, then setActiveAdmin +
     * setDeviceOwner go straight to the device_policy binder through Daphne's service (shell uid),
     * and user_setup_complete is put back. Falls back to `dpm set-device-owner`. Returns (ok, output).
     */
    fun activate(context: Context): Pair<Boolean, String> {
        if (!Priv.available()) return false to context.getString(R.string.daphne_service_not_running)
        val who = component(context)
        val log = StringBuilder()
        val userId = android.os.Process.myUid() / 100000
        val bypassed = runCatching { bypassUserSetupComplete(context, userId) }.getOrDefault(false)
        try {
            runCatching {
                withShellDpm(context) { dpm ->
                    val c = DevicePolicyManager::class.java
                    c.getDeclaredMethod("setActiveAdmin", ComponentName::class.java,
                        Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                        .apply { isAccessible = true }.invoke(dpm, who, true, userId)
                    val ok = when {
                        Build.VERSION.SDK_INT >= 34 -> c.getDeclaredMethod("setDeviceOwner", ComponentName::class.java, Int::class.javaPrimitiveType)
                            .apply { isAccessible = true }.invoke(dpm, who, userId)
                        else -> c.getDeclaredMethod("setDeviceOwner", ComponentName::class.java, String::class.java, Int::class.javaPrimitiveType)
                            .apply { isAccessible = true }.invoke(dpm, who, null, userId)
                    } as? Boolean ?: false
                    log.append("setDeviceOwner: ").append(ok)
                }
            }.onFailure {
                val t = (it as? java.lang.reflect.InvocationTargetException)?.targetException ?: it
                log.append(t.javaClass.simpleName).append(": ").append(t.message)
            }
        } finally {
            if (bypassed) runCatching { restoreUserSetupComplete(context, userId) }
        }
        if (!isOwner(context)) {
            val r = Priv.exec("dpm set-device-owner ${who.flattenToShortString()}")
            if (r != null) log.append("\n").append(r.second)
        }
        val ok = isOwner(context)
        if (ok) DhizukuKeepAlive.ensure(context, "activated")
        return ok to log.toString().trim()
    }

    private fun bypassUserSetupComplete(ctx: Context, userId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        if (Priv.out("settings --user $userId get secure user_setup_complete")?.trim() != "1") return false
        if (!Priv.ok("settings --user $userId put secure user_setup_complete 0")) return false
        refreshUserSetupComplete(ctx, userId)
        Thread.sleep(300)
        return true
    }

    private fun restoreUserSetupComplete(ctx: Context, userId: Int) {
        Priv.exec("settings --user $userId put secure user_setup_complete 1")
        refreshUserSetupComplete(ctx, userId)
    }

    private fun refreshUserSetupComplete(ctx: Context, userId: Int) = runCatching {
        withShellDpm(ctx) { dpm ->
            val c = DevicePolicyManager::class.java
            runCatching {
                c.getDeclaredMethod("forceUpdateUserSetupComplete", Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(dpm, userId)
            }.onFailure {
                c.getDeclaredMethod("forceUpdateUserSetupComplete").apply { isAccessible = true }.invoke(dpm)
            }
        }
    }

    /** Runs [action] on this app's DevicePolicyManager with its binder swapped for Daphne's shell one. */
    private fun withShellDpm(ctx: Context, action: (DevicePolicyManager) -> Unit) {
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        val field = DevicePolicyManager::class.java.getDeclaredField("mService").apply { isAccessible = true }
        val original = field.get(dpm) as android.os.IInterface
        val wrapped = rikka.shizuku.ShizukuBinderWrapper(original.asBinder())
        val proxy = Class.forName("android.app.admin.IDevicePolicyManager\$Stub")
            .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, wrapped)
        synchronized(this) {
            try {
                field.set(dpm, proxy)
                action(dpm)
            } finally {
                runCatching { field.set(dpm, original) }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun deactivate(context: Context): Boolean = runCatching {
        DhizukuKeepAlive.soften(context)
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (dpm.isDeviceOwnerApp(context.packageName)) dpm.clearDeviceOwnerApp(context.packageName)
        else if (Build.VERSION.SDK_INT >= 24 && dpm.isProfileOwnerApp(context.packageName)) dpm.clearProfileOwner(component(context))
        (!isOwner(context)).also { DhizukuKeepAlive.ensure(context, "deactivated") }
    }.getOrDefault(false)
}

/** Answers "<applicationId>.action.REQUEST_DHIZUKU_PERMISSION" from Dhizuku-API clients. */
class DhizukuRequestActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = intent.extras ?: intent.getBundleExtra("bundle")
        val uid = extras?.getInt("uid", -1) ?: -1
        val binder: IBinder? = extras?.getBinder("request_permission_binder")
            ?: intent.getBundleExtra("bundle")?.getBinder("request_permission_binder")
        val listener = binder?.let { IDhizukuRequestPermissionListener.Stub.asInterface(it) }
        fun reply(granted: Boolean) {
            runCatching {
                listener?.onRequestPermission(if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED)
            }
            finish()
        }
        if (uid < 0 || listener == null || !DeviceOwner.isOwner(this)) { reply(false); return }
        if (DhizukuGrants.isGranted(uid, this)) { reply(true); return }
        // Only an app that really talked to the provider may raise a prompt. The provider may have
        // run in a process that has since died (the set is per process), so the launching app,
        // as Android reports it, also counts when it owns that uid.
        val referrerOwnsUid = runCatching {
            val ref = referrer
            ref?.scheme == "android-app" && ref.host != null &&
                packageManager.getPackageUid(ref.host!!, 0) == uid
        }.getOrDefault(false)
        if (uid !in DaphneDhizukuProvider.connectedUids && !referrerOwnsUid) { reply(false); return }

        val pkgs = packageManager.getPackagesForUid(uid).orEmpty()
        val label = pkgs.firstOrNull()?.let { p ->
            runCatching { packageManager.getApplicationInfo(p, 0).loadLabel(packageManager).toString() }.getOrDefault(p)
        } ?: uid.toString()
        val dialog: AlertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.daphne_dhizuku_request_title)
            .setMessage(getString(R.string.daphne_dhizuku_request_message, label))
            .setPositiveButton(R.string.daphne_allow) { _, _ -> DhizukuGrants.setGranted(uid, true, this); reply(true) }
            .setNegativeButton(R.string.daphne_deny) { _, _ -> reply(false) }
            .setCancelable(false)
            .create()
        dialog.show()
    }
}
