package com.example.dynamicisland

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** App colours. Follows the phone's light/dark setting unless the person picks one. */
class Pal(val dark: Boolean, val accent: Int = 0xFF0A84FF.toInt()) {
    val bg = if (dark) 0xFF000000.toInt() else 0xFFF2F2F7.toInt()
    val card = if (dark) 0xFF1C1C1E.toInt() else Color.WHITE
    val text = if (dark) 0xFFF2F2F7.toInt() else 0xFF111114.toInt()
    val sub = if (dark) 0xFF8E8E93.toInt() else 0xFF6C6C70.toInt()
    val line = if (dark) 0xFF38383A.toInt() else 0xFFE0E0E6.toInt()
    val chip = if (dark) 0xFF2C2C2E.toInt() else 0xFFE9E9EF.toInt()
    val good = 0xFF30D158.toInt()
    val warn = 0xFFFF9F0A.toInt()
    val bad = 0xFFFF453A.toInt()
}

/** A theme preview tile: a tiny wallpaper with a pill drawn in that theme's colours. */
class ThemeTile(
    ctx: Context, private val pal: Pal, private val name: String,
    private val bg1: Int, private val bg2: Int, private val accent: Int, private val textColor: Int,
    var selected: Boolean, private val custom: Boolean
) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // wallpaper
        r.set(0f, 0f, w, h - 22f * d)
        p.shader = LinearGradient(0f, 0f, w, r.bottom, 0xFF3A4A6B.toInt(), 0xFF8E6BA8.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, 12f * d, 12f * d, p)
        p.shader = null
        // pill
        val pw = w * 0.62f
        val ph = 18f * d
        val px = (w - pw) / 2f
        val py = 12f * d
        r.set(px, py, px + pw, py + ph)
        if (custom) {
            p.color = pal.chip
            c.drawRoundRect(r, ph / 2f, ph / 2f, p)
            p.color = pal.sub
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f * d
            c.drawLine(w / 2f - 4f * d, py + ph / 2f, w / 2f + 4f * d, py + ph / 2f, p)
            c.drawLine(w / 2f, py + ph / 2f - 4f * d, w / 2f, py + ph / 2f + 4f * d, p)
            p.style = Paint.Style.FILL
        } else {
            p.shader = LinearGradient(px, py, px + pw, py + ph, bg1, bg2, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, ph / 2f, ph / 2f, p)
            p.shader = null
            p.color = if (accent != 0) accent else textColor
            c.drawCircle(px + ph / 2f, py + ph / 2f, 4f * d, p)
            p.color = alphaOf(textColor, 0.7f)
            r.set(px + ph + 2f * d, py + ph / 2f - 1.5f * d, px + pw - 10f * d, py + ph / 2f + 1.5f * d)
            c.drawRoundRect(r, 1.5f * d, 1.5f * d, p)
        }
        // name
        p.color = if (selected) pal.accent else pal.sub
        p.textAlign = Paint.Align.CENTER
        p.textSize = 11f * d
        p.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(name, w / 2f, h - 5f * d, p)
        p.textAlign = Paint.Align.LEFT
        // selection ring
        if (selected) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f * d
            p.color = pal.accent
            r.set(1.5f * d, 1.5f * d, w - 1.5f * d, h - 22f * d - 1.5f * d)
            c.drawRoundRect(r, 11f * d, 11f * d, p)
            p.style = Paint.Style.FILL
            p.color = pal.accent
            c.drawCircle(w - 12f * d, h - 22f * d - 12f * d, 8f * d, p)
            Icons.draw(c, Ic.CHECK, w - 12f * d, h - 22f * d - 12f * d, 10f * d, Color.WHITE)
        }
    }
}

/** Small set of view builders so the settings screens stay short. No XML, no libraries. */
class Ui(val act: Activity, val prefs: SharedPreferences, val onChange: () -> Unit) {

    val d = act.resources.displayMetrics.density
    val pal: Pal = run {
        val sysDark = (act.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = when (prefs.getInt("app_mode", 0)) {
            1 -> false
            2 -> true
            else -> sysDark
        }
        val acc = prefs.getInt("app_acc", 0)
        Pal(dark, if (acc == 0) 0xFF0A84FF.toInt() else acc or 0xFF000000.toInt())
    }
    val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val NOSEP = "nosep"

    fun dp(v: Int): Int = (v * d).toInt()

    fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight)

    fun rounded(color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * d
            if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
        }

    /** Wraps a background so a tap shows a soft ripple. */
    fun ripple(content: Drawable?, radiusDp: Float = 0f): Drawable {
        val mask = GradientDrawable().apply {
            setColor(Color.BLACK)
            cornerRadius = radiusDp * d
        }
        return RippleDrawable(ColorStateList.valueOf(alphaOf(pal.text, 0.12f)), content, mask)
    }

    fun text(s: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(act).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    fun tile(icon: Int, color: Int, sizeDp: Int = 30): View = TileView(act, icon, color)

    private fun tint(sb: SeekBar) {
        sb.progressTintList = ColorStateList.valueOf(pal.accent)
        sb.thumbTintList = ColorStateList.valueOf(pal.accent)
    }

    private fun tint(sw: Switch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        sw.trackTintList = ColorStateList(states, intArrayOf(pal.good, if (pal.dark) 0xFF48484A.toInt() else 0xFFD1D1D6.toInt()))
    }

    // ---- structure ---------------------------------------------------------------------

    /** Small grey heading above a card, like Settings on iOS. */
    fun header(parent: ViewGroup, title: String) {
        parent.addView(text(title.uppercase(), 12f, pal.sub, true).apply {
            letterSpacing = 0.05f
            setPadding(dp(20), dp(14), dp(16), dp(6))
            tag = NOSEP
        }, lp(MATCH, WRAP))
    }

    fun card(parent: ViewGroup, title: String? = null): LinearLayout {
        if (title != null) header(parent, title)
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 22f, if (pal.dark) 0xFF2A2A2D.toInt() else 0x0F000000, 1)
        }
        parent.addView(c, lp(MATCH, WRAP).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
            bottomMargin = dp(6)
        })
        return c
    }

    private fun sep(parent: ViewGroup) {
        if (parent.childCount == 0) return
        if (parent.getChildAt(parent.childCount - 1).tag == NOSEP) return
        parent.addView(View(act).apply {
            setBackgroundColor(pal.line)
            tag = NOSEP
        }, lp(MATCH, 1).apply { leftMargin = dp(60) })
    }

    fun note(parent: ViewGroup, s: String) {
        val inCard = parent.background != null
        parent.addView(text(s, 12.5f, pal.sub).apply {
            setPadding(dp(if (inCard) 16 else 20), dp(8), dp(16), dp(if (inCard) 12 else 4))
            tag = NOSEP
        }, lp(MATCH, WRAP))
    }

    fun button(label: String, filled: Boolean = true, onClick: () -> Unit): TextView =
        text(label, 15f, if (filled) Color.WHITE else pal.accent, true).apply {
            gravity = Gravity.CENTER
            background = ripple(if (filled) rounded(pal.accent, 14f) else rounded(pal.chip, 14f), 14f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { onClick() }
        }

    fun segmented(parent: ViewGroup, options: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(pal.chip, 11f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val cells = ArrayList<TextView>()
        fun paint(sel: Int) {
            cells.forEachIndexed { k, t ->
                if (k == sel) {
                    t.background = rounded(if (pal.dark) 0xFF636366.toInt() else Color.WHITE, 9f)
                    t.setTextColor(pal.text)
                } else {
                    t.background = null
                    t.setTextColor(pal.sub)
                }
            }
        }
        options.forEachIndexed { k, o ->
            val t = text(o, 13f, pal.text, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(4), dp(9), dp(4), dp(9))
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
            leftMargin = dp(16)
            rightMargin = dp(16)
            topMargin = dp(6)
            bottomMargin = dp(10)
        })
        return row
    }

    // ---- rows --------------------------------------------------------------------------

    private fun baseRow(icon: Int, tintColor: Int, title: String, sub: String?): Pair<LinearLayout, LinearLayout> {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(11))
        }
        if (icon >= 0) row.addView(tile(icon, tintColor), lp(dp(30), dp(30)).apply { rightMargin = dp(14) })
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 16f, pal.text))
        if (sub != null) col.addView(text(sub, 12.5f, pal.sub).apply { setPadding(0, dp(1), 0, 0) })
        row.addView(col, lp(0, WRAP, 1f))
        return Pair(row, col)
    }

    fun switchRow(
        parent: ViewGroup, icon: Int, tintColor: Int, title: String, sub: String?, key: String, def: Boolean,
        onToggle: ((Boolean) -> Unit)? = null
    ) {
        sep(parent)
        val (row, _) = baseRow(icon, tintColor, title, sub)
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
        row.background = ripple(null, 0f)
        row.setOnClickListener { sw.toggle() }
        parent.addView(row, lp(MATCH, WRAP))
    }

    /** A tappable row with a chevron (or a value on the right). */
    fun linkRow(
        parent: ViewGroup, icon: Int, tintColor: Int, title: String, sub: String?, value: String? = null,
        valueColor: Int = 0, onClick: () -> Unit
    ) {
        sep(parent)
        val (row, _) = baseRow(icon, tintColor, title, sub)
        if (value != null) {
            row.addView(text(value, 14f, if (valueColor != 0) valueColor else pal.sub, true).apply {
                setPadding(dp(8), 0, dp(4), 0)
            })
        }
        row.addView(IconView(act, Ic.CHEVRON, pal.sub), lp(dp(18), dp(18)))
        row.background = ripple(null, 0f)
        row.setOnClickListener { onClick() }
        parent.addView(row, lp(MATCH, WRAP))
    }

    fun sliderRow(parent: ViewGroup, title: String, key: String, lo: Int, hi: Int, unit: String, def: Int) {
        sep(parent)
        val cur = prefs.getInt(key, def).coerceIn(lo, hi)
        val value = text("$cur$unit", 14f, pal.sub)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(6))
        }
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(text(title, 16f, pal.text), lp(0, WRAP, 1f))
        head.addView(value)
        val sb = SeekBar(act).apply {
            max = hi - lo
            progress = cur - lo
            tint(this)
            setPadding(dp(4), dp(8), dp(4), dp(8))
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
        box.addView(head, lp(MATCH, WRAP))
        box.addView(sb, lp(MATCH, WRAP))
        parent.addView(box, lp(MATCH, WRAP))
    }

    fun choiceRow(parent: ViewGroup, title: String, options: List<String>, key: String, def: Int) {
        sep(parent)
        parent.addView(text(title, 16f, pal.text).apply { setPadding(dp(16), dp(12), dp(16), 0) }, lp(MATCH, WRAP))
        segmented(parent, options, prefs.getInt(key, def)) { sel ->
            prefs.edit().putInt(key, sel).apply()
            onChange()
        }
    }

    /** A row with a colour dot. Tapping opens the colour picker. zeroLabel: text shown when the value is 0 ("Auto"). */
    fun colorRow(parent: ViewGroup, title: String, key: String, def: Int, zeroLabel: String?, onPicked: () -> Unit) {
        sep(parent)
        val cur = prefs.getInt(key, def)
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ripple(null, 0f)
        }
        row.addView(text(title, 16f, pal.text), lp(0, WRAP, 1f))
        if (cur == 0 && zeroLabel != null) {
            row.addView(text(zeroLabel, 14f, pal.sub).apply { setPadding(0, 0, dp(10), 0) })
        }
        row.addView(View(act).apply {
            background = rounded(if (cur == 0) pal.chip else cur, 14f, pal.line, 1)
        }, lp(dp(28), dp(28)))
        row.setOnClickListener {
            pickColor(if (cur == 0) 0xFF0A84FF.toInt() else cur) { picked ->
                prefs.edit().putInt(key, picked).apply()
                onChange()
                onPicked()
            }
        }
        parent.addView(row, lp(MATCH, WRAP))
        if (zeroLabel != null && cur != 0) {
            linkRow(parent, -1, 0, "Reset to $zeroLabel", null) {
                prefs.edit().putInt(key, 0).apply()
                onChange()
                onPicked()
            }
        }
    }

    fun dialog(): AlertDialog.Builder = AlertDialog.Builder(
        act,
        if (pal.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    )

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
        dialog()
            .setTitle("Pick a colour")
            .setView(wrap)
            .setPositiveButton("Select") { _, _ -> onDone(now()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- tiles and grids ---------------------------------------------------------------

    fun actionTile(icon: Int, color: Int, label: String, onClick: () -> Unit): View =
        LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(14), dp(6), dp(12))
            background = ripple(rounded(pal.chip, 16f), 16f)
            addView(tile(icon, color), lp(dp(38), dp(38)))
            addView(text(label, 12.5f, pal.text, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(8), 0, 0)
            }, lp(WRAP, WRAP))
            setOnClickListener { onClick() }
        }

    /** Lays views out in rows of [cols] equal cells inside a padded container. */
    fun grid(parent: ViewGroup, cols: Int, cells: List<View>, gapDp: Int = 10) {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(6))
        }
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0 until cols) {
                val v = cells.getOrNull(i + k)
                val l = lp(0, WRAP, 1f).apply {
                    leftMargin = if (k == 0) 0 else dp(gapDp) / 2
                    rightMargin = if (k == cols - 1) 0 else dp(gapDp) / 2
                }
                if (v != null) row.addView(v, l) else row.addView(View(act), l)
            }
            box.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(gapDp) })
            i += cols
        }
        parent.addView(box, lp(MATCH, WRAP))
    }
}
