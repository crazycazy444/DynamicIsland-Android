package com.example.dynamicisland

import android.content.SharedPreferences
import java.util.Calendar

/**
 * Focus mode lives only inside the island. It never changes the system Do Not Disturb setting.
 * While a session is active, notifications from apps that are not on the allowlist are not shown in
 * the island (they still arrive normally in Android). Calls and alarms always show.
 */
class FocusManager(private val prefs: SharedPreferences) {

    companion object {
        val NAMES = listOf("Work", "Study", "Sleep", "Personal")
        /** Sleep blocks every notification, the others only block apps that are not on the allowlist. */
        val BLOCK_ALL = listOf(false, false, true, false)
        val DEFAULT_MIN = listOf(60, 45, 480, 30)
    }

    fun endAt(): Long = prefs.getLong("f_end", 0L)
    fun active(now: Long = System.currentTimeMillis()): Boolean = endAt() > now
    fun profile(): Int = prefs.getInt("f_prof", 0).coerceIn(0, NAMES.size - 1)
    fun remaining(now: Long = System.currentTimeMillis()): Long = (endAt() - now).coerceAtLeast(0L)

    fun start(minutes: Int, profile: Int, now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("f_end", now + minutes * 60_000L).putInt("f_prof", profile)
            .putLong("f_total", minutes * 60_000L).apply()
    }

    fun extend(minutes: Int) {
        prefs.edit().putLong("f_end", endAt() + minutes * 60_000L)
            .putLong("f_total", prefs.getLong("f_total", 0L) + minutes * 60_000L).apply()
    }

    fun stop() {
        prefs.edit().putLong("f_end", 0L).apply()
    }

    /** True if a notification from [pkg] may be shown right now. */
    fun allows(pkg: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!active(now)) return true
        if (BLOCK_ALL[profile()]) return false
        return pkg in (prefs.getStringSet("f_allow", emptySet()) ?: emptySet())
    }

    // ---- schedule: one daily session ----------------------------------------------------

    fun scheduled(): Boolean = prefs.getBoolean("f_sched", false)
    fun schedStart(): Int = prefs.getInt("f_ss", 9 * 60)
    fun schedLen(): Int = prefs.getInt("f_sl", 60)

    /** If the schedule says a session should be running now, returns the minutes left in it. */
    fun scheduledMinutesLeft(cal: Calendar = Calendar.getInstance()): Int {
        if (!scheduled()) return 0
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val s = schedStart()
        val e = (s + schedLen()) % 1440
        if (!Parse.inWindow(now, s, e)) return 0
        return Parse.minutesUntil(now, e).let { if (it == 0) 1440 else it }
    }

    /** Wall-clock time of the next scheduled start, or null if there is no schedule. */
    fun nextStartWall(cal: Calendar = Calendar.getInstance()): Long? {
        if (!scheduled()) return null
        val c = cal.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, schedStart() / 60)
        c.set(Calendar.MINUTE, schedStart() % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= cal.timeInMillis) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun item(now: Long, onEnd: () -> Unit, onMore: () -> Unit): Item {
        val left = remaining(now)
        val total = prefs.getLong("f_total", 0L).coerceAtLeast(1L)
        val name = NAMES[profile()]
        val t = Parse.fmtDuration(left, true)
        return Item(
            Kind.FOCUS, "$name focus · $t", if (BLOCK_ALL[profile()]) "All notifications paused" else "Only allowed apps get through",
            key = "focus", compact = "$name · $t",
            progress = left.toFloat() / total,
            buttons = listOf(
                Btn("End", color = 0xFFFF453A.toInt()) { onEnd() },
                Btn("+10 min") { onMore() }
            )
        )
    }
}
