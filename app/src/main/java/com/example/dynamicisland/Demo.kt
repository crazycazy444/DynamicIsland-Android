package com.example.dynamicisland

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sample items used by the in-app preview and the "test" buttons, plus the idle-pill builder. */
object Demo {

    private val RED = 0xFFFF453A.toInt()
    private val GREEN = 0xFF30D158.toInt()

    fun notif(): Item = Item(
        Kind.NOTIF, "Alex", "Are we still on for tonight?",
        pkg = "demo", badge = 2,
        compact = "Alex · Are we still on for tonight?",
        buttons = listOf(Btn("Reply") {}, Btn("Mark read") {})
    )

    fun media(): Item = Item(
        Kind.MEDIA, "Midnight City", "M83",
        compact = "Midnight City · M83", playing = true,
        progressFn = { 0.4f },
        buttons = listOf(
            Btn(glyph = Glyph.PREV) {}, Btn(glyph = Glyph.PAUSE) {}, Btn(glyph = Glyph.NEXT) {}
        )
    )

    fun call(onDone: () -> Unit = {}): Item = Item(
        Kind.CALL, "Mum", "Incoming call", key = "demo-call",
        compact = "Mum · Incoming call",
        buttons = listOf(
            Btn("Decline", color = RED) { onDone() },
            Btn("Answer", color = GREEN) { onDone() }
        )
    )

    fun timer(): Item = Item(
        Kind.TIMER, "4:32", "Timer", compact = "4:32", progress = 0.6f,
        buttons = listOf(Btn("Cancel", color = RED) {}, Btn("+1 min") {})
    )

    fun charge(level: Int = 78): Item = Item(
        Kind.CHARGE, "Charging", "$level%", compact = "Charging · $level%", progress = level / 100f
    )

    fun batteryLevel(ctx: Context): Int {
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val l = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (l < 0 || s <= 0) 0 else l * 100 / s
    }

    private fun isCharging(ctx: Context): Boolean {
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val st = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    }

    /** The always-visible pill. What it shows when collapsed depends on the "idle content" setting. */
    fun idle(
        ctx: Context, st: Style, torchOn: Boolean,
        onTorch: () -> Unit, onTimer: () -> Unit, onSettings: () -> Unit,
        onCapture: (() -> Unit)? = null
    ): Item {
        val now = Date()
        val time = android.text.format.DateFormat.getTimeFormat(ctx).format(now)
        val shortDate = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(now)
        val longDate = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
        val level = batteryLevel(ctx)
        val bolt = if (isCharging(ctx)) "⚡" else ""
        val compact = when (st.idleContent) {
            1 -> time
            2 -> "$bolt$level%"
            3 -> shortDate
            else -> ""
        }
        val btns = ArrayList<Btn>()
        btns.add(Btn(if (torchOn) "Torch off" else "Torch") { onTorch() })
        btns.add(Btn("Timer") { onTimer() })
        if (onCapture != null) btns.add(Btn("Capture") { onCapture() })
        btns.add(Btn("Settings") { onSettings() })
        return Item(
            Kind.IDLE, time, "$longDate · $bolt$level%",
            compact = compact, progress = level / 100f,
            buttons = btns
        )
    }
}
