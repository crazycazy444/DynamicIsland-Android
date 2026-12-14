package com.example.dynamicisland

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sample items used by the in-app preview and the "try it live" tiles, plus the idle-pill builder. */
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
        progressFn = { 0.4f }, durationMs = 243_000L,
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
        Kind.CHARGE, "Charging", "$level%", compact = "Charging · $level%", progress = level / 100f,
        playing = true, accent = GREEN, detail = "USB · 31.0°C"
    )

    fun payment(): Item = Item(
        Kind.PAYMENT, "M-PESA · KSh 1,500.00", "Sent · Confirmed (sample)", key = "demo-pay",
        compact = "M-PESA · KSh 1,500.00", accent = GREEN, iconId = Ic.WALLET
    )

    fun recording(): Item = Item(
        Kind.RECORDING, "Recording · 0:42", "Screen recording is on", key = "demo-rec",
        compact = "Recording · 0:42", accent = RED, buttons = listOf(Btn("Stop", color = RED) {})
    )

    fun nav(): Item = Item(
        Kind.NAV, "Turn left onto Ngong Road", "400 m · ETA 14:25 · Maps (sample)", key = "demo-nav",
        compact = "400 m · Turn left"
    )

    fun batteryLevel(ctx: Context): Int = BatteryMonitor.read(ctx).level

    /** Placeholder icon buttons for the preview. The real ones are built by the service. */
    fun previewButtons(): List<Btn> = listOf(
        Btn(iconId = Ic.SUN) {}, Btn(iconId = Ic.TIMER) {}, Btn(iconId = Ic.CLOUD) {},
        Btn(iconId = Ic.GRID) {}, Btn(iconId = Ic.MIC) {}, Btn(iconId = Ic.SLIDERS) {}
    )

    /** The always-visible pill. What it shows when collapsed depends on the "idle content" setting. */
    fun idle(ctx: Context, st: Style, buttons: List<Btn>): Item {
        val now = Date()
        val time = android.text.format.DateFormat.getTimeFormat(ctx).format(now)
        val shortDate = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(now)
        val longDate = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
        val b = BatteryMonitor.read(ctx)
        val bolt = if (b.charging) "⚡" else ""
        val compact = when (st.idleContent) {
            1 -> time
            2 -> "$bolt${b.level}%"
            3 -> shortDate
            else -> ""
        }
        return Item(
            Kind.IDLE, time, "$longDate · $bolt${b.level}%",
            key = "idle",
            compact = compact, progress = b.level / 100f,
            buttons = buttons
        )
    }
}
