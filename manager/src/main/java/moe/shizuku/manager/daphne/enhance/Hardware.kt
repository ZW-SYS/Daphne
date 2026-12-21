/*
 * Daphne – 硬件与体验增强. Everything here runs through Daphne's own privileged service (adb shell
 * uid 2000, or root when started with root). Vendor charging controls are not standardised: each
 * entry below is only offered when it exists on this device AND a write through the service sticks
 * (read back afterwards). Otherwise the UI says "本机不支持".
 */
package moe.shizuku.manager.daphne.enhance

import android.content.Context
import android.os.Build
import moe.shizuku.manager.daphne.Priv

/** A switchable control backed by a sysfs node or a Settings key. */
data class Knob(
    val id: String,
    /** "sysfs" path, or "settings:<namespace>:<key>". */
    val target: String,
    val onValue: String,
    val offValue: String,
    val vendor: String
) {
    val isSettings get() = target.startsWith("settings:")
}

object Hardware {
    private const val PREFS = "daphne_enhance"
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ candidates

    /** "Stop charging the battery while plugged in, keep the phone powered" (bypass / 旁路供电). */
    val BYPASS = listOf(
        Knob("qcom_batt_chg", "/sys/class/power_supply/battery/battery_charging_enabled", "0", "1", "Qualcomm (Xiaomi/Redmi/POCO/…)"),
        Knob("qcom_chg_en", "/sys/class/power_supply/battery/charging_enabled", "0", "1", "Qualcomm generic"),
        Knob("xiaomi_bypass", "/sys/class/qcom-battery/bypass_charging", "1", "0", "Xiaomi HyperOS (game turbo kernels)"),
        Knob("oplus_mmi", "/sys/class/oplus_chg/battery/mmi_charging_enable", "0", "1", "OPPO / OnePlus / realme"),
        Knob("oppo_mmi", "/sys/class/power_supply/battery/mmi_charging_enable", "0", "1", "OPPO (older ColorOS)"),
        Knob("samsung_slate", "/sys/class/power_supply/battery/batt_slate_mode", "1", "0", "Samsung"),
        Knob("huawei_charger", "/sys/class/hw_power/charger/charge_data/enable_charger", "0", "1", "Huawei / Honor"),
        Knob("vivo_mtk_bypass", "/sys/devices/platform/charger/bypass_charger", "1", "0", "vivo / iQOO (MTK)"),
        Knob("mtk_cmd", "/proc/mtk_battery_cmd/current_cmd", "0 1", "0 0", "MediaTek generic"),
        Knob("google_chg_disable", "/sys/devices/platform/google,charger/charge_disable", "1", "0", "Google Pixel"),
    )

    /** Percent-based charge limit nodes: the value written is the limit itself (e.g. 80). */
    val LIMIT_SYSFS = listOf(
        "/sys/class/power_supply/battery/charge_control_end_threshold",
        "/sys/class/power_supply/battery/charge_stop_level",
        "/sys/class/power_supply/battery/batt_full_capacity",
        "/sys/devices/platform/google,charger/charge_stop_level",
    )

    /** Vendor "protect battery" settings – only offered when the key already exists on the device. */
    val LIMIT_SETTINGS = listOf(
        Knob("samsung_protect", "settings:global:protect_battery", "1", "0", "Samsung (85%)"),
        Knob("xiaomi_night", "settings:system:night_charging", "1", "0", "Xiaomi (80%)"),
        Knob("pixel_opt", "settings:secure:charge_optimization_mode", "1", "0", "Pixel (80%)"),
    )

    // ------------------------------------------------------------------ probing

    private fun settingsGet(ns: String, key: String): String? =
        Priv.out("settings get $ns $key")?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    fun exists(k: Knob): Boolean = if (k.isSettings) {
        val (_, ns, key) = k.target.split(':')
        settingsGet(ns, key) != null
    } else Priv.ok("test -e ${Priv.q(k.target)}")

    fun writable(path: String): Boolean = Priv.ok("test -w ${Priv.q(path)}")

    fun read(k: Knob): String? = if (k.isSettings) {
        val (_, ns, key) = k.target.split(':'); settingsGet(ns, key)
    } else Priv.out("cat ${Priv.q(k.target)}")?.trim()

    /** Writes and reads back. */
    fun write(k: Knob, on: Boolean): Boolean {
        val v = if (on) k.onValue else k.offValue
        return if (k.isSettings) {
            val (_, ns, key) = k.target.split(':')
            Priv.ok("settings put $ns $key ${Priv.q(v)}") && settingsGet(ns, key) == v
        } else {
            Priv.ok("echo ${Priv.q(v)} > ${Priv.q(k.target)}") && read(k)?.startsWith(v.split(' ')[0]) == true
        }
    }

    fun findBypass(): Knob? = BYPASS.firstOrNull { !it.isSettings && Priv.ok("test -e ${Priv.q(it.target)}") && writable(it.target) }

    /** Present but not writable (typical without root) – used to explain why. */
    fun bypassPresentButLocked(): Boolean = BYPASS.any { Priv.ok("test -e ${Priv.q(it.target)}") } && findBypass() == null

    fun findLimitSysfs(): String? = LIMIT_SYSFS.firstOrNull { Priv.ok("test -e ${Priv.q(it)}") && writable(it) }
    fun findLimitSetting(): Knob? = LIMIT_SETTINGS.firstOrNull { exists(it) }

    fun batteryLevel(ctx: Context): Int {
        val i = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val l = i?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = i?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (l < 0) -1 else l * 100 / s
    }

    // ------------------------------------------------------------------ outdoor (户外高亮)

    fun setOutdoor(ctx: Context, on: Boolean): Boolean {
        val p = prefs(ctx)
        return if (on) {
            p.edit()
                .putString("outdoor_prev_mode", Priv.out("settings get system screen_brightness_mode")?.trim())
                .putString("outdoor_prev_level", Priv.out("settings get system screen_brightness")?.trim())
                .apply()
            val ok = Priv.ok("settings put system screen_brightness_mode 0") &&
                Priv.ok("settings put system screen_brightness 255")
            // Android 12+ also has a float brightness path; best effort.
            Priv.exec("cmd display set-brightness 1.0")
            // Xiaomi/HyperOS "阳光模式" when the key exists.
            if (settingsGet("system", "sunlight_mode") != null) Priv.exec("settings put system sunlight_mode 1")
            ok
        } else {
            val mode = p.getString("outdoor_prev_mode", null)?.takeIf { it != "null" } ?: "1"
            val lvl = p.getString("outdoor_prev_level", null)?.takeIf { it != "null" } ?: "128"
            if (settingsGet("system", "sunlight_mode") != null) Priv.exec("settings put system sunlight_mode 0")
            Priv.ok("settings put system screen_brightness $lvl") && Priv.ok("settings put system screen_brightness_mode $mode")
        }
    }

    // ------------------------------------------------------------------ game boost (游戏启动自动满血)

    fun maxRefreshRate(ctx: Context): Float = runCatching {
        val dm = ctx.getSystemService(android.hardware.display.DisplayManager::class.java)
        dm.getDisplay(0).supportedModes.maxOf { it.refreshRate }
    }.getOrDefault(60f)

    fun boostOn(ctx: Context, pkg: String) {
        val rr = maxRefreshRate(ctx)
        val q = Priv.q(pkg)
        val sb = StringBuilder()
        if (Build.VERSION.SDK_INT >= 31) {
            sb.append("cmd power set-fixed-performance-mode-enabled true; ")
            sb.append("cmd game mode performance $q; ")
        }
        sb.append("settings put system min_refresh_rate $rr; settings put system peak_refresh_rate $rr; ")
        // Keep the app in the active standby bucket and off the battery restrictions while playing.
        sb.append("am set-standby-bucket $q active; cmd deviceidle whitelist +$pkg")
        Priv.exec(sb.toString())
    }

    fun boostOff(ctx: Context, pkg: String?) {
        val p = prefs(ctx)
        val minRr = p.getString("boost_prev_min_rr", null)
        val peakRr = p.getString("boost_prev_peak_rr", null)
        val sb = StringBuilder()
        if (Build.VERSION.SDK_INT >= 31) {
            sb.append("cmd power set-fixed-performance-mode-enabled false; ")
            if (pkg != null) sb.append("cmd game mode standard ${Priv.q(pkg)}; ")
        }
        sb.append(if (minRr == null || minRr == "null") "settings delete system min_refresh_rate; " else "settings put system min_refresh_rate $minRr; ")
        sb.append(if (peakRr == null || peakRr == "null") "settings delete system peak_refresh_rate" else "settings put system peak_refresh_rate $peakRr")
        Priv.exec(sb.toString())
    }

    fun rememberRefreshRates(ctx: Context) {
        prefs(ctx).edit()
            .putString("boost_prev_min_rr", Priv.out("settings get system min_refresh_rate")?.trim())
            .putString("boost_prev_peak_rr", Priv.out("settings get system peak_refresh_rate")?.trim())
            .apply()
    }

    fun boostApps(ctx: Context): Set<String> = prefs(ctx).getStringSet("boost_apps", emptySet()).orEmpty()
    fun setBoostApps(ctx: Context, s: Set<String>) = prefs(ctx).edit().putStringSet("boost_apps", s).apply()

    // ------------------------------------------------------------------ FPS

    /**
     * SurfaceFlinger transaction 1013 returns the number of frames it has composed so far; two
     * samples a second apart give the FPS of whatever is on screen. Shell is allowed to call it on
     * most builds; when it is not, null.
     */
    fun frameCount(): Long? {
        val out = Priv.out("service call SurfaceFlinger 1013") ?: return null
        val m = Regex("Parcel\\(\\s*([0-9a-fA-F]{8})").find(out) ?: return null
        return m.groupValues[1].toLongOrNull(16)
    }

    // ------------------------------------------------------------------ device

    val brand: String get() = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
    val isHuaweiOrHonor: Boolean get() = brand.contains("huawei") || brand.contains("honor") || brand.contains("hihonor")

    fun romName(): String {
        fun prop(k: String) = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, k) as String
        }.getOrDefault("")
        return when {
            prop("ro.build.version.magic").isNotEmpty() -> "MagicOS " + prop("ro.build.version.magic")
            prop("hw_sc.build.platform.version").isNotEmpty() -> "HarmonyOS " + prop("hw_sc.build.platform.version")
            prop("ro.build.version.emui").isNotEmpty() -> prop("ro.build.version.emui")
            prop("ro.mi.os.version.name").isNotEmpty() -> "HyperOS " + prop("ro.mi.os.version.name")
            prop("ro.miui.ui.version.name").isNotEmpty() -> "MIUI " + prop("ro.miui.ui.version.name")
            prop("ro.build.version.opporom").isNotEmpty() -> "ColorOS " + prop("ro.build.version.opporom")
            prop("ro.vivo.os.version").isNotEmpty() -> "OriginOS/FuntouchOS " + prop("ro.vivo.os.version")
            prop("ro.build.version.oneui").isNotEmpty() -> "One UI " + prop("ro.build.version.oneui")
            else -> "Android " + Build.VERSION.RELEASE
        }
    }
}
