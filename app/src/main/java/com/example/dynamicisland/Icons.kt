package com.example.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Icon ids. All icons are drawn in code, so there are no image files and no emoji. */
object Ic {
    const val HOME = 0
    const val SLIDERS = 1
    const val TOGGLES = 2
    const val GRID = 3
    const val DOTS = 4
    const val BELL = 5
    const val PHONE = 6
    const val MUSIC = 7
    const val TIMER = 8
    const val CLOCK = 9
    const val BOLT = 10
    const val SPLIT = 11
    const val EYE_OFF = 12
    const val MOON = 13
    const val VOLUME = 14
    const val PIN = 15
    const val SHIELD = 16
    const val PALETTE = 17
    const val PILL = 18
    const val SUN = 19
    const val CHEVRON = 20
    const val CHECK = 21
    const val COPY = 22
    const val SHARE = 23
    const val INFO = 24
    const val REFRESH = 25
    const val TRASH = 26
    const val CAMERA = 27
    const val WALLET = 28
    const val MIC = 29
    const val CLOUD = 30
    const val NAV = 31
    const val CLIP = 32
    const val FOCUS = 33
    const val REC = 34
    const val STAR = 35
    const val PLUS = 36
    const val UP = 37
    const val DOWN = 38
    const val CLOSE = 39
}

/** Line icons on a 24 x 24 grid, drawn with Canvas. */
object Icons {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val path2 = Path()
    private val r = RectF()

    private fun poly(c: Canvas, close: Boolean, vararg v: Float) {
        path.reset()
        path.moveTo(v[0], v[1])
        var i = 2
        while (i + 1 < v.size) {
            path.lineTo(v[i], v[i + 1])
            i += 2
        }
        if (close) path.close()
        c.drawPath(path, p)
    }

    private fun dot(c: Canvas, x: Float, y: Float, rad: Float) {
        p.style = Paint.Style.FILL
        c.drawCircle(x, y, rad, p)
        p.style = Paint.Style.STROKE
    }

    private fun box(c: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float) {
        r.set(l, t, rt, b)
        c.drawRoundRect(r, rad, rad, p)
    }

    fun draw(c: Canvas, id: Int, cx: Float, cy: Float, size: Float, color: Int) {
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        val s = size / 24f
        c.scale(s, s)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.9f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = color
        when (id) {
            Ic.HOME -> {
                poly(c, false, 3f, 11f, 12f, 3f, 21f, 11f)
                poly(c, false, 5f, 9.5f, 5f, 21f, 19f, 21f, 19f, 9.5f)
                poly(c, false, 10f, 21f, 10f, 14f, 14f, 14f, 14f, 21f)
            }
            Ic.SLIDERS -> {
                val ys = floatArrayOf(6f, 12f, 18f)
                val ks = floatArrayOf(8f, 16f, 11f)
                for (k in 0..2) {
                    c.drawLine(3f, ys[k], 21f, ys[k], p)
                    dot(c, ks[k], ys[k], 2.7f)
                }
            }
            Ic.TOGGLES -> {
                box(c, 2f, 7f, 22f, 17f, 5f)
                dot(c, 16.5f, 12f, 3f)
            }
            Ic.GRID -> {
                box(c, 3f, 3f, 10f, 10f, 2f)
                box(c, 14f, 3f, 21f, 10f, 2f)
                box(c, 3f, 14f, 10f, 21f, 2f)
                box(c, 14f, 14f, 21f, 21f, 2f)
            }
            Ic.DOTS -> {
                dot(c, 5f, 12f, 2f)
                dot(c, 12f, 12f, 2f)
                dot(c, 19f, 12f, 2f)
            }
            Ic.BELL -> {
                path.reset()
                path.moveTo(6f, 17f)
                path.lineTo(6f, 11f)
                path.cubicTo(6f, 7f, 9f, 4.5f, 12f, 4.5f)
                path.cubicTo(15f, 4.5f, 18f, 7f, 18f, 11f)
                path.lineTo(18f, 17f)
                path.lineTo(20f, 19f)
                path.lineTo(4f, 19f)
                path.close()
                c.drawPath(path, p)
                path.reset()
                path.moveTo(10f, 21.5f)
                path.quadTo(12f, 23.5f, 14f, 21.5f)
                c.drawPath(path, p)
                c.drawLine(12f, 2.5f, 12f, 4.5f, p)
            }
            Ic.PHONE -> {
                path.reset()
                path.moveTo(4.5f, 4f)
                path.lineTo(8.5f, 3.5f)
                path.lineTo(10f, 8f)
                path.lineTo(8f, 9.5f)
                path.cubicTo(9f, 12f, 11.5f, 14.5f, 14.5f, 16f)
                path.lineTo(16f, 14f)
                path.lineTo(20.5f, 15.5f)
                path.lineTo(20f, 19.5f)
                path.cubicTo(10f, 21f, 3f, 13f, 4.5f, 4f)
                path.close()
                c.drawPath(path, p)
            }
            Ic.MUSIC -> {
                c.drawLine(9f, 18f, 9f, 5f, p)
                c.drawLine(9f, 5f, 20f, 3f, p)
                c.drawLine(20f, 3f, 20f, 16f, p)
                c.drawCircle(6f, 18f, 3f, p)
                c.drawCircle(17f, 16f, 3f, p)
            }
            Ic.TIMER -> {
                c.drawCircle(12f, 13.5f, 8f, p)
                c.drawLine(12f, 13.5f, 12f, 9f, p)
                c.drawLine(9f, 2.5f, 15f, 2.5f, p)
                c.drawLine(12f, 2.5f, 12f, 5.5f, p)
            }
            Ic.CLOCK -> {
                c.drawCircle(12f, 12f, 9f, p)
                poly(c, false, 12f, 7f, 12f, 12f, 15.5f, 14f)
            }
            Ic.BOLT -> poly(c, true, 13f, 2f, 4f, 14f, 11f, 14f, 10f, 22f, 20f, 9.5f, 13f, 9.5f)
            Ic.SPLIT -> {
                box(c, 2f, 8f, 15f, 16f, 4f)
                c.drawCircle(19.5f, 12f, 2.5f, p)
            }
            Ic.EYE_OFF -> {
                path.reset()
                path.moveTo(2f, 12f)
                path.cubicTo(5f, 6f, 9f, 5f, 12f, 5f)
                path.cubicTo(15f, 5f, 19f, 6f, 22f, 12f)
                path.cubicTo(19f, 18f, 15f, 19f, 12f, 19f)
                path.cubicTo(9f, 19f, 5f, 18f, 2f, 12f)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(12f, 12f, 3f, p)
                c.drawLine(4f, 4f, 20f, 20f, p)
            }
            Ic.MOON -> {
                path.reset()
                path.addCircle(12f, 12f, 9f, Path.Direction.CW)
                path2.reset()
                path2.addCircle(17f, 8f, 7.5f, Path.Direction.CW)
                path.op(path2, Path.Op.DIFFERENCE)
                c.drawPath(path, p)
            }
            Ic.VOLUME -> {
                poly(c, true, 3f, 9f, 7f, 9f, 12f, 5f, 12f, 19f, 7f, 15f, 3f, 15f)
                r.set(8f, 8f, 16f, 16f)
                c.drawArc(r, -45f, 90f, false, p)
                r.set(4f, 4f, 20f, 20f)
                c.drawArc(r, -45f, 90f, false, p)
            }
            Ic.PIN -> {
                path.reset()
                path.moveTo(12f, 22f)
                path.cubicTo(8f, 18f, 5f, 14f, 5f, 10f)
                path.cubicTo(5f, 6f, 8f, 3f, 12f, 3f)
                path.cubicTo(16f, 3f, 19f, 6f, 19f, 10f)
                path.cubicTo(19f, 14f, 16f, 18f, 12f, 22f)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(12f, 10f, 3f, p)
            }
            Ic.SHIELD -> {
                path.reset()
                path.moveTo(12f, 3f)
                path.lineTo(20f, 6f)
                path.lineTo(20f, 12f)
                path.cubicTo(20f, 17f, 16f, 20f, 12f, 21.5f)
                path.cubicTo(8f, 20f, 4f, 17f, 4f, 12f)
                path.lineTo(4f, 6f)
                path.close()
                c.drawPath(path, p)
                poly(c, false, 8.5f, 12f, 11f, 14.5f, 15.5f, 9.5f)
            }
            Ic.PALETTE -> {
                c.drawCircle(12f, 12f, 9f, p)
                dot(c, 8f, 10.5f, 1.5f)
                dot(c, 12f, 7.5f, 1.5f)
                dot(c, 16f, 10.5f, 1.5f)
                dot(c, 8.5f, 15.5f, 1.5f)
            }
            Ic.PILL -> {
                box(c, 2f, 8f, 22f, 16f, 4f)
                dot(c, 7f, 12f, 1.8f)
            }
            Ic.SUN -> {
                c.drawCircle(12f, 12f, 4f, p)
                for (k in 0..7) {
                    val a = Math.toRadians(k * 45.0)
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    c.drawLine(12f + 7f * ca, 12f + 7f * sa, 12f + 9.5f * ca, 12f + 9.5f * sa, p)
                }
            }
            Ic.CHEVRON -> poly(c, false, 9f, 5f, 16f, 12f, 9f, 19f)
            Ic.CHECK -> poly(c, false, 5f, 12.5f, 10f, 17.5f, 19f, 7f)
            Ic.COPY -> {
                box(c, 8f, 8f, 20f, 20f, 2.5f)
                path.reset()
                path.moveTo(4f, 16f)
                path.lineTo(4f, 6f)
                path.quadTo(4f, 4f, 6f, 4f)
                path.lineTo(16f, 4f)
                c.drawPath(path, p)
            }
            Ic.SHARE -> {
                c.drawCircle(18f, 5f, 3f, p)
                c.drawCircle(6f, 12f, 3f, p)
                c.drawCircle(18f, 19f, 3f, p)
                c.drawLine(8.6f, 10.6f, 15.4f, 6.4f, p)
                c.drawLine(8.6f, 13.4f, 15.4f, 17.6f, p)
            }
            Ic.INFO -> {
                c.drawCircle(12f, 12f, 9f, p)
                c.drawLine(12f, 11f, 12f, 17f, p)
                dot(c, 12f, 7.6f, 1.2f)
            }
            Ic.REFRESH -> {
                r.set(4f, 4f, 20f, 20f)
                c.drawArc(r, 20f, 290f, false, p)
                poly(c, false, 20f, 3f, 20f, 8f, 15f, 8f)
            }
            Ic.TRASH -> {
                c.drawLine(4f, 7f, 20f, 7f, p)
                poly(c, false, 6f, 7f, 6f, 20f, 18f, 20f, 18f, 7f)
                poly(c, false, 9f, 7f, 9f, 4f, 15f, 4f, 15f, 7f)
                c.drawLine(10f, 11f, 10f, 16f, p)
                c.drawLine(14f, 11f, 14f, 16f, p)
            }
            Ic.CAMERA -> {
                box(c, 3f, 7f, 21f, 20f, 3f)
                poly(c, false, 8f, 7f, 9.5f, 4f, 14.5f, 4f, 16f, 7f)
                c.drawCircle(12f, 13.5f, 3.5f, p)
            }
            Ic.WALLET -> {
                box(c, 3f, 6f, 21f, 19f, 3f)
                c.drawLine(3f, 10f, 21f, 10f, p)
                dot(c, 17f, 14.5f, 1.3f)
            }
            Ic.MIC -> {
                box(c, 9f, 3f, 15f, 13f, 3f)
                r.set(5f, 6f, 19f, 18f)
                c.drawArc(r, 0f, 180f, false, p)
                c.drawLine(12f, 18f, 12f, 21f, p)
                c.drawLine(8f, 21f, 16f, 21f, p)
            }
            Ic.CLOUD -> {
                path.reset()
                path.moveTo(7f, 18f)
                path.cubicTo(3f, 18f, 2f, 12f, 7f, 11.5f)
                path.cubicTo(7f, 7f, 14f, 6f, 15.5f, 10.5f)
                path.cubicTo(20f, 10f, 22f, 17f, 17f, 18f)
                path.close()
                c.drawPath(path, p)
            }
            Ic.NAV -> poly(c, true, 12f, 2f, 20f, 21f, 12f, 17f, 4f, 21f)
            Ic.CLIP -> {
                box(c, 5f, 5f, 19f, 21f, 2.5f)
                box(c, 9f, 3f, 15f, 7f, 1.5f)
            }
            Ic.FOCUS -> {
                c.drawCircle(12f, 12f, 9f, p)
                c.drawCircle(12f, 12f, 5f, p)
                dot(c, 12f, 12f, 1.5f)
            }
            Ic.REC -> {
                c.drawCircle(12f, 12f, 9f, p)
                dot(c, 12f, 12f, 4f)
            }
            Ic.STAR -> poly(c, true, 12f, 2.5f, 14.8f, 9f, 21.5f, 9.3f, 16.3f, 13.6f, 18f, 20.5f, 12f, 16.8f, 6f, 20.5f, 7.7f, 13.6f, 2.5f, 9.3f, 9.2f, 9f)
            Ic.PLUS -> {
                c.drawLine(12f, 5f, 12f, 19f, p)
                c.drawLine(5f, 12f, 19f, 12f, p)
            }
            Ic.UP -> poly(c, false, 6f, 15f, 12f, 9f, 18f, 15f)
            Ic.DOWN -> poly(c, false, 6f, 9f, 12f, 15f, 18f, 9f)
            Ic.CLOSE -> {
                c.drawLine(6f, 6f, 18f, 18f, p)
                c.drawLine(18f, 6f, 6f, 18f, p)
            }
        }
        c.restore()
    }
}

/** A single icon in one colour. */
class IconView(ctx: Context, var iconCode: Int, var color: Int) : View(ctx) {
    override fun onDraw(c: Canvas) {
        Icons.draw(c, iconCode, width / 2f, height / 2f, min(width, height) * 0.9f, color)
    }
}

/** A rounded-square gradient tile with a white icon: the leading icon in settings rows. */
class TileView(ctx: Context, private val id: Int, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.shader = LinearGradient(0f, 0f, w, h, blend(color, Color.WHITE, 0.22f), color, Shader.TileMode.CLAMP)
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, w * 0.28f, w * 0.28f, p)
        p.shader = null
        Icons.draw(c, id, w / 2f, h / 2f, w * 0.56f, Color.WHITE)
    }
}
