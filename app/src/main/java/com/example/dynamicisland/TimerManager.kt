package com.example.dynamicisland

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Several countdown timers plus one stopwatch with laps. Times are kept as wall-clock timestamps, so they
 * stay correct while the phone sleeps and after the island service restarts. State is saved to preferences
 * only when something changes (start, pause, resume, remove), never on every tick.
 */
class TimerManager(private val prefs: SharedPreferences) {

    enum class State { RUNNING, PAUSED, DONE }

    class Entry(
        val id: Long,
        var label: String,
        var totalMs: Long,
        var state: State,
        /** RUNNING: wall-clock time when it ends. */
        var endAt: Long,
        /** PAUSED: time left. */
        var leftMs: Long
    ) {
        fun remaining(now: Long): Long = when (state) {
            State.RUNNING -> (endAt - now).coerceAtLeast(0L)
            State.PAUSED -> leftMs
            State.DONE -> 0L
        }
    }

    val timers = ArrayList<Entry>()

    // stopwatch
    var swRunning = false
        private set
    private var swStartAt = 0L
    private var swAccum = 0L
    val laps = ArrayList<Long>()

    init {
        load()
    }

    // ---- countdowns ---------------------------------------------------------------------

    fun add(ms: Long, label: String, now: Long = System.currentTimeMillis()): Entry {
        var id = now
        while (timers.any { it.id == id }) id++
        val e = Entry(id, label, ms, State.RUNNING, now + ms, ms)
        timers.add(e)
        save()
        return e
    }

    fun find(id: Long): Entry? = timers.firstOrNull { it.id == id }

    fun pause(id: Long, now: Long = System.currentTimeMillis()) {
        val e = find(id) ?: return
        if (e.state != State.RUNNING) return
        e.leftMs = e.remaining(now)
        e.state = State.PAUSED
        save()
    }

    fun resume(id: Long, now: Long = System.currentTimeMillis()) {
        val e = find(id) ?: return
        if (e.state != State.PAUSED) return
        e.endAt = now + e.leftMs
        e.state = State.RUNNING
        save()
    }

    fun addTime(id: Long, ms: Long, now: Long = System.currentTimeMillis()) {
        val e = find(id) ?: return
        e.totalMs += ms
        if (e.state == State.RUNNING) e.endAt += ms else e.leftMs += ms
        save()
    }

    fun remove(id: Long) {
        if (timers.removeAll { it.id == id }) save()
    }

    fun reset(id: Long, now: Long = System.currentTimeMillis()) {
        val e = find(id) ?: return
        e.state = State.RUNNING
        e.endAt = now + e.totalMs
        e.leftMs = e.totalMs
        save()
    }

    /** Marks finished timers as DONE and returns them. */
    fun collectFinished(now: Long = System.currentTimeMillis()): List<Entry> {
        val done = timers.filter { it.state == State.RUNNING && it.endAt <= now }
        if (done.isEmpty()) return done
        for (e in done) e.state = State.DONE
        save()
        return done
    }

    fun anyRunning(): Boolean = timers.any { it.state == State.RUNNING } || swRunning

    /** Wall-clock time of the next countdown to finish, for scheduling an alarm. */
    fun nextEnd(): Long? = timers.filter { it.state == State.RUNNING }.minOfOrNull { it.endAt }

    // ---- stopwatch ----------------------------------------------------------------------

    fun swElapsed(now: Long = System.currentTimeMillis()): Long =
        if (swRunning) swAccum + (now - swStartAt) else swAccum

    val swActive: Boolean get() = swRunning || swAccum > 0L

    fun swStart(now: Long = System.currentTimeMillis()) {
        if (swRunning) return
        swRunning = true
        swStartAt = now
        save()
    }

    fun swPause(now: Long = System.currentTimeMillis()) {
        if (!swRunning) return
        swAccum += now - swStartAt
        swRunning = false
        save()
    }

    fun swLap(now: Long = System.currentTimeMillis()) {
        if (!swRunning) return
        laps.add(swElapsed(now))
        if (laps.size > 50) laps.removeAt(0)
        save()
    }

    fun swReset() {
        swRunning = false
        swAccum = 0L
        swStartAt = 0L
        laps.clear()
        save()
    }

    // ---- persistence --------------------------------------------------------------------

    fun save() {
        val arr = JSONArray()
        for (e in timers) {
            arr.put(JSONObject().put("id", e.id).put("l", e.label).put("t", e.totalMs)
                .put("s", e.state.name).put("e", e.endAt).put("r", e.leftMs))
        }
        val sw = JSONObject().put("run", swRunning).put("at", swStartAt).put("acc", swAccum)
            .put("laps", JSONArray(laps))
        prefs.edit().putString("tm_timers", arr.toString()).putString("tm_sw", sw.toString()).apply()
    }

    private fun load() {
        try {
            val arr = JSONArray(prefs.getString("tm_timers", "[]"))
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                timers.add(Entry(o.getLong("id"), o.getString("l"), o.getLong("t"),
                    State.valueOf(o.getString("s")), o.getLong("e"), o.getLong("r")))
            }
            val sw = JSONObject(prefs.getString("tm_sw", "{}") ?: "{}")
            swRunning = sw.optBoolean("run", false)
            swStartAt = sw.optLong("at", 0L)
            swAccum = sw.optLong("acc", 0L)
            val l = sw.optJSONArray("laps")
            if (l != null) for (k in 0 until l.length()) laps.add(l.getLong(k))
        } catch (e: Exception) {
            timers.clear()
            laps.clear()
        }
    }
}
