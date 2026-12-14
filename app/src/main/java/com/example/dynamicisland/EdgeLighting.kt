package com.example.dynamicisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/** The glowing frame around the screen. It is drawn only while a flash is running, then removed. */
class EdgeView(
    ctx: Context, private val color: Int, private val second: Int, private val style: Int, private val sweepMs: Long
) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val r = RectF()
    private val m = Matrix()
    private var shader: SweepGradient? = null

    /** 0..1 over the whole flash. */
    var t = 0f
    var totalMs = 3000L

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        shader = SweepGradient(w / 2f, h / 2f, intArrayOf(color, second, color, second, color), null)
    }

    override fun onDraw(c: Canvas) {
        val fade = minOf(t / 0.12f, (1f - t) / 0.2f, 1f).coerceIn(0f, 1f)
        if (fade <= 0f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = 5f * d
        r.set(sw / 2f, sw / 2f, w - sw / 2f, h - sw / 2f)
        p.strokeWidth = sw
        if (style == 1) {
            val sh = shader ?: return
            m.setRotate((t * totalMs / sweepMs) * 360f, w / 2f, h / 2f)
            sh.setLocalMatrix(m)
            p.shader = sh
            p.alpha = (255 * fade).toInt()
        } else {
            p.shader = null
            val pulse = 0.65f + 0.35f * sin(t * totalMs / sweepMs * 2f * Math.PI).toFloat()
            p.color = alphaOf(color, fade * pulse)
        }
        c.drawRoundRect(r, 34f * d, 34f * d, p)
    }
}

/** At most one edge light exists at a time. */
class EdgeLighting {
    private var view: EdgeView? = null
    private var wm: WindowManager? = null
    private var anim: ValueAnimator? = null

    fun flash(ctx: Context, accessibilityLayer: Boolean, color: Int, seconds: Int, style: Int, speed: Int) {
        stop()
        val manager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val sweep = when (speed) {
            0 -> 2400L
            2 -> 700L
            else -> 1300L
        }
        val ms = seconds.coerceIn(1, 15) * 1000L
        val v = EdgeView(ctx, color, blend(color, Color.WHITE, 0.45f), style, sweep)
        v.totalMs = ms
        val type = if (accessibilityLayer) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            manager.addView(v, lp)
        } catch (e: Exception) {
            return
        }
        view = v
        wm = manager
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener {
                v.t = it.animatedValue as Float
                v.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    if (view === v) stop()
                }
            })
            start()
        }
    }

    fun stop() {
        anim?.removeAllListeners()
        anim?.cancel()
        anim = null
        val v = view
        if (v != null) {
            try {
                wm?.removeView(v)
            } catch (e: Exception) {
            }
        }
        view = null
        wm = null
    }
}
