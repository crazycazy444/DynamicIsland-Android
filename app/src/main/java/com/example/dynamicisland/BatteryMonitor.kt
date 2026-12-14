package com.example.dynamicisland

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** A snapshot of the battery. Reads the sticky battery broadcast, so it never polls. */
class BatteryInfo(
    val level: Int,
    val charging: Boolean,
    val full: Boolean,
    val source: String,
    /** Degrees Celsius, or null if the phone does not report it. */
    val tempC: Float?,
    /** Milliseconds until full, or null when Android cannot give a reliable figure. */
    val remainMs: Long?
) {
    fun detail(): String {
        val parts = ArrayList<String>()
        if (charging && source.isNotEmpty()) parts.add(source)
        if (tempC != null) parts.add("%.1f°C".format(tempC))
        if (charging && remainMs != null && remainMs > 0) parts.add(remainText(remainMs))
        return parts.joinToString(" · ")
    }

    private fun remainText(ms: Long): String {
        val m = (ms / 60_000L).toInt().coerceAtLeast(1)
        return if (m >= 60) "${m / 60} h ${m % 60} min to full" else "$m min to full"
    }
}

object BatteryMonitor {

    fun read(ctx: Context): BatteryInfo {
        val b: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawLevel = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (rawLevel < 0 || scale <= 0) 0 else rawLevel * 100 / scale
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val full = status == BatteryManager.BATTERY_STATUS_FULL
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || full
        val plugged = b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val source = when {
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "Wireless"
            plugged and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "AC charger"
            plugged and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "USB"
            plugged != 0 -> "Dock"
            else -> ""
        }
        val t = b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val temp = if (t == Int.MIN_VALUE || t <= 0) null else t / 10f

        // Android's own estimate. -1 means it does not know, and then we show nothing.
        var remain: Long? = null
        if (charging && !full) {
            try {
                val bm = ctx.getSystemService(BatteryManager::class.java)
                val r = bm.computeChargeTimeRemaining()
                if (r > 0) remain = r
            } catch (e: Exception) {
            }
        }
        return BatteryInfo(level, charging, full, source, temp, remain)
    }

    /** Builds the charging card. Colour follows the "Charging style" setting. */
    fun item(ctx: Context, info: BatteryInfo, styleChoice: Int, themeAccent: Int, title: String? = null): Item {
        val accent = when (styleChoice) {
            1 -> 0xFF0A84FF.toInt()
            2 -> when {
                info.level <= 20 -> 0xFFFF453A.toInt()
                info.level <= 50 -> 0xFFFF9F0A.toInt()
                else -> 0xFF30D158.toInt()
            }
            3 -> if (themeAccent != 0) themeAccent else 0xFF30D158.toInt()
            else -> 0xFF30D158.toInt()
        }
        val head = title ?: when {
            info.full -> "Fully charged"
            info.charging -> "Charging"
            else -> "Battery"
        }
        val detail = info.detail()
        return Item(
            Kind.CHARGE, head, "${info.level}%",
            key = "batt",
            compact = "$head · ${info.level}%",
            progress = info.level / 100f,
            playing = info.charging && !info.full,
            accent = accent,
            detail = detail
        )
    }
}
