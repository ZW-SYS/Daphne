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

/** Which apps may use Daphne as their Dhizuku server. Device-protected, so it works before unlock. */
object DhizukuGrants {
    private const val FILE = "daphne_dhizuku_grants"
    private const val KEY = "granted"

    private val prefs: SharedPreferences
        get() = ShizukuApplication.appContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun entry(pkg: String, uid: Int): String {
        val installed = runCatching {
            ShizukuApplication.appContext.packageManager.getPackageInfo(pkg, 0).firstInstallTime
        }.getOrDefault(-1L)
        return "$uid:$pkg:$installed"
    }

    fun isGranted(uid: Int): Boolean {
        val pkgs = ShizukuApplication.appContext.packageManager.getPackagesForUid(uid) ?: return false
        val set = prefs.getStringSet(KEY, emptySet()).orEmpty()
        return pkgs.any { entry(it, uid) in set }
    }

    @Synchronized
    fun setGranted(uid: Int, granted: Boolean) {
        val pkgs = ShizukuApplication.appContext.packageManager.getPackagesForUid(uid) ?: return
        val set = prefs.getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        if (granted) pkgs.forEach { set.add(entry(it, uid)) }
        else set.removeAll { it.startsWith("$uid:") }
        prefs.edit().putStringSet(KEY, set).commit()
    }

    fun grantedUids(): Set<Int> =
        prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { it.substringBefore(':').toIntOrNull() }.toSet()
}

class DaphneDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, R.string.daphne_dhizuku_admin_enabled, Toast.LENGTH_SHORT).show()
    }
}

class DaphneDhizukuService(context: Context, admin: ComponentName, client: IDhizukuClient?) :
    DhizukuService(context, admin, client) {
    override fun checkCallingPermission(func: String?, callingUid: Int, callingPid: Int): Boolean =
        DhizukuGrants.isGranted(callingUid)
}

class DaphneDhizukuProvider : DhizukuProvider() {
    override fun onCreateService(client: IDhizukuClient?): DhizukuService? {
        val ctx = context ?: return null
        if (!DeviceOwner.isOwner(ctx)) return null
        return DaphneDhizukuService(ctx, DeviceOwner.component(ctx), client)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        connectedUids.add(Binder.getCallingUid())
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

    /** `dpm set-device-owner` through Daphne's own privileged service. Returns (ok, output). */
    fun activate(context: Context): Pair<Boolean, String> {
        val flat = component(context).flattenToShortString()
        val r = Priv.exec("dpm set-device-owner $flat")
        return (isOwner(context)) to (r?.second ?: context.getString(R.string.daphne_service_not_running))
    }

    @Suppress("DEPRECATION")
    fun deactivate(context: Context): Boolean = runCatching {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (dpm.isDeviceOwnerApp(context.packageName)) dpm.clearDeviceOwnerApp(context.packageName)
        else if (Build.VERSION.SDK_INT >= 24 && dpm.isProfileOwnerApp(context.packageName)) dpm.clearProfileOwner(component(context))
        !isOwner(context)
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
        if (DhizukuGrants.isGranted(uid)) { reply(true); return }
        if (uid !in DaphneDhizukuProvider.connectedUids) { reply(false); return }

        val pkgs = packageManager.getPackagesForUid(uid).orEmpty()
        val label = pkgs.firstOrNull()?.let { p ->
            runCatching { packageManager.getApplicationInfo(p, 0).loadLabel(packageManager).toString() }.getOrDefault(p)
        } ?: uid.toString()
        val dialog: AlertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.daphne_dhizuku_request_title)
            .setMessage(getString(R.string.daphne_dhizuku_request_message, label))
            .setPositiveButton(R.string.daphne_allow) { _, _ -> DhizukuGrants.setGranted(uid, true); reply(true) }
            .setNegativeButton(R.string.daphne_deny) { _, _ -> reply(false) }
            .setCancelable(false)
            .create()
        dialog.show()
    }
}
