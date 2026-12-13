package com.example.dynamicisland

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

object Prefs {
    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
}

fun alphaOf(c: Int, a: Float): Int = (c and 0x00FFFFFF) or ((Color.alpha(c) * a).toInt() shl 24)

fun blend(a: Int, b: Int, t: Float): Int {
    val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
    val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
    val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    return Color.rgb(r, g, bl)
}

fun luminance(c: Int): Float =
    (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f

/** accent == 0 means each kind of content keeps its own colour. */
class Theme(val name: String, val bg1: Int, val bg2: Int, val text: Int, val accent: Int) {
    val sub: Int get() = alphaOf(text, 0.62f)
    val btn: Int get() = blend(bg1, text, 0.16f)
    val track: Int get() = blend(bg1, text, 0.25f)
}

val PRESET_THEMES: List<Theme> = listOf(
    Theme("Classic", 0xFF000000.toInt(), 0xFF000000.toInt(), Color.WHITE, 0),
    Theme("Graphite", 0xFF1C1C1E.toInt(), 0xFF1C1C1E.toInt(), Color.WHITE, 0),
    Theme("Midnight", 0xFF0B1026.toInt(), 0xFF1B2A5C.toInt(), Color.WHITE, 0xFF64A0FF.toInt()),
    Theme("Aurora", 0xFF1A0B3B.toInt(), 0xFF0B6B7A.toInt(), Color.WHITE, 0xFF5EEAD4.toInt()),
    Theme("Sunset", 0xFF3A0F1E.toInt(), 0xFF8A2D1F.toInt(), Color.WHITE, 0xFFFFB347.toInt()),
    Theme("Forest", 0xFF06210F.toInt(), 0xFF14532D.toInt(), Color.WHITE, 0xFF86EFAC.toInt()),
    Theme("Berry", 0xFF2A0A2E.toInt(), 0xFF7A1F5C.toInt(), Color.WHITE, 0xFFFF7AC6.toInt()),
    Theme("Light", 0xFFF2F2F7.toInt(), 0xFFDCDCE6.toInt(), 0xFF111114.toInt(), 0)
)

/** Default sizes. They differ between island and notch mode. Keys match the preference names. */
object Def {
    val SIZE_KEYS = listOf("iw", "ih", "cw", "ch", "ew", "eh", "rc", "re", "y", "x", "fl")

    fun sizes(notch: Boolean): Map<String, Int> = if (notch) {
        mapOf("iw" to 84, "ih" to 28, "cw" to 170, "ch" to 30, "ew" to 92, "eh" to 100,
            "rc" to 100, "re" to 26, "y" to 0, "x" to 0, "fl" to 10)
    } else {
        mapOf("iw" to 96, "ih" to 30, "cw" to 190, "ch" to 38, "ew" to 92, "eh" to 100,
            "rc" to 100, "re" to 30, "y" to 6, "x" to 0, "fl" to 0)
    }

    fun get(p: SharedPreferences, key: String): Int =
        p.getInt(key, sizes(p.getBoolean("notch", false))[key] ?: 0)
}

/** An immutable snapshot of every setting. The island redraws from this. */
class Style(
    val enabled: Boolean,
    val notch: Boolean,
    val idleShow: Boolean,
    val idleContent: Int,
    val idleW: Float,
    val idleH: Float,
    val cW: Float,
    val cH: Float,
    val eWPct: Float,
    val eHPct: Float,
    val rCPct: Float,
    val rE: Float,
    val y: Float,
    val x: Float,
    val flare: Float,
    val textPct: Float,
    val opacity: Float,
    val border: Float,
    val theme: Theme,
    val animSpeed: Int,
    val bouncy: Boolean,
    val notifSec: Int,
    val collapseSec: Int,
    val haptic: Boolean,
    val dnd: Boolean,
    val hideContent: Boolean,
    val hideLandscape: Boolean,
    val tapOpens: Boolean,
    val longSettings: Boolean,
    val fMedia: Boolean,
    val fCalls: Boolean,
    val fNotif: Boolean,
    val fCharge: Boolean,
    val fLive: Boolean,
    val split: Boolean,
    val fit: Boolean,
    val hud: Boolean,
    val quiet: Boolean,
    val qStart: Int,
    val qEnd: Int,
    val swipeDown: Boolean,
    val hideIn: Set<String>,
    val blocked: Set<String>
) {
    companion object {
        fun load(ctx: Context): Style = from(Prefs.get(ctx))

        fun themeFrom(p: SharedPreferences): Theme {
            val idx = p.getInt("th", 0)
            if (idx in PRESET_THEMES.indices) return PRESET_THEMES[idx]
            val bg = p.getInt("cbg", 0xFF101820.toInt())
            val second = p.getInt("cbg2", 0)
            val bg2 = if (second == 0) bg else second
            val txt = if (luminance(blend(bg, bg2, 0.5f)) > 0.55f) 0xFF111114.toInt() else Color.WHITE
            return Theme("Custom", bg, bg2, txt, p.getInt("cac", 0))
        }

        fun from(p: SharedPreferences): Style {
            val notch = p.getBoolean("notch", false)
            val dm = Def.sizes(notch)
            fun n(k: String): Float = p.getInt(k, dm[k] ?: 0).toFloat()
            return Style(
                enabled = p.getBoolean("on", true),
                notch = notch,
                idleShow = p.getBoolean("idle", true),
                idleContent = p.getInt("idleC", 0),
                idleW = n("iw"), idleH = n("ih"),
                cW = n("cw"), cH = n("ch"),
                eWPct = n("ew"), eHPct = n("eh"),
                rCPct = n("rc"), rE = n("re"),
                y = n("y"), x = n("x"), flare = n("fl"),
                textPct = p.getInt("ts", 100).toFloat(),
                opacity = p.getInt("op", 100).toFloat(),
                border = p.getInt("bd", 0).toFloat(),
                theme = themeFrom(p),
                animSpeed = p.getInt("as", 1),
                bouncy = p.getInt("ast", 0) == 0,
                notifSec = p.getInt("ns", 5),
                collapseSec = p.getInt("cs", 9),
                haptic = p.getBoolean("hp", true),
                dnd = p.getBoolean("dnd", true),
                hideContent = p.getBoolean("hc", false),
                hideLandscape = p.getBoolean("hl", true),
                tapOpens = p.getInt("to", 0) == 1,
                longSettings = p.getInt("ls", 0) == 1,
                fMedia = p.getBoolean("fm", true),
                fCalls = p.getBoolean("fc", true),
                fNotif = p.getBoolean("fn", true),
                fCharge = p.getBoolean("fch", true),
                fLive = p.getBoolean("fl2", true),
                split = p.getBoolean("split", true),
                fit = p.getBoolean("fit", true),
                hud = p.getBoolean("hud", false),
                quiet = p.getBoolean("qh", false),
                qStart = p.getInt("qs", 22 * 60),
                qEnd = p.getInt("qe", 7 * 60),
                swipeDown = p.getBoolean("sd", true),
                hideIn = HashSet(p.getStringSet("hideIn", emptySet()) ?: emptySet()),
                blocked = HashSet(p.getStringSet("blocked", emptySet()) ?: emptySet())
            )
        }
    }
}
