package com.example.dynamicisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/**
 * The whole island is one custom View that draws itself with Canvas: no layouts, no child views,
 * no images except the small icon bitmap. It only redraws while animating, and the equalizer /
 * progress bar only tick while they are actually visible.
 */
class IslandView(ctx: Context) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val sp = d * resources.configuration.fontScale
    private val screenW = resources.displayMetrics.widthPixels

    var item: Item? = null
        private set
    var expanded = false
        private set

    /** Called every animation frame with the size the overlay window should have. */
    var sizeCb: ((Int, Int) -> Unit)? = null
    var onToggle: ((Boolean) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    private var curW = 0f
    private var curH = 0f
    private var anim: ValueAnimator? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val r2 = RectF()
    private val path = Path()
    private val path2 = Path()
    private val hits = ArrayList<Pair<RectF, Btn>>()

    val widthPx: Int get() = ceil(curW).toInt().coerceAtLeast(1)
    val heightPx: Int get() = ceil(curH).toInt().coerceAtLeast(1)

    // ---- sizing -------------------------------------------------------------------------

    private fun compactW(i: Item): Float =
        min((if (i.kind == Kind.CHARGE) 150f else 200f) * d, screenW - 16f * d)

    private fun compactH(): Float = 38f * d

    private fun expW(): Float = min(screenW - 16f * d, 380f * d)

    private fun expH(i: Item): Float {
        var h = 80f
        if (i.progress >= 0f || i.progressFn != null) h += 28f
        if (i.buttons.isNotEmpty()) h += 54f
        return h * d
    }

    private fun tw(): Float = item?.let { if (expanded) expW() else compactW(it) } ?: 0f
    private fun th(): Float = item?.let { if (expanded) expH(it) else compactH() } ?: 0f

    // ---- state changes ------------------------------------------------------------------

    fun bind(i: Item) {
        val first = item == null
        item = i
        if (first) {
            expanded = false
            curW = tw() * 0.5f
            curH = th() * 0.6f
        }
        animateTo(tw(), th(), 380, OvershootInterpolator(0.9f), null)
        invalidate()
    }

    fun setExpanded(v: Boolean) {
        if (expanded == v || item == null) return
        expanded = v
        animateTo(tw(), th(), 420, OvershootInterpolator(0.8f), null)
    }

    fun hide(end: () -> Unit) {
        animateTo(curW * 0.55f, curH * 0.5f, 180, AccelerateInterpolator(), {
            item = null
            expanded = false
            end()
        })
    }

    private fun animateTo(w1: Float, h1: Float, dur: Long, ip: TimeInterpolator, end: (() -> Unit)?) {
        anim?.cancel()
        val w0 = curW
        val h0 = curH
        if (w0 == w1 && h0 == h1) {
            end?.invoke()
            return
        }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur
            interpolator = ip
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                curW = w0 + (w1 - w0) * t
                curH = h0 + (h1 - h0) * t
                sizeCb?.invoke(widthPx, heightPx)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(a: Animator) {
                    if (!cancelled) end?.invoke()
                }
            })
            start()
        }
    }

    // ---- touch --------------------------------------------------------------------------

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (!expanded) {
                onToggle?.invoke(true)
            } else {
                val hit = hits.firstOrNull { it.first.contains(e.x, e.y) }
                if (hit != null) {
                    hit.second.onClick()
                } else {
                    item?.onOpen?.invoke()
                    onToggle?.invoke(false)
                }
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            onDismiss?.invoke()
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (vy < -800f) {
                if (expanded) onToggle?.invoke(false) else onDismiss?.invoke()
                return true
            }
            return false
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (expanded) onToggle?.invoke(false)
            return true
        }
        return gestures.onTouchEvent(e)
    }

    // ---- drawing ------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        val i = item ?: return
        val w = curW
        val h = curH
        val cw = compactW(i)
        val ew = expW()
        val t = if (ew > cw) ((w - cw) / (ew - cw)).coerceIn(0f, 1f) else 0f
        val rad = min(h / 2f, 32f * d)

        r.set(0f, 0f, w, h)
        path.reset()
        path.addRoundRect(r, rad, rad, Path.Direction.CW)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        c.drawPath(path, p)

        c.save()
        c.clipPath(path)
        val ca = (1f - t * 2.2f).coerceIn(0f, 1f)
        if (ca > 0f) drawCompact(c, i, w, h, ca)
        val ea = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
        if (ea > 0f) drawExpanded(c, i, w, ea) else hits.clear()
        c.restore()
    }

    private fun drawCompact(c: Canvas, i: Item, w: Float, h: Float, a: Float) {
        val s = 26f * d
        val pad = 6f * d
        drawIcon(c, i, pad, (h - s) / 2f, s, a)

        val eq = i.kind == Kind.MEDIA && i.playing
        val tx = pad + s + 8f * d
        val right = w - pad - (if (eq) 26f * d else 12f * d)

        tp.textAlign = Paint.Align.LEFT
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 13f * sp
        tp.color = withAlpha(Color.WHITE, a)
        val label = TextUtils.ellipsize(
            i.compact ?: i.title, tp, (right - tx).coerceAtLeast(0f), TextUtils.TruncateAt.END
        ).toString()
        val fm = tp.fontMetrics
        c.drawText(label, tx, h / 2f - (fm.ascent + fm.descent) / 2f, tp)

        if (eq) {
            val bw = 3.5f * d
            var x = w - pad - 18f * d
            p.color = withAlpha(0xFFFF375F.toInt(), a)
            val now = SystemClock.uptimeMillis() / 140.0
            for (k in 0 until 3) {
                val bh = (5f + 9f * (0.5f + 0.5f * sin(now + k * 1.9)).toFloat()) * d
                r2.set(x, h / 2f - bh / 2f, x + bw, h / 2f + bh / 2f)
                c.drawRoundRect(r2, bw / 2f, bw / 2f, p)
                x += bw + 2.5f * d
            }
            if (a > 0.99f) postInvalidateDelayed(140)
        }
    }

    private fun drawExpanded(c: Canvas, i: Item, w: Float, a: Float) {
        val pad = 16f * d
        val s = 48f * d
        drawIcon(c, i, pad, pad, s, a)

        val tx = pad + s + 12f * d
        val maxW = (w - tx - pad).coerceAtLeast(0f)
        tp.textAlign = Paint.Align.LEFT
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 16f * sp
        tp.color = withAlpha(Color.WHITE, a)
        c.drawText(TextUtils.ellipsize(i.title, tp, maxW, TextUtils.TruncateAt.END).toString(), tx, pad + 20f * d, tp)

        if (i.subtitle.isNotEmpty()) {
            tp.typeface = Typeface.DEFAULT
            tp.textSize = 13f * sp
            tp.color = withAlpha(0xFF9A9AA0.toInt(), a)
            c.drawText(TextUtils.ellipsize(i.subtitle, tp, maxW, TextUtils.TruncateAt.END).toString(), tx, pad + 40f * d, tp)
        }

        var y = pad + s
        if (i.progress >= 0f || i.progressFn != null) {
            val frac = (i.progressFn?.invoke() ?: i.progress).coerceIn(0f, 1f)
            val by = y + 14f * d
            r2.set(pad, by, w - pad, by + 4f * d)
            p.color = withAlpha(0xFF3A3A3C.toInt(), a)
            c.drawRoundRect(r2, 2f * d, 2f * d, p)
            r2.right = pad + (w - 2f * pad) * frac
            p.color = withAlpha(if (i.kind == Kind.MEDIA) Color.WHITE else kindColor(i.kind), a)
            c.drawRoundRect(r2, 2f * d, 2f * d, p)
            y += 28f * d
        }

        hits.clear()
        if (i.buttons.isNotEmpty()) {
            val top = y + 10f * d
            val bh = 44f * d
            val gap = 10f * d
            val n = i.buttons.size
            val bw = (w - 2f * pad - gap * (n - 1)) / n
            i.buttons.forEachIndexed { k, b ->
                val l = pad + k * (bw + gap)
                val rect = RectF(l, top, l + bw, top + bh)
                p.color = withAlpha(b.color, a)
                c.drawRoundRect(rect, bh / 2f, bh / 2f, p)
                if (b.glyph == Glyph.NONE) {
                    tp.typeface = Typeface.DEFAULT_BOLD
                    tp.textSize = 14f * sp
                    tp.color = withAlpha(Color.WHITE, a)
                    tp.textAlign = Paint.Align.CENTER
                    val fm = tp.fontMetrics
                    val label = TextUtils.ellipsize(b.label, tp, bw - 16f * d, TextUtils.TruncateAt.END).toString()
                    c.drawText(label, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, tp)
                    tp.textAlign = Paint.Align.LEFT
                } else {
                    drawGlyph(c, b.glyph, rect.centerX(), rect.centerY(), 18f * d, withAlpha(Color.WHITE, a))
                }
                hits.add(Pair(rect, b))
            }
        }

        // Keep the media progress bar moving, once per second, only while it is on screen.
        if (a > 0.99f && i.progressFn != null) postInvalidateDelayed(1000)
    }

    private fun drawIcon(c: Canvas, i: Item, x: Float, y: Float, s: Float, a: Float) {
        val bmp = i.icon
        p.style = Paint.Style.FILL
        if (bmp != null) {
            r2.set(x, y, x + s, y + s)
            c.save()
            path2.reset()
            path2.addRoundRect(r2, s * 0.28f, s * 0.28f, Path.Direction.CW)
            c.clipPath(path2)
            p.alpha = (255 * a).toInt()
            c.drawBitmap(bmp, null, r2, p)
            p.alpha = 255
            c.restore()
        } else {
            p.color = withAlpha(kindColor(i.kind), a)
            c.drawCircle(x + s / 2f, y + s / 2f, s / 2f, p)
            tp.textAlign = Paint.Align.CENTER
            tp.typeface = Typeface.DEFAULT
            tp.textSize = s * 0.5f
            tp.color = withAlpha(Color.WHITE, a)
            val fm = tp.fontMetrics
            c.drawText(emoji(i.kind), x + s / 2f, y + s / 2f - (fm.ascent + fm.descent) / 2f, tp)
            tp.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawGlyph(c: Canvas, g: Glyph, cx: Float, cy: Float, s: Float, color: Int) {
        p.style = Paint.Style.FILL
        p.color = color
        path2.reset()
        val h = s / 2f
        when (g) {
            Glyph.PLAY -> {
                path2.moveTo(cx - h * 0.7f, cy - h)
                path2.lineTo(cx - h * 0.7f, cy + h)
                path2.lineTo(cx + h, cy)
                path2.close()
            }
            Glyph.PAUSE -> {
                path2.addRect(cx - h * 0.8f, cy - h, cx - h * 0.25f, cy + h, Path.Direction.CW)
                path2.addRect(cx + h * 0.25f, cy - h, cx + h * 0.8f, cy + h, Path.Direction.CW)
            }
            Glyph.NEXT -> {
                path2.moveTo(cx - h, cy - h)
                path2.lineTo(cx - h, cy + h)
                path2.lineTo(cx + h * 0.6f, cy)
                path2.close()
                path2.addRect(cx + h * 0.7f, cy - h, cx + h, cy + h, Path.Direction.CW)
            }
            Glyph.PREV -> {
                path2.moveTo(cx + h, cy - h)
                path2.lineTo(cx + h, cy + h)
                path2.lineTo(cx - h * 0.6f, cy)
                path2.close()
                path2.addRect(cx - h, cy - h, cx - h * 0.7f, cy + h, Path.Direction.CW)
            }
            Glyph.NONE -> {}
        }
        c.drawPath(path2, p)
    }

    private fun withAlpha(color: Int, a: Float): Int =
        (color and 0x00FFFFFF) or ((Color.alpha(color) * a).toInt() shl 24)

    private fun kindColor(k: Kind): Int = when (k) {
        Kind.CALL -> 0xFF30D158.toInt()
        Kind.TIMER -> 0xFFFF9F0A.toInt()
        Kind.MEDIA -> 0xFFFF375F.toInt()
        Kind.NOTIF -> 0xFF0A84FF.toInt()
        Kind.CHARGE -> 0xFF30D158.toInt()
    }

    private fun emoji(k: Kind): String = when (k) {
        Kind.CALL -> "📞"
        Kind.TIMER -> "⏱"
        Kind.MEDIA -> "🎵"
        Kind.NOTIF -> "🔔"
        Kind.CHARGE -> "⚡"
    }
}
