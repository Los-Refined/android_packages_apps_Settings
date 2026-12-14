package com.rising.settings

import android.app.ActivityManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemProperties
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import androidx.preference.PreferenceScreen
import com.android.settings.R
import com.android.settingslib.core.AbstractPreferenceController
import com.android.settingslib.widget.LayoutPreference
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

class RefinedDeviceInfoController(context: Context) : AbstractPreferenceController(context) {

    override fun isAvailable(): Boolean = true

    override fun getPreferenceKey(): String = KEY_BANNER

    override fun displayPreference(screen: PreferenceScreen) {
        super.displayPreference(screen)
        val bannerPref = screen.findPreference<LayoutPreference>(KEY_BANNER) ?: return

        val romVersion = SystemProperties.get("ro.lineage.build.version", "").ifEmpty {
            SystemProperties.get("ro.lineage.display.version", "24.0")
        }

        bannerPref.findViewById<TextView>(R.id.los_refined_rom_title)?.text = "Los-Refined"
        bannerPref.findViewById<TextView>(R.id.los_refined_device_name)?.text =
            "${Build.MODEL} (${Build.DEVICE})"
        bannerPref.findViewById<TextView>(R.id.los_refined_rom_version)?.text = "V$romVersion"

        // Hardware specs (supports ro.los_refined.* overrides with automatic fallbacks)
        bannerPref.findViewById<TextView>(R.id.los_refined_hw_soc)?.text = getSocName()
        bannerPref.findViewById<TextView>(R.id.los_refined_hw_display)?.text = getDisplayInfo()
        bannerPref.findViewById<TextView>(R.id.los_refined_hw_battery)?.text = getBatteryCapacity()
        bannerPref.findViewById<TextView>(R.id.los_refined_hw_camera)?.text = getCameraInfo()

        val (ramLabel, ramPercent) = getRamInfo()
        bannerPref.findViewById<TextView>(R.id.los_refined_ram_text)?.text = ramLabel
        bannerPref.findViewById<ProgressBar>(R.id.los_refined_ram_progress)?.progress = ramPercent

        val (romLabel, romPercent) = getStorageInfo()
        bannerPref.findViewById<TextView>(R.id.los_refined_rom_text)?.text = romLabel
        bannerPref.findViewById<ProgressBar>(R.id.los_refined_rom_progress)?.progress = romPercent
    }

    private fun getProp(vararg keys: String): String {
        for (key in keys) {
            val v = SystemProperties.get(key, "").trim()
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun getSocName(): String {
        val prop = getProp("ro.los_refined.soc")
        if (prop.isNotEmpty()) return prop
        val soc = Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
        return soc ?: SystemProperties.get("ro.board.platform", Build.HARDWARE)
    }

    private fun getDisplayInfo(): String {
        val prop = getProp("ro.los_refined.display")
        if (prop.isNotEmpty()) return prop
        val wm = mContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return "Unknown"
        val bounds = wm.maximumWindowMetrics.bounds
        val hz = try {
            mContext.display?.mode?.refreshRate?.roundToInt() ?: 60
        } catch (_: Throwable) {
            60
        }
        return "${bounds.width()} x ${bounds.height()}, $hz Hz"
    }

    private fun getBatteryCapacity(): String {
        val prop = getProp("ro.los_refined.battery")
        if (prop.isNotEmpty()) return prop
        return try {
            val capacity = com.android.internal.os.PowerProfile(mContext).batteryCapacity
            if (capacity > 0.0) "${capacity.roundToInt()} mAh" else "Unknown"
        } catch (_: Throwable) {
            "Unknown"
        }
    }

    private fun getCameraInfo(): String {
        val prop = getProp("ro.los_refined.camera")
        if (prop.isNotEmpty()) return prop
        return try {
            val cm = mContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return "Unknown"
            val mps = mutableListOf<String>()
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK ||
                    facing == CameraCharacteristics.LENS_FACING_FRONT
                ) {
                    val size = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                    if (size != null) {
                        val mp = ((size.width.toLong() * size.height.toLong()) / 1_000_000.0).roundToInt()
                        if (mp > 0) mps.add("${mp}MP")
                    }
                }
                if (mps.size >= 2) break
            }
            if (mps.isNotEmpty()) mps.joinToString(" + ") else "Unknown"
        } catch (_: Throwable) {
            "Unknown"
        }
    }

    private fun getZramBytes(): Long {
        // /proc/meminfo is readable by appdomain (proc_meminfo) without extra SELinux rules.
        try {
            for (line in File("/proc/meminfo").readLines()) {
                if (line.startsWith("SwapTotal:")) {
                    val kb = line.removePrefix("SwapTotal:")
                        .trim()
                        .split(Regex("\\s+"))
                        .firstOrNull()
                        ?.toLongOrNull()
                    if (kb != null && kb > 0L) return kb * 1024L
                }
            }
        } catch (_: Throwable) {
            // Fall through
        }
        try {
            val diskSize = File("/sys/block/zram0/disksize").readText().trim().toLongOrNull()
            if (diskSize != null && diskSize > 0L) return diskSize
        } catch (_: Throwable) {
            // Fall back to /proc/swaps
        }
        return try {
            File("/proc/swaps").readLines()
                .drop(1)
                .filter { it.contains("zram") }
                .sumOf { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    (parts.getOrNull(2)?.toLongOrNull() ?: 0L) * 1024L
                }
        } catch (_: Throwable) {
            0L
        }
    }

    private fun getRamInfo(): Pair<String, Int> {
        val am = mContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return "Unknown" to 0
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = ceil(memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)).toInt()
        val usedRatio = ((memInfo.totalMem - memInfo.availMem).toDouble() / memInfo.totalMem.toDouble())
        val percent = (usedRatio * 100.0).roundToInt().coerceIn(5, 100)

        val zramBytes = getZramBytes()
        val label = if (zramBytes > 0L) {
            val zramGb = zramBytes / (1024.0 * 1024.0 * 1024.0)
            if (zramGb >= 1.0) {
                val zramStr = if ((zramGb * 10).roundToInt() % 10 == 0) {
                    "${zramGb.roundToInt()}"
                } else {
                    String.format(Locale.US, "%.1f", zramGb)
                }
                "${totalGb}GB + ${zramStr}GB"
            } else {
                val zramMb = (zramBytes / (1024.0 * 1024.0)).roundToInt()
                "${totalGb}GB + ${zramMb}MB"
            }
        } else {
            "${totalGb}GB"
        }
        return label to percent
    }

    private fun getStorageInfo(): Pair<String, Int> {
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalBytes = stat.totalBytes
        val availBytes = stat.availableBytes
        val rawTotalGb = totalBytes / (1024.0 * 1024.0 * 1024.0)
        val availGb = availBytes / (1024.0 * 1024.0 * 1024.0)
        val tiers = listOf(16, 32, 64, 128, 256, 512, 1024)
        val tier = tiers.firstOrNull { it >= rawTotalGb } ?: ceil(rawTotalGb).toInt().coerceAtLeast(1)
        val usedGb = (tier - availGb).coerceAtLeast(0.0)
        val percent = ((usedGb / tier.toDouble()) * 100.0).roundToInt().coerceIn(5, 100)
        return String.format(Locale.US, "%.2f GB / %d GB", usedGb, tier) to percent
    }

    companion object {
        private const val KEY_BANNER = "los_refined_about_banner"
    }
}
