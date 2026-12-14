package com.example.dynamicisland

/**
 * Pure logic with no Android classes, so it can be unit-tested on a computer.
 * Everything here works on text that is already on the device. Nothing is sent anywhere.
 */
object Parse {

    // ---- time ---------------------------------------------------------------------------

    fun fmtDuration(ms: Long, roundUp: Boolean): String {
        val s = (if (roundUp) (ms + 999) / 1000 else ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    fun fmtMinuteOfDay(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

    /** True when [now] (minutes since midnight) is inside the window, which may cross midnight. */
    fun inWindow(now: Int, start: Int, end: Int): Boolean =
        if (start <= end) now in start until end else (now >= start || now < end)

    /** Minutes until [start] (minutes of day) next happens. 0 means right now. */
    fun minutesUntil(now: Int, start: Int): Int = ((start - now) % 1440 + 1440) % 1440

    // ---- sensitive text -----------------------------------------------------------------

    private val SENSITIVE = Regex(
        "(?i)(\\botp\\b|one[- ]time|verification code|\\bpin\\b|password|passcode|\\bcvv\\b|security code|\\b\\d{4,8}\\b.{0,20}(is your|code))"
    )
    private val CARD = Regex("\\b(?:\\d[ -]?){13,19}\\b")

    /** Used to keep OTPs, PINs, passwords and card numbers out of clipboard history and payment pop-ups. */
    fun looksSensitive(text: String): Boolean = SENSITIVE.containsMatchIn(text) || CARD.containsMatchIn(text)

    // ---- payments (M-Pesa and wallets) --------------------------------------------------

    enum class PayState { CONFIRMED, UNCONFIRMED, FAILED }

    class Payment(val amount: String?, val summary: String, val state: PayState, val direction: String)

    private val AMOUNT = Regex("(?i)\\b(?:ksh|kes)\\.?\\s?([0-9]{1,3}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)")
    private val CONFIRM = Regex("(?i)\\b(confirmed|successful(?:ly)?|approved|completed)\\b")
    private val FAIL = Regex("(?i)\\b(failed|declined|not confirmed|unsuccessful|insufficient|cancelled|canceled)\\b")
    private val MPESA_CODE = Regex("^[A-Z0-9]{10}\\s+(?:Confirmed|confirmed)")

    fun parseAmount(text: String): String? {
        val m = AMOUNT.find(text) ?: return null
        return "KSh " + m.groupValues[1]
    }

    fun isMpesa(text: String): Boolean = text.contains("m-pesa", true) || MPESA_CODE.containsMatchIn(text.trim())

    /**
     * Reads a payment notification. It never claims success unless the text itself says "Confirmed".
     * Returns null if the text looks like it holds a PIN/OTP, so those are never displayed.
     */
    fun parsePayment(text: String): Payment? {
        if (SENSITIVE.containsMatchIn(text.replace(MPESA_CODE, ""))) return null
        val failed = FAIL.containsMatchIn(text)
        val confirmed = !failed && CONFIRM.containsMatchIn(text)
        val low = text.lowercase()
        val dir = when {
            low.contains("you have received") || low.contains("received") -> "Received"
            low.contains("sent to") || low.contains("paid to") || low.contains("you bought") -> "Sent"
            low.contains("withdraw") -> "Withdrawal"
            low.contains("airtime") -> "Airtime"
            else -> "Payment"
        }
        val first = text.trim().split(Regex("(?<=[.!?])\\s+(?=[A-Z])")).firstOrNull().orEmpty()
        val summary = first.replace(MPESA_CODE, "").trim().trim('.').take(90)
        return Payment(parseAmount(text), summary, when { failed -> PayState.FAILED; confirmed -> PayState.CONFIRMED; else -> PayState.UNCONFIRMED }, dir)
    }

    // ---- navigation ---------------------------------------------------------------------

    class Nav(val instruction: String, val distance: String?, val eta: String?)

    private val DIST = Regex("(?i)\\b(\\d+(?:[.,]\\d+)?\\s?(?:km|mi|m|ft|yd))\\b")
    private val ETA = Regex("(?i)\\b(\\d{1,2}:\\d{2}\\s?(?:am|pm)?)\\b")

    fun parseNav(title: String, text: String): Nav {
        val both = "$title $text"
        val distance = DIST.find(both)?.groupValues?.get(1)
        val eta = ETA.find(both)?.groupValues?.get(1)
        val instruction = text.ifBlank { title }
        return Nav(instruction, distance, eta)
    }

    // ---- screen recording ---------------------------------------------------------------

    private val RECORDING = Regex("(?i)screen\\s*(?:is\\s*being\\s*)?record")
    fun looksLikeRecording(title: String, text: String): Boolean = RECORDING.containsMatchIn("$title $text")

    // ---- voice commands -----------------------------------------------------------------

    sealed class Cmd {
        class Timer(val ms: Long, val label: String) : Cmd()
        class Open(val app: String) : Cmd()
        object Battery : Cmd()
        object Weather : Cmd()
        object StopwatchStart : Cmd()
        object StopwatchStop : Cmd()
        class Focus(val minutes: Int, val on: Boolean) : Cmd()
        class Note(val text: String) : Cmd()
        class Unknown(val heard: String) : Cmd()
    }

    private val WORDS = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "forty five" to 45, "fifty" to 50, "sixty" to 60,
        "ninety" to 90, "half" to 30
    )

    private val DURATION = Regex("(?i)(\\d+|forty five|[a-z]+)\\s*(hours?|hrs?|minutes?|mins?|seconds?|secs?)")

    /** "10 minutes", "ten minute", "an hour" -> milliseconds, or null. */
    fun parseDuration(text: String): Long? {
        var total = 0L
        var found = false
        for (m in DURATION.findAll(text)) {
            val n = m.groupValues[1].toIntOrNull() ?: WORDS[m.groupValues[1].lowercase()] ?: continue
            val unit = m.groupValues[2].lowercase()
            total += when {
                unit.startsWith("h") -> n * 3_600_000L
                unit.startsWith("m") -> n * 60_000L
                else -> n * 1_000L
            }
            found = true
        }
        return if (found && total > 0) total else null
    }

    fun parseVoice(raw: String): Cmd {
        val t = raw.trim().lowercase().replace('-', ' ')
        if (t.isEmpty()) return Cmd.Unknown(raw)
        if (t.contains("stopwatch")) {
            val rest = t.replace("stopwatch", "") // "stopwatch" itself contains the word "stop"
            return if (rest.contains("stop") || rest.contains("reset") || rest.contains("end")) Cmd.StopwatchStop else Cmd.StopwatchStart
        }
        if (t.contains("timer") || t.contains("remind")) {
            val ms = parseDuration(t)
            if (ms != null) {
                val label = if (t.contains("remind")) {
                    t.substringAfter("remind me to", "").substringBefore(" in ").trim()
                } else ""
                return Cmd.Timer(ms, label)
            }
        }
        if (t.contains("focus")) {
            val off = t.contains("stop") || t.contains("end") || t.contains("off") || t.contains("deactivate")
            val mins = parseDuration(t)?.let { (it / 60_000L).toInt() } ?: 0
            return Cmd.Focus(mins, !off)
        }
        if (t.contains("battery")) return Cmd.Battery
        if (t.contains("weather") || t.contains("temperature")) return Cmd.Weather
        if (t.startsWith("open ") || t.startsWith("launch ") || t.startsWith("start ")) {
            return Cmd.Open(t.substringAfter(' ').trim())
        }
        if (t.startsWith("note ") || t.startsWith("take a note") || t.startsWith("remember ")) {
            val body = t.removePrefix("take a note").removePrefix("note").removePrefix("remember").trim().removePrefix("that").trim()
            if (body.isNotEmpty()) return Cmd.Note(body)
        }
        return Cmd.Unknown(raw)
    }

    // ---- weather ------------------------------------------------------------------------

    /** WMO weather codes, as used by Open-Meteo. */
    fun weatherText(code: Int): String = when (code) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Unknown"
    }

    fun isRainy(code: Int): Boolean = code in 51..67 || code in 80..82 || code in 95..99
}
