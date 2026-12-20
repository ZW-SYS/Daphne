package moe.shizuku.manager.daphne.enhance

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import moe.shizuku.manager.R
import moe.shizuku.manager.daphne.Priv
import java.util.concurrent.Executors

/**
 * One foreground service for the three 增强 features that have to keep running:
 *  - 实时帧率悬浮窗 (FPS overlay, SurfaceFlinger frame counter sampled once a second)
 *  - 游戏启动自动满血 (watches the foreground app; boosts while a chosen game is in front)
 *  - 充电上限保护 software mode (toggles the charging node around the chosen limit)
 * It stops itself when none of them is on.
 */
class DaphneBoostService : Service() {

    companion object {
        private const val CHANNEL = "daphne_enhance"
        private const val NOTIFICATION_ID = 0xDA7

        fun refresh(context: Context) {
            val p = Hardware.prefs(context)
            val need = p.getBoolean("fps", false) || p.getBoolean("boost", false) || p.getBoolean("limit_soft", false)
            val i = Intent(context, DaphneBoostService::class.java)
            if (need) {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            } else {
                context.stopService(i)
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var overlay: TextView? = null
    private var lastFrames: Long? = null
    private var lastAt = 0L
    private var boostedPkg: String? = null
    private var chargingPaused = false
    private var running = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.daphne_tab_enhance), NotificationManager.IMPORTANCE_MIN))
        }
        val n: Notification = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(getString(R.string.daphne_enhance_running))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, n)
        tick()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        updateOverlay()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        removeOverlay()
        val pkg = boostedPkg
        if (pkg != null) io.execute { Hardware.boostOff(this, pkg) }
        if (chargingPaused) io.execute { Hardware.findBypass()?.let { Hardware.write(it, false) } }
        io.shutdown()
        super.onDestroy()
    }

    private fun tick() {
        if (!running) return
        val p = Hardware.prefs(this)
        io.execute {
            if (p.getBoolean("fps", false)) sampleFps()
            if (p.getBoolean("boost", false)) checkForeground()
            if (p.getBoolean("limit_soft", false)) checkChargeLimit(p.getInt("limit_value", 80))
        }
        main.postDelayed({ updateOverlay(); tick() }, 1000)
    }

    // ------------------------------------------------------------------ FPS overlay

    private var fpsText = "-- FPS"

    private fun sampleFps() {
        val now = SystemClock.elapsedRealtime()
        val frames = Hardware.frameCount()
        if (frames == null) {
            fpsText = "%.0f Hz".format(Hardware.maxRefreshRate(this))
            return
        }
        val prev = lastFrames
        if (prev != null && now > lastAt) {
            val fps = ((frames - prev) * 1000.0 / (now - lastAt)).coerceIn(0.0, 240.0)
            fpsText = "%.0f FPS".format(fps)
        }
        lastFrames = frames
        lastAt = now
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun updateOverlay() {
        val want = Hardware.prefs(this).getBoolean("fps", false)
        if (!want) { removeOverlay(); return }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java)
        val tv = overlay ?: TextView(this).also { v ->
            v.setTextColor(Color.WHITE)
            v.textSize = 12f
            v.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            v.setPadding(18, 8, 18, 8)
            v.background = GradientDrawable().apply { cornerRadius = 40f; setColor(0xAA1B1B1F.toInt()) }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 120 }
            var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
            v.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = startX + (e.rawX - downX).toInt(); lp.y = startY + (e.rawY - downY).toInt()
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                }
                true
            }
            runCatching { wm.addView(v, lp) }
            overlay = v
        }
        tv.text = fpsText
    }

    private fun removeOverlay() {
        overlay?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeView(v) } }
        overlay = null
    }

    // ------------------------------------------------------------------ game boost

    private fun foregroundPackage(): String? {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 15_000, end)
        var last: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED || e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = e.packageName
        }
        return last
    }

    private fun checkForeground() {
        val fg = foregroundPackage() ?: return
        val games = Hardware.boostApps(this)
        val current = boostedPkg
        if (fg in games && fg != current) {
            if (current == null) Hardware.rememberRefreshRates(this)
            Hardware.boostOn(this, fg)
            boostedPkg = fg
        } else if (fg !in games && current != null && fg != packageName) {
            Hardware.boostOff(this, current)
            boostedPkg = null
        }
    }

    // ------------------------------------------------------------------ charge limit (software)

    private fun checkChargeLimit(limit: Int) {
        val knob = Hardware.findBypass() ?: return
        val level = Hardware.batteryLevel(this)
        if (level < 0) return
        if (!chargingPaused && level >= limit) {
            chargingPaused = Hardware.write(knob, true)
        } else if (chargingPaused && level <= limit - 5) {
            if (Hardware.write(knob, false)) chargingPaused = false
        }
    }
}
