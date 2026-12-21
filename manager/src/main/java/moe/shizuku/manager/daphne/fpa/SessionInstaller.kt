package moe.shizuku.manager.daphne.fpa

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.io.File

/**
 * Install without Daphne's service: a PackageInstaller session, confirmed by the user in Android's UI –
 * or silently when Daphne is the device owner (the platform skips the confirmation for the owner).
 */
object SessionInstaller {
    const val ACTION = "moe.shizuku.privileged.api.FPA_INSTALL_RESULT"

    fun install(ctx: Context, apks: List<File>) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apks.forEachIndexed { i, f ->
                s.openWrite(if (i == 0) "base.apk" else "split_$i.apk", 0, f.length()).use { out ->
                    f.inputStream().use { it.copyTo(out) }; s.fsync(out)
                }
            }
            val intent = Intent(ctx, Receiver::class.java).setAction(ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            } else if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) == PackageInstaller.STATUS_SUCCESS) {
                android.widget.Toast.makeText(context, moe.shizuku.manager.R.string.daphne_owner_install_ok, android.widget.Toast.LENGTH_SHORT).show()
            } else {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                if (msg != null) android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
