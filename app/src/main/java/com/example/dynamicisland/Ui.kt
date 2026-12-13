package com.example.dynamicisland

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** App colours. Follows the phone's light/dark setting. */
class Pal(val dark: Boolean) {
    val bg = if (dark) 0xFF0E0E11.toInt() else 0xFFF2F2F7.toInt()
    val card = if (dark) 0xFF1B1B20.toInt() else Color.WHITE
    val text = if (dark) 0xFFF2F2F7.toInt() else 0xFF111114.toInt()
    val sub = if (dark) 0xFF8E8E93.toInt() else 0xFF6C6C70.toInt()
    val line = if (dark) 0xFF3A3A40.toInt() else 0xFFD1D1D6.toInt()
    val chip = if (dark) 0xFF2A2A30.toInt() else 0xFFE9E9EF.toInt()
    val accent = 0xFF0A84FF.toInt()
}

/** Small set of view builders so the settings screens stay short. No XML, no libraries. */
class Ui(val act: Activity, val prefs: SharedPreferences, val onChange: () -> Unit) {

    val d = act.resources.displayMetrics.density
    val pal = Pal(
        (act.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    )
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(v: Int): Int = (v * d).toInt()

    fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight)

    fun rounded(color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * d
            if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
        }

    fun text(s: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun tint(sb: SeekBar) {
        sb.progressTintList = ColorStateList.valueOf(pal.accent)
        sb.thumbTintList = ColorStateList.valueOf(pal.accent)
    }

    private fun tint(sw: Switch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, 0xFFBDBDC4.toInt()))
        sw.trackTintList = ColorStateList(states, intArrayOf(pal.accent, pal.line))
    }

    fun card(parent: ViewGroup, title: String? = null): LinearLayout {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 16f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        parent.addView(c, lp(MATCH, WRAP).apply { bottomMargin = dp(12) })
        if (title != null) c.addView(text(title.uppercase(), 12f, pal.sub, true).apply {
            setPadding(0, 0, 0, dp(4))
        })
        return c
    }

    fun note(parent: ViewGroup, s: String) {
        parent.addView(text(s, 12f, pal.sub).apply { setPadding(0, dp(2), 0, dp(4)) })
    }

    fun button(label: String, filled: Boolean = true, onClick: () -> Unit): TextView =
        text(label, 14f, if (filled) Color.WHITE else pal.accent, true).apply {
            gravity = Gravity.CENTER
            background = if (filled) rounded(pal.accent, 12f) else rounded(pal.chip, 12f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { onClick() }
        }

    fun segmented(parent: ViewGroup, options: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(pal.chip, 12f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val cells = ArrayList<TextView>()
        fun paint(sel: Int) {
            cells.forEachIndexed { k, t ->
                if (k == sel) {
                    t.background = rounded(pal.accent, 10f)
                    t.setTextColor(Color.WHITE)
                } else {
                    t.background = null
                    t.setTextColor(pal.text)
                }
            }
        }
        options.forEachIndexed { k, o ->
            val t = text(o, 12f, pal.text, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(2), dp(9), dp(2), dp(9))
                setOnClickListener {
                    paint(k)
                    onSelect(k)
                }
            }
            cells.add(t)
            row.addView(t, lp(0, WRAP, 1f))
        }
        paint(selected)
        parent.addView(row, lp(MATCH, WRAP).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
        return row
    }

    fun switchRow(
        parent: ViewGroup, title: String, sub: String?, key: String, def: Boolean,
        onToggle: ((Boolean) -> Unit)? = null
    ) {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 16f, pal.text))
        if (sub != null) col.addView(text(sub, 12f, pal.sub))
        row.addView(col, lp(0, WRAP, 1f))
        val sw = Switch(act).apply {
            isChecked = prefs.getBoolean(key, def)
            tint(this)
            setOnCheckedChangeListener { _, v ->
                prefs.edit().putBoolean(key, v).apply()
                onToggle?.invoke(v)
                onChange()
            }
        }
        row.addView(sw)
        parent.addView(row)
    }

    fun sliderRow(parent: ViewGroup, title: String, key: String, lo: Int, hi: Int, unit: String, def: Int) {
        val cur = prefs.getInt(key, def).coerceIn(lo, hi)
        val value = text("$cur$unit", 14f, pal.sub)
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(text(title, 15f, pal.text), lp(0, WRAP, 1f))
        head.addView(value)
        val sb = SeekBar(act).apply {
            max = hi - lo
            progress = cur - lo
            tint(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    value.text = "${p + lo}$unit"
                    if (fromUser) {
                        prefs.edit().putInt(key, p + lo).apply()
                        onChange()
                    }
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        parent.addView(head, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        parent.addView(sb, lp(MATCH, WRAP))
    }

    fun choiceRow(parent: ViewGroup, title: String, options: List<String>, key: String, def: Int) {
        parent.addView(text(title, 15f, pal.text).apply { setPadding(0, dp(8), 0, 0) })
        segmented(parent, options, prefs.getInt(key, def)) { sel ->
            prefs.edit().putInt(key, sel).apply()
            onChange()
        }
    }

    /** A row with a colour dot. Tapping opens the colour picker. zeroLabel: text shown when the value is 0 ("Auto"). */
    fun colorRow(parent: ViewGroup, title: String, key: String, def: Int, zeroLabel: String?, onPicked: () -> Unit) {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(text(title, 15f, pal.text), lp(0, WRAP, 1f))
        val cur = prefs.getInt(key, def)
        if (cur == 0 && zeroLabel != null) {
            row.addView(text(zeroLabel, 14f, pal.sub).apply { setPadding(0, 0, dp(10), 0) })
        }
        val dot = View(act).apply {
            background = rounded(if (cur == 0) pal.chip else cur, 14f, pal.line, 1)
        }
        row.addView(dot, lp(dp(28), dp(28)))
        row.setOnClickListener {
            pickColor(if (cur == 0) 0xFF0A84FF.toInt() else cur) { picked ->
                prefs.edit().putInt(key, picked).apply()
                onChange()
                onPicked()
            }
        }
        parent.addView(row)
        if (zeroLabel != null && cur != 0) {
            parent.addView(button("Reset to $zeroLabel", false) {
                prefs.edit().putInt(key, 0).apply()
                onChange()
                onPicked()
            })
        }
    }

    fun pickColor(initial: Int, onDone: (Int) -> Unit) {
        val hsv = FloatArray(3)
        Color.colorToHSV(initial, hsv)
        val box = View(act)
        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), 0)
        }
        fun now(): Int = Color.HSVToColor(hsv)
        box.background = rounded(now(), 12f)
        wrap.addView(box, lp(MATCH, dp(56)))
        fun bar(label: String, hi: Int, init: Int, set: (Int) -> Unit) {
            wrap.addView(text(label, 13f, pal.sub).apply { setPadding(0, dp(10), 0, 0) })
            wrap.addView(SeekBar(act).apply {
                max = hi
                progress = init
                tint(this)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        set(p)
                        box.background = rounded(now(), 12f)
                    }

                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        bar("Hue", 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        bar("Saturation", 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        bar("Brightness", 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        AlertDialog.Builder(act)
            .setTitle("Pick a colour")
            .setView(wrap)
            .setPositiveButton("Select") { _, _ -> onDone(now()) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
