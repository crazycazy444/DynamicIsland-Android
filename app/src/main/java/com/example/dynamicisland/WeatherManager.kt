package com.example.dynamicisland

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

class Day(val label: String, val max: Float, val min: Float, val code: Int)

class Weather(
    val temp: Float,
    val code: Int,
    val humidity: Int,
    val windKmh: Float,
    val days: List<Day>,
    /** Highest chance of rain (percent) in the next three hours. */
    val rainSoonPct: Int,
    val fetchedAt: Long
)

/**
 * Optional weather. It is OFF until the user turns it on and enters a location (Modules > Weather).
 * It talks only to Open-Meteo (open-meteo.com), which needs no account or API key, and only sends the
 * coordinates the user typed. Nothing is fetched in the background unless "Rain alerts" is on, and then
 * only once an hour (inexact alarm). No location permission is used.
 */
object WeatherManager {

    private const val BASE = "https://api.open-meteo.com/v1/forecast"

    @Volatile
    var cached: Weather? = null

    fun enabled(p: SharedPreferences): Boolean = p.getBoolean("w_on", false)

    fun lat(p: SharedPreferences): Double? = p.getString("w_lat", "")?.trim()?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    fun lon(p: SharedPreferences): Double? = p.getString("w_lon", "")?.trim()?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    fun configured(p: SharedPreferences): Boolean = enabled(p) && lat(p) != null && lon(p) != null

    fun fahrenheit(p: SharedPreferences): Boolean = p.getInt("w_unit", 0) == 1

    /** Runs the request on a background thread and calls [done] on that thread. */
    fun fetch(p: SharedPreferences, done: (Weather?) -> Unit) {
        val la = lat(p)
        val lo = lon(p)
        if (!enabled(p) || la == null || lo == null) {
            done(null)
            return
        }
        val f = fahrenheit(p)
        Thread {
            var conn: HttpURLConnection? = null
            val result = try {
                val url = "$BASE?latitude=$la&longitude=$lo" +
                        "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m" +
                        "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
                        "&hourly=precipitation_probability&forecast_days=3&timezone=auto" +
                        if (f) "&temperature_unit=fahrenheit" else ""
                conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.requestMethod = "GET"
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText().take(200_000) }
                    parse(body)
                } else null
            } catch (e: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
            if (result != null) cached = result
            done(result)
        }.start()
    }

    fun parse(body: String): Weather? = try {
        val o = JSONObject(body)
        val cur = o.getJSONObject("current")
        val daily = o.getJSONObject("daily")
        val times = daily.getJSONArray("time")
        val max = daily.getJSONArray("temperature_2m_max")
        val min = daily.getJSONArray("temperature_2m_min")
        val codes = daily.getJSONArray("weather_code")
        val fmtIn = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val fmtOut = SimpleDateFormat("EEE", Locale.getDefault())
        val days = ArrayList<Day>()
        for (k in 0 until times.length()) {
            val label = try {
                fmtOut.format(fmtIn.parse(times.getString(k))!!)
            } catch (e: Exception) {
                times.getString(k)
            }
            days.add(Day(label, max.getDouble(k).toFloat(), min.getDouble(k).toFloat(), codes.getInt(k)))
        }
        var rain = 0
        val hourly = o.optJSONObject("hourly")
        if (hourly != null) {
            val ht = hourly.getJSONArray("time")
            val hp = hourly.getJSONArray("precipitation_probability")
            val nowHour = cur.getString("time").take(13)
            var start = -1
            for (k in 0 until ht.length()) {
                if (ht.getString(k).take(13) >= nowHour) {
                    start = k
                    break
                }
            }
            if (start >= 0) {
                for (k in start until minOf(start + 3, hp.length())) rain = maxOf(rain, hp.optInt(k, 0))
            }
        }
        Weather(
            cur.getDouble("temperature_2m").toFloat(), cur.getInt("weather_code"),
            cur.optInt("relative_humidity_2m", 0), cur.optDouble("wind_speed_10m", 0.0).toFloat(),
            days, rain, System.currentTimeMillis()
        )
    } catch (e: Exception) {
        null
    }

    /** The island card. If weather is not set up, or could not be loaded, it says so. It never invents data. */
    fun item(p: SharedPreferences, w: Weather?, loading: Boolean, onRefresh: () -> Unit, onSetup: () -> Unit): Item {
        if (!configured(p)) {
            return Item(
                Kind.WEATHER, "Weather is off", "Turn it on and set a place in Modules",
                key = "weather-off", compact = "Weather off", iconId = Ic.CLOUD,
                buttons = listOf(Btn("Set up") { onSetup() })
            )
        }
        if (w == null) {
            return Item(
                Kind.WEATHER, if (loading) "Loading weather…" else "Weather unavailable",
                if (loading) "Asking Open-Meteo" else "Check your internet connection",
                key = "weather-none", compact = if (loading) "Loading…" else "Unavailable", iconId = Ic.CLOUD,
                buttons = listOf(Btn("Try again") { onRefresh() })
            )
        }
        val deg = if (fahrenheit(p)) "°F" else "°C"
        val place = p.getString("w_name", "")?.trim().orEmpty()
        val t = w.temp.roundToInt()
        val text = Parse.weatherText(w.code)
        val sub = listOf(place, "${w.humidity}% humidity", "${w.windKmh.roundToInt()} km/h wind")
            .filter { it.isNotEmpty() }.joinToString(" · ")
        val detail = w.days.joinToString("    ") { "${it.label} ${it.max.roundToInt()}°/${it.min.roundToInt()}°" }
        return Item(
            Kind.WEATHER, "$t$deg $text", sub,
            key = "weather", compact = "$t$deg $text",
            iconId = if (w.code == 0) Ic.SUN else Ic.CLOUD,
            fx = if (Parse.isRainy(w.code)) 1 else 0,
            detail = detail,
            buttons = listOf(Btn("Refresh") { onRefresh() })
        )
    }
}
