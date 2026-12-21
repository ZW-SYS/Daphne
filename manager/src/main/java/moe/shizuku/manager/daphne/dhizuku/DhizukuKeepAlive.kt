/*
 * Daphne – Dhizuku 守护 (keep-alive), GPL-3.0.
 *
 * A Dhizuku client holds a binder that lives in Daphne's process. When Daphne is swiped from
 * recents the process becomes "cached": Android 12+ freezes cached processes after a short delay
 * and OEM task killers kill them, and a frozen/dead process is a dead binder – the client keeps its
 * grant but every call fails until it asks again (older Dhizuku-API clients never ask again).
 *
 * Same answer as the original Dhizuku app (iamr0s/Dhizuku, GPL-3.0, server/DaemonService.kt): while
 * Daphne is the device/profile owner, keep a low-importance foreground service, started on app
 * start, on boot (also before the first unlock), after an update and whenever a client connects.
 * On top of that, as device owner Daphne puts itself on the "user control disabled" list
 * (DevicePolicyManager.setUserControlDisabledPackages, API 30+: no force stop, no clearing data,
 * exempt from app standby restrictions), and through its own shell/root service whitelists itself
 * from Doze, allows background running and pins its standby bucket – the same commands FPA's
 * daemon uses to keep its manager alive.
 */
package moe.shizuku.manager.daphne.dhizuku

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import moe.shizuku.manager.MainActivity
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.Priv
import moe.shizuku.manager.utils.createChannelCompat
import java.util.concurrent.atomic.AtomicBoolean

object DhizukuKeepAlive {
    private const val TAG = "DaphneDhizukuKeep"
    private const val PREFS = "daphne_dhizuku_keepalive"
    private const val KEY = "enabled"

    private fun prefs(ctx: Context) = (ctx.applicationContext ?: ctx).let {
        if (it.isDeviceProtectedStorage) it else it.createDeviceProtectedStorageContext()
    }.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Default on: losing Dhizuku a minute after leaving the app is the bug this exists for. */
    fun isEnabled(ctx: Context) = runCatching { prefs(ctx).getBoolean(KEY, true) }.getOrDefault(true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY, on).apply()
        ensure(ctx, "toggle")
    }

    val serviceRunning = AtomicBoolean(false)
    private val hardened = AtomicBoolean(false)

    /** Starts or stops the service to match "owner && enabled". Cheap; safe from any component. */
    fun ensure(ctx: Context, reason: String) {
        val app = ctx.applicationContext ?: ctx
        val want = DeviceOwner.isOwner(app) && isEnabled(app)
        if (want) {
            if (!serviceRunning.get()) {
                Log.i(TAG, "start ($reason)")
                // Device and profile owners are exempt from the background foreground-service start
                // restriction, so this works from boot, from a provider call and from the app.
                runCatching { ContextCompat.startForegroundService(app, Intent(app, DhizukuKeepAliveService::class.java)) }
                    .onFailure { Log.w(TAG, "startForegroundService", it) }
            }
            if (hardened.compareAndSet(false, true)) Thread({ harden(app) }, "daphne-dhizuku-harden").start()
        } else if (serviceRunning.get()) {
            runCatching { app.stopService(Intent(app, DhizukuKeepAliveService::class.java)) }
        }
    }

    /** Called again when Daphne's privileged service comes up (the shell part needs it). */
    fun onServiceAvailable(ctx: Context) {
        if (DeviceOwner.isOwner(ctx) && isEnabled(ctx)) Thread({ harden(ctx) }, "daphne-dhizuku-harden").start()
    }

    /** Best effort; every step is independent. Returns a short report for the UI. */
    fun harden(ctx: Context): String {
        val pkg = ctx.packageName
        val out = StringBuilder()
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            if (dpm.isDeviceOwnerApp(pkg)) {
                val admin = DeviceOwner.component(ctx)
                val cur = dpm.getUserControlDisabledPackages(admin)
                if (pkg !in cur) dpm.setUserControlDisabledPackages(admin, cur + pkg)
                out.append("userControlDisabled ✓\n")
            }
        }.onFailure { out.append("userControlDisabled ✗ ${it.message}\n") }
        if (Priv.available()) {
            listOf(
                "cmd deviceidle whitelist +$pkg",
                "cmd appops set $pkg RUN_IN_BACKGROUND allow",
                "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
                "am set-standby-bucket $pkg active"
            ).forEach { c ->
                val r = Priv.exec(c, 15)
                out.append(if (r?.first == 0) "✓ " else "✗ ").append(c).append('\n')
            }
        } else out.append("shell: service not running\n")
        Log.i(TAG, out.toString())
        return out.toString().trim()
    }

    /** The undo of [harden], when the user switches the keep-alive off or gives up ownership. */
    fun soften(ctx: Context) {
        val pkg = ctx.packageName
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            if (dpm.isDeviceOwnerApp(pkg)) {
                val admin = DeviceOwner.component(ctx)
                dpm.setUserControlDisabledPackages(admin, dpm.getUserControlDisabledPackages(admin) - pkg)
            }
        }
        hardened.set(false)
    }
}

class DhizukuKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DhizukuKeepAlive.serviceRunning.set(true)
        getSystemService(NotificationManager::class.java).createChannelCompat(
            CHANNEL_ID, getString(R.string.daphne_dhizuku_keep_channel), NotificationManager.IMPORTANCE_LOW, showBadge = false
        )
        val n = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!DeviceOwner.isOwner(this) || !DhizukuKeepAlive.isEnabled(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        DhizukuKeepAlive.serviceRunning.set(false)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(getString(R.string.daphne_dhizuku_keep_title))
            .setContentText(getString(R.string.daphne_dhizuku_keep_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "daphne_dhizuku_keepalive"
        private const val NOTIFICATION_ID = 14102
    }
}

/** Boot (also before the first unlock), app update and owner changes. */
class DhizukuKeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DhizukuKeepAlive.ensure(context, intent.action ?: "broadcast")
    }
}
