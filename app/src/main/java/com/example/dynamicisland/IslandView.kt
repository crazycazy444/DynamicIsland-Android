package com.example.dynamicisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The whole island is one custom View that draws itself with Canvas: no layouts, no child views.
 *
 * - Two shapes: a floating "island" pill, or a "notch" attached to the top edge with curved ears.
 * - Split bubble: a second ongoing activity shows as a small circle next to the pill.
 * - Fast touch: the window is a little bigger than the pill (invisible padding), presses react on
 *   touch-down, and swipes fire as soon as the finger has moved far enough, not on release.
 * - The window is resized once per animation (to the target size), not every frame, so animations
 *   stay smooth and touches are never cut off while it grows.
 */
class IslandView(ctx: Context) : View(ctx) {

    private val d = resources.displayMetrics.density

    /** Preview mode: pretend the screen is this wide (0 = real screen). */
    var widthLimit = 0
    private val screenW: Int
        get() = if (widthLimit > 0) widthLimit else resources.displayMetrics.widthPixels

    var style: Style = Style.load(ctx)
        set(v) {
            field = v
            buildShader()
            fitKey = ""
            if (item != null) animateTo(tw(), th(), 260L, DecelerateInterpolator(), null)
            animateBubble()
            notifySize()
            invalidate()
        }

    var item: Item? = null
        private set
    var secondary: Item? = null
        private set
    var expanded = false
        private set

    /** Called with the size (in px) the overlay window should have. */
    var sizeCb: ((Int, Int) -> Unit)? = null
    var onToggle: ((Boolean) -> Unit)? = null
    var onSwap: (() -> Unit)? = null

    /** A gesture happened on the collapsed island. The id is one of G.TAP, G.DOUBLE, ... */
    var onGesture: ((Int) -> Unit)? = null

    /** Drag-to-move: total finger movement in pixels since the drag started. */
    var onDrag: ((Float, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    private var dragging = false

    /** Called by the owner when the Move action starts: the rest of the touch moves the island. */
    fun startDrag() {
        dragging = true
        if (style.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private var waveAnim: ValueAnimator? = null
    private var wash: LinearGradient? = null
    private var washCol = 0

    override fun onDetachedFromWindow() {
        waveAnim?.cancel()
        super.onDetachedFromWindow()
    }

    private val reduce: Boolean
        get() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private var curW = 0f
    private var curH = 0f
    private var tgtW = -1f
    private var tgtH = -1f
    private var anim: ValueAnimator? = null

    private var bubT = 0f
    private var bubTarget = 0f
    private var bubAnim: ValueAnimator? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val r2 = RectF()
    private val path = Path()
    private val path2 = Path()
    private val hits = ArrayList<Pair<RectF, Btn>>()
    private var shader: LinearGradient? = null
    private val sm = Matrix()

    private var fitKey = ""
    private var fitVal = 0f

    private val sp: Float get() = d * resources.configuration.fontScale * style.textPct / 100f
    private val flare: Float get() = if (style.notch) style.flare * d else 0f
    private val bubGap: Float get() = 6f * d
    private val padX: Float get() = 12f * d
    private val padY: Float get() = 8f * d

    private fun bubD(): Float = item?.let { compactH(it) } ?: 0f
    private fun bubSpace(): Float = bubGap + bubD()
    private fun totalW(): Float = curW + bubSpace() * bubT

    /** Window size: big enough for where the island is going, plus the invisible touch padding. */
    val winWidth: Int
        get() {
            val tw = if (tgtW >= 0f) tgtW else curW
            val w = max(totalW(), tw + bubSpace() * bubTarget)
            return ceil(w + 2f * padX).toInt().coerceAtLeast(1)
        }
    val winHeight: Int
        get() {
            val t = if (tgtH >= 0f) tgtH else curH
            return ceil(max(curH, t) + padY).toInt().coerceAtLeast(1)
        }

    private fun notifySize() {
        sizeCb?.invoke(winWidth, winHeight)
    }

    private fun ox(): Float = ((width - totalW()) / 2f).coerceAtLeast(0f)

    init {
        buildShader()
    }

    private fun buildShader() {
        val t = style.theme
        shader = if (t.bg1 != t.bg2) {
            LinearGradient(0f, 0f, 1f, 1f, t.bg1, t.bg2, Shader.TileMode.CLAMP)
        } else null
    }

    // ---- sizing -------------------------------------------------------------------------

    /** Width the collapsed content needs: icon + text + the little accessory on the right. */
    private fun iconSize(h: Float): Float =
        (min(26f * d, h - 8f * d) * style.iconPct / 100f).coerceIn(8f * d, max(8f * d, h - 4f * d))

    private fun fitW(i: Item): Float {
        val label = i.compact ?: i.title
        val h = compactH(i)
        val key = "$label|$h|${style.textPct}|${style.iconPct}|${i.badge > 1}|${i.playing}"
        if (key == fitKey) return fitVal
        val s = iconSize(h)
        val pad = max(4f * d, (h - s) / 2f)
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 13f * sp
        val accessory = (i.kind == Kind.MEDIA && i.playing) || i.badge > 1
        fitVal = pad + s + 8f * d + tp.measureText(label) + (if (accessory) 26f * d else 14f * d)
        fitKey = key
        return fitVal
    }

    private fun compactW(i: Item): Float {
        val f = flare
        var base = when (i.kind) {
            Kind.IDLE -> style.idleW * d
            Kind.CHARGE -> style.cW * 0.8f * d
            else -> style.cW * d
        }
        if (style.fit && i.kind != Kind.IDLE) base = min(base, max(fitW(i), style.idleW * d))
        return min(base, screenW - 16f * d - 2f * f - 2f * padX) + 2f * f
    }

    private fun compactH(i: Item): Float = (if (i.kind == Kind.IDLE) style.idleH else style.cH) * d

    private fun expW(): Float =
        max(200f * d, (screenW - 16f * d - 2f * flare - 2f * padX) * style.eWPct / 100f) + 2f * flare

    /**
     * Vertical layout of the opened island. The height slider never crops content: below 100 % the spacing
     * tightens (down to about 70 %), above 100 % the extra room is shared top and bottom.
     */
    private class XM {
        var pad = 0f
        var s = 0f
        var tx = 0f
        var titleLH = 0f
        var subLH = 0f
        var subLines: List<String> = emptyList()
        var headH = 0f
        var detailH = 0f
        var waveH = 0f
        var progH = 0f
        var timeH = 0f
        var btnGap = 0f
        var btnH = 0f
        var total = 0f
    }

    private val xm = XM()
    private var xmKey = 0L

    private fun dens(): Float =
        if (style.eHPct >= 100f) 1f else 0.72f + 0.28f * ((style.eHPct - 70f) / 30f).coerceIn(0f, 1f)

    private fun wrap(text: String, size: Float, width: Float, maxLines: Int): List<String> {
        tp.typeface = Typeface.DEFAULT
        tp.textSize = size
        val out = ArrayList<String>(maxLines)
        var rest = text.replace('\n', ' ').trim()
        if (rest.isEmpty()) return out
        if (width < 24f * d) {
            out.add(TextUtils.ellipsize(rest, tp, width.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString())
            return out
        }
        while (rest.isNotEmpty() && out.size < maxLines) {
            val n = tp.breakText(rest, true, width, null)
            if (n >= rest.length) {
                out.add(rest)
                break
            }
            if (out.size == maxLines - 1) {
                out.add(TextUtils.ellipsize(rest, tp, width, TextUtils.TruncateAt.END).toString())
                break
            }
            var cut = rest.lastIndexOf(' ', n)
            if (cut <= 0) cut = n.coerceAtLeast(1)
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        return out
    }

    private fun metrics(i: Item, w: Float): XM {
        var k = i.subtitle.hashCode().toLong()
        k = k * 31 + i.kind.ordinal
        k = k * 31 + (if (i.detail.isNotEmpty()) 1 else 0)
        k = k * 31 + (if (i.playing) 1 else 0)
        k = k * 31 + (if (style.eco || !style.waveOn) 1 else 0)
        k = k * 31 + i.buttons.size
        k = k * 31 + (if (i.progress >= 0f || i.progressFn != null) 1 else 0)
        k = k * 31 + (if (i.durationMs > 0) 1 else 0)
        k = k * 31 + (if (i.badge > 1) 1 else 0)
        k = k * 31 + w.toInt()
        k = k * 31 + style.textPct.toInt()
        k = k * 31 + style.iconPct.toInt()
        k = k * 31 + style.eHPct.toInt()
        k = k * 31 + (resources.configuration.fontScale * 100f).toInt()
        if (k == xmKey && xm.total > 0f) return xm
        xmKey = k

        val m = xm
        val dn = dens()
        m.pad = (10f + 6f * (dn - 0.72f) / 0.28f) * d
        m.s = (48f * d * style.iconPct / 100f).coerceIn(32f * d, 64f * d)
        m.tx = m.pad + m.s + 12f * d
        m.titleLH = 20f * sp
        m.subLH = 17f * sp
        val lines = if (i.kind == Kind.NOTIF || i.kind == Kind.CLIPBOARD) 3 else 1
        m.subLines = wrap(i.subtitle, 13f * sp, w - m.tx - m.pad, lines)
        m.headH = max(m.s, m.titleLH + m.subLines.size * m.subLH)
        m.detailH = if (i.detail.isNotEmpty()) 4f * d * dn + 16f * sp else 0f
        m.waveH = if (i.kind == Kind.MEDIA && i.playing && !style.eco && style.waveOn) 24f * d else 0f
        val hasProg = i.progress >= 0f || i.progressFn != null
        m.progH = if (hasProg) 10f * d * dn + 4f * d else 0f
        m.timeH = if (hasProg && i.durationMs > 0) 6f * d * dn + 13f * sp else 0f
        m.btnGap = if (i.buttons.isNotEmpty()) 10f * d * dn else 0f
        m.btnH = if (i.buttons.isNotEmpty()) 44f * d * (0.82f + 0.18f * dn) else 0f
        m.total = m.pad + m.headH + m.detailH + m.waveH + m.progH + m.timeH + m.btnGap + m.btnH + m.pad
        return m
    }

    private fun expH(i: Item): Float = metrics(i, expW() - 2f * flare).total * max(1f, style.eHPct / 100f)

    private fun tw(): Float = item?.let { if (expanded) expW() else compactW(it) } ?: 0f
    private fun th(): Float = item?.let { if (expanded) expH(it) else compactH(it) } ?: 0f

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(winWidth, wSpec), resolveSize(winHeight, hSpec))
    }

    // ---- state changes ------------------------------------------------------------------

    private fun dur(base: Long): Long =
        if (reduce) 0L else (base * when (style.animSpeed) {
            0 -> 1.7f
            2 -> 0.6f
            else -> 1f
        }).toLong()

    private class Elastic : TimeInterpolator {
        override fun getInterpolation(t: Float): Float {
            if (t <= 0f || t >= 1f) return t
            return (Math.pow(2.0, -10.0 * t) * sin((t * 10.0 - 0.75) * (2.0 * Math.PI / 3.0)) + 1.0).toFloat()
        }
    }

    /** A gentle wave: swings past the target a few times, each swing smaller than the last. */
    private class Wave : TimeInterpolator {
        override fun getInterpolation(t: Float): Float {
            if (t <= 0f || t >= 1f) return t
            return (1.0 - Math.exp(-5.0 * t) * Math.cos(9.0 * t)).toFloat()
        }
    }

    private fun interp(): TimeInterpolator = when (style.animStyle) {
        1 -> PathInterpolator(0.2f, 0f, 0f, 1f)
        2 -> LinearInterpolator()
        3 -> Elastic()
        4 -> Wave()
        else -> OvershootInterpolator(0.9f)
    }

    /** Arrival animation for a new activity: a quick pop (or a fade in the Fade style). */
    private fun arrive() {
        if (reduce) return
        pivotX = width / 2f
        pivotY = 0f
        animate().cancel()
        if (style.animStyle == 2) {
            alpha = 0.35f
            animate().alpha(1f).setDuration(220L).start()
        } else if (style.animStyle == 4 && style.pulse) {
            // Wave: it squashes wide and flat, then ripples back to normal.
            waveAnim?.cancel()
            val va = ValueAnimator.ofFloat(0f, 1f)
            va.duration = 520L
            va.addUpdateListener {
                val t = it.animatedValue as Float
                val sw = (Math.exp(-5.0 * t) * Math.sin(14.0 * t)).toFloat() * 0.07f
                scaleX = 1f + sw
                scaleY = 1f - sw * 0.8f
            }
            va.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    scaleX = 1f
                    scaleY = 1f
                }
            })
            waveAnim = va
            va.start()
        } else if (style.pulse) {
            scaleX = 0.93f
            scaleY = 0.93f
            animate().scaleX(1f).scaleY(1f).setDuration(280L).setInterpolator(OvershootInterpolator(2.2f)).start()
        }
    }

    fun bind(i: Item, second: Item? = null) {
        val first = item == null
        val changed = !first && (item?.key != i.key || item?.kind != i.kind)
        item = i
        secondary = if (style.split && !style.notch) second else null
        if (first) {
            expanded = false
            bubT = 0f
            bubTarget = 0f
            tgtW = -1f
            tgtH = -1f
            curW = tw() * 0.5f
            curH = th() * 0.6f
        }
        animateTo(tw(), th(), dur(320), interp(), null)
        animateBubble()
        notifySize()
        invalidate()
        if (changed) arrive()
    }

    fun setExpanded(v: Boolean) {
        if (expanded == v || item == null) return
        expanded = v
        if (style.haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        animateTo(tw(), th(), dur(340), interp(), null)
        animateBubble()
        notifySize()
    }

    fun hide(end: () -> Unit) {
        bubAnim?.cancel()
        bubT = 0f
        bubTarget = 0f
        animateTo(curW * 0.55f, curH * 0.5f, dur(160), AccelerateInterpolator(), {
            item = null
            secondary = null
            expanded = false
            end()
        })
    }

    private fun animateBubble() {
        val target = if (secondary != null && !expanded && !style.notch) 1f else 0f
        if (bubTarget == target && (bubAnim?.isRunning == true || bubT == target)) return
        bubTarget = target
        bubAnim?.cancel()
        bubAnim = ValueAnimator.ofFloat(bubT, target).apply {
            duration = dur(300)
            interpolator = if (target > 0f) OvershootInterpolator(0.8f) else DecelerateInterpolator()
            addUpdateListener { va ->
                bubT = va.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(a: Animator) {
                    if (!cancelled) notifySize()
                }
            })
            start()
        }
    }

    private fun animateTo(w1: Float, h1: Float, dur: Long, ip: TimeInterpolator, end: (() -> Unit)?) {
        if (anim?.isRunning == true && tgtW == w1 && tgtH == h1) return
        tgtW = w1
        tgtH = h1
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
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(a: Animator) {
                    if (cancelled) return
                    curW = w1
                    curH = h1
                    notifySize() // now it is safe to shrink the window
                    end?.invoke()
                }
            })
            start()
        }
    }

    // ---- touch: reacts on touch-down, swipes fire as soon as the finger has moved enough -------

    private var downX = 0f
    private var downY = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var pressed = false
    private var consumed = false
    private var lastTap = 0L
    private var pressedBtn: Btn? = null

    private val singleTap = Runnable { onGesture?.invoke(G.TAP) }

    private val longRun = Runnable {
        if (pressed && !consumed) {
            consumed = true
            clearBtn()
            setPress(false)
            removeCallbacks(singleTap)
            if (style.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onGesture?.invoke(G.LONG)
        }
    }

    private fun setPress(on: Boolean) {
        pivotX = width / 2f
        pivotY = 0f
        animate().cancel()
        animate()
            .scaleX(if (on) 0.96f else 1f)
            .scaleY(if (on) 0.96f else 1f)
            .setDuration(if (on) 60L else 150L)
            .setInterpolator(if (on) DecelerateInterpolator() else OvershootInterpolator(2f))
            .start()
    }

    private fun clearBtn() {
        if (pressedBtn != null) {
            pressedBtn = null
            invalidate()
        }
    }

    private fun buttonAt(rawX: Float, rawY: Float): Btn? {
        val cx = rawX - ox() - flare
        val tol = 6f * d
        return hits.firstOrNull {
            cx >= it.first.left - tol && cx <= it.first.right + tol &&
                    rawY >= it.first.top - tol && rawY <= it.first.bottom + tol
        }?.second
    }

    private fun finishGesture() {
        clearBtn()
        consumed = true
        removeCallbacks(longRun)
        setPress(false)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // Sensitivity: 100 % is normal. Higher means shorter swipes are enough.
        val k = 100f / style.sens.coerceIn(40f, 200f)
        val slop = 14f * d * k
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                if (expanded) onToggle?.invoke(false)
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                downRawX = e.rawX
                downRawY = e.rawY
                pressed = true
                consumed = false
                pressedBtn = if (expanded) buttonAt(e.x, e.y) else null
                if (pressedBtn != null) invalidate() else setPress(true)
                postDelayed(longRun, 420L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    onDrag?.invoke(e.rawX - downRawX, e.rawY - downRawY)
                    return true
                }
                if (!pressed || consumed) return true
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) > slop || abs(dy) > slop) removeCallbacks(longRun)
                if (dy < -24f * d * k && abs(dy) > abs(dx)) {
                    finishGesture()
                    if (expanded) onToggle?.invoke(false) else onGesture?.invoke(G.UP)
                } else if (dy > 24f * d * k && abs(dy) > abs(dx)) {
                    finishGesture()
                    if (!expanded) onGesture?.invoke(G.DOWN)
                } else if (abs(dx) > 32f * d * k && abs(dx) > abs(dy)) {
                    finishGesture()
                    if (!expanded) onGesture?.invoke(if (dx < 0) G.LEFT else G.RIGHT)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longRun)
                clearBtn()
                val wasPressed = pressed
                pressed = false
                setPress(false)
                if (dragging) {
                    dragging = false
                    onDragEnd?.invoke()
                    return true
                }
                if (wasPressed && !consumed) {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (dx * dx + dy * dy <= slop * slop * 2.2f) handleTap(e.x, e.y)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRun)
                clearBtn()
                pressed = false
                setPress(false)
                if (dragging) {
                    dragging = false
                    onDragEnd?.invoke()
                }
                return true
            }
        }
        return true
    }

    private fun handleTap(rawX: Float, rawY: Float) {
        val i = item ?: return
        val x = rawX - ox()
        if (!expanded) {
            if (secondary != null && bubT > 0.5f && x > curW + bubGap * 0.5f) {
                onSwap?.invoke() // tap the bubble: it becomes the main activity
                return
            }
            if (style.gestures[G.DOUBLE] == Act.NONE) {
                onGesture?.invoke(G.TAP) // no double tap set: react at once, no waiting
            } else {
                val now = SystemClock.uptimeMillis()
                if (now - lastTap < 280L) {
                    lastTap = 0L
                    removeCallbacks(singleTap)
                    onGesture?.invoke(G.DOUBLE)
                } else {
                    lastTap = now
                    postDelayed(singleTap, 260L)
                }
            }
            return
        }
        if (x < 0f || x > curW || rawY > curH + 4f * d) {
            onToggle?.invoke(false)
            return
        }
        val cx = x - flare
        val tol = 6f * d
        val hit = hits.firstOrNull {
            cx >= it.first.left - tol && cx <= it.first.right + tol &&
                    rawY >= it.first.top - tol && rawY <= it.first.bottom + tol
        }
        if (hit != null) {
            hit.second.onClick()
        } else {
            i.onOpen?.invoke()
            onToggle?.invoke(false)
        }
    }

    // ---- drawing ------------------------------------------------------------------------

    private fun buildPath(w: Float, h: Float, f: Float, rad: Float) {
        path.reset()
        if (!style.notch) {
            r.set(0f, 0f, w, h)
            path.addRoundRect(r, rad, rad, Path.Direction.CW)
            return
        }
        val rr = min(rad, max(0f, h - f)).coerceAtMost((w - 2f * f) / 2f).coerceAtLeast(0f)
        path.moveTo(0f, 0f)
        path.lineTo(w, 0f)
        path.quadTo(w - f, 0f, w - f, f)
        path.lineTo(w - f, h - rr)
        path.quadTo(w - f, h, w - f - rr, h)
        path.lineTo(f + rr, h)
        path.quadTo(f, h, f, h - rr)
        path.lineTo(f, f)
        path.quadTo(f, 0f, 0f, 0f)
        path.close()
    }

    private fun fillBackground(x: Float, y: Float, w: Float, h: Float, drawShape: () -> Unit) {
        val st = style
        p.style = Paint.Style.FILL
        val sh = shader
        if (sh != null) {
            sm.setScale(w, h)
            sm.postTranslate(x, y)
            sh.setLocalMatrix(sm)
            p.shader = sh
            p.color = Color.BLACK
            p.alpha = (255 * st.opacity / 100f).toInt()
        } else {
            p.shader = null
            p.color = alphaOf(st.theme.bg1, st.opacity / 100f)
        }
        drawShape()
        p.shader = null
    }

    override fun onDraw(c: Canvas) {
        val i = item ?: return
        val st = style
        val th = st.theme
        val w = curW
        val h = curH
        val f = flare
        val cw = compactW(i)
        val ew = expW()
        val t = if (ew > cw) ((w - cw) / (ew - cw)).coerceIn(0f, 1f) else 0f

        val radC = compactH(i) / 2f * st.rCPct / 100f
        val radE = st.rE * d
        val rad = (radC + (radE - radC) * t).coerceAtMost(h / 2f).coerceAtLeast(0f)
        buildPath(w, h, f, rad)

        c.save()
        c.translate(ox(), 0f)

        if (st.shadow > 0f) {
            p.style = Paint.Style.STROKE
            for (k in 1..3) {
                p.strokeWidth = k * 3f * d
                p.color = Color.argb((st.shadow * 0.8f / (k + 1)).toInt().coerceIn(0, 255), 0, 0, 0)
                c.drawPath(path, p)
            }
            p.style = Paint.Style.FILL
        }

        fillBackground(0f, 0f, w, h) { c.drawPath(path, p) }

        val edgeW = if (st.border > 0f) st.border else th.edgeDp
        if (edgeW > 0f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = edgeW * d * 2f
            p.color = when {
                st.borderColor != 0 -> st.borderColor
                th.edge != 0 -> th.edge
                else -> alphaOf(th.text, 0.35f)
            }
            c.save()
            c.clipPath(path)
            c.drawPath(path, p)
            c.restore()
            p.style = Paint.Style.FILL
        } else if (t > 0.05f) {
            // hairline highlight, so the island has a soft glass edge
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f * d
            p.color = alphaOf(th.text, 0.10f * t)
            c.save()
            c.clipPath(path)
            c.drawPath(path, p)
            c.restore()
            p.style = Paint.Style.FILL
        }

        val bw = w - 2f * f
        c.save()
        c.clipPath(path)
        if (t > 0.3f && i.kind != Kind.MEDIA && i.kind != Kind.IDLE) {
            // a soft glow of the activity's colour at the top of the opened card
            val ac = accentFor(i)
            if (wash == null || washCol != ac) {
                wash = LinearGradient(0f, 0f, 0f, 110f * d, alphaOf(ac, 0.22f), alphaOf(ac, 0f), Shader.TileMode.CLAMP)
                washCol = ac
            }
            p.shader = wash
            p.alpha = (255 * ((t - 0.3f) / 0.7f).coerceIn(0f, 1f)).toInt()
            c.drawRect(0f, 0f, w, min(h, 110f * d), p)
            p.shader = null
            p.alpha = 255
        }
        c.translate(f, 0f)
        val ca = (1f - t * 2.2f).coerceIn(0f, 1f)
        if (ca > 0f) drawCompact(c, i, bw, h, ca)
        val ea = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
        // Album artwork as a soft background while the music card is open.
        val art = i.icon
        if (ea > 0f && i.kind == Kind.MEDIA && art != null && style.artBg) {
            r2.set(0f, 0f, bw, h)
            p.alpha = (255 * 0.22f * ea).toInt()
            c.drawBitmap(art, null, r2, p)
            p.alpha = 255
        }
        if (ea > 0f) drawExpanded(c, i, ea) else hits.clear()
        c.restore()

        if (bubT > 0.02f && secondary != null) drawBubble(c, i)
        c.restore()

        // Gentle animation for recording and charging only, and never when eco mode is on.
        if (!st.eco && isShown && (i.kind == Kind.RECORDING || (i.kind == Kind.CHARGE && i.playing))) {
            postInvalidateDelayed(90)
        }
    }

    private fun accentFor(i: Item): Int = if (i.accent != 0) i.accent else accentOf(i.kind)

    private fun pulseScale(i: Item): Float =
        if (!style.eco && (i.kind == Kind.RECORDING || (i.kind == Kind.CHARGE && i.playing)))
            0.92f + 0.08f * sin(SystemClock.uptimeMillis() / 220.0).toFloat()
        else 1f

    /** The split bubble: a second ongoing activity as a small circle with a progress ring. */
    private fun drawBubble(c: Canvas, i: Item) {
        val s = secondary ?: return
        val th = style.theme
        val bd = min(compactH(i), curH)
        val cx = curW + bubGap + bd / 2f
        val cy = curH / 2f
        val rr = bd / 2f * bubT.coerceIn(0f, 1.2f)

        fillBackground(cx - bd / 2f, cy - bd / 2f, bd, bd) { c.drawCircle(cx, cy, rr, p) }
        if (bubT < 0.5f) return
        val a = ((bubT - 0.5f) * 2f).coerceIn(0f, 1f)

        val frac = s.progressFn?.invoke() ?: s.progress
        if (frac >= 0f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f * d
            r2.set(cx - rr + 3f * d, cy - rr + 3f * d, cx + rr - 3f * d, cy + rr - 3f * d)
            p.color = alphaOf(th.track, a)
            c.drawArc(r2, 0f, 360f, false, p)
            p.color = alphaOf(accentFor(s), a)
            c.drawArc(r2, -90f, 360f * frac.coerceIn(0f, 1f), false, p)
            p.style = Paint.Style.FILL
        }
        val isz = rr * 1.1f
        drawIcon(c, s, cx - isz / 2f, cy - isz / 2f, isz, a)
        if (a > 0.99f && s.progressFn != null) postInvalidateDelayed(1000)
    }

    private fun accentOf(k: Kind): Int {
        val a = style.theme.accent
        return if (a != 0) a else kindColor(k)
    }

    private fun drawCompact(c: Canvas, i: Item, w: Float, h: Float, a: Float) {
        val th = style.theme
        tp.textAlign = Paint.Align.LEFT

        if (i.kind == Kind.IDLE) {
            val txt = i.compact.orEmpty()
            if (txt.isNotEmpty()) {
                tp.typeface = Typeface.DEFAULT_BOLD
                tp.textSize = min(13f * sp, h * 0.5f)
                tp.color = alphaOf(th.text, a)
                tp.textAlign = Paint.Align.CENTER
                val fm = tp.fontMetrics
                val label = TextUtils.ellipsize(txt, tp, (w - 12f * d).coerceAtLeast(0f), TextUtils.TruncateAt.END)
                c.drawText(label.toString(), w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, tp)
                tp.textAlign = Paint.Align.LEFT
            }
            return
        }

        val s = iconSize(h)
        val pad = max(4f * d, (h - s) / 2f)
        drawIcon(c, i, pad, (h - s) / 2f, s, a)

        val eq = i.kind == Kind.MEDIA && i.playing
        val badge = i.badge > 1
        val tx = pad + s + 8f * d
        val right = w - pad - (if (eq || badge) 26f * d else 12f * d)

        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 13f * sp
        tp.color = alphaOf(th.text, a)
        val label = TextUtils.ellipsize(
            i.compact ?: i.title, tp, (right - tx).coerceAtLeast(0f), TextUtils.TruncateAt.END
        ).toString()
        val fm = tp.fontMetrics
        c.drawText(label, tx, h / 2f - (fm.ascent + fm.descent) / 2f, tp)

        if (eq && !style.eco && style.waveOn) {
            val bw = 3.5f * d
            var x = w - pad - 18f * d
            p.color = alphaOf(accentOf(Kind.MEDIA), a)
            val now = SystemClock.uptimeMillis() / 140.0
            for (k in 0 until 3) {
                val bh = (5f + 9f * (0.5f + 0.5f * sin(now + k * 1.9)).toFloat()) * d
                r2.set(x, h / 2f - bh / 2f, x + bw, h / 2f + bh / 2f)
                c.drawRoundRect(r2, bw / 2f, bw / 2f, p)
                x += bw + 2.5f * d
            }
            if (a > 0.99f) postInvalidateDelayed(140)
        } else if (badge) {
            drawBadge(c, i.badge, w - pad - 9f * d, h / 2f, a)
        }
    }

    private fun drawBadge(c: Canvas, n: Int, cx: Float, cy: Float, a: Float) {
        p.color = alphaOf(accentOf(Kind.NOTIF), a)
        c.drawCircle(cx, cy, 9f * d, p)
        tp.textAlign = Paint.Align.CENTER
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 10f * sp
        tp.color = alphaOf(Color.WHITE, a)
        val fm = tp.fontMetrics
        c.drawText(if (n > 9) "9+" else n.toString(), cx, cy - (fm.ascent + fm.descent) / 2f, tp)
        tp.textAlign = Paint.Align.LEFT
    }

    private fun drawExpanded(c: Canvas, i: Item, a: Float) {
        val th = style.theme
        val w = expW() - 2f * flare
        val m = metrics(i, w)
        val dn = dens()
        val off = ((expH(i) - m.total) / 2f).coerceAtLeast(0f)
        val pad = m.pad
        val y0 = off + pad

        drawIcon(c, i, pad, y0 + (m.headH - m.s) / 2f, m.s, a)

        val badge = i.badge > 1
        val textH = m.titleLH + m.subLines.size * m.subLH
        val top = y0 + (m.headH - textH) / 2f
        tp.textAlign = Paint.Align.LEFT
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = 16f * sp
        tp.color = alphaOf(th.text, a)
        val maxW = (w - m.tx - pad - (if (badge) 26f * d else 0f)).coerceAtLeast(0f)
        c.drawText(TextUtils.ellipsize(i.title, tp, maxW, TextUtils.TruncateAt.END).toString(), m.tx, top + m.titleLH * 0.78f, tp)
        if (m.subLines.isNotEmpty()) {
            tp.typeface = Typeface.DEFAULT
            tp.textSize = 13f * sp
            tp.color = alphaOf(th.sub, a)
            for (k in m.subLines.indices) {
                c.drawText(m.subLines[k], m.tx, top + m.titleLH + k * m.subLH + m.subLH * 0.75f, tp)
            }
        }
        if (badge) drawBadge(c, i.badge, w - pad - 9f * d, y0 + 12f * d, a)

        var y = y0 + m.headH
        if (m.detailH > 0f) {
            tp.typeface = Typeface.DEFAULT
            tp.textSize = 12f * sp
            tp.color = alphaOf(th.sub, a)
            tp.textAlign = Paint.Align.LEFT
            c.drawText(
                TextUtils.ellipsize(i.detail, tp, (w - 2f * pad).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString(),
                pad, y + m.detailH - 4f * sp, tp
            )
            y += m.detailH
        }

        if (i.fx == 1 && !style.eco) drawRain(c, w, curH, a, accentFor(i))

        if (m.waveH > 0f) {
            val now = SystemClock.uptimeMillis() / 180.0
            val n = ((w - 2f * pad) / (6f * d)).toInt().coerceAtLeast(1)
            p.color = alphaOf(accentFor(i), a * 0.85f)
            val base = y + m.waveH - 4f * d
            for (k in 0 until n) {
                val v = 0.5f + 0.5f * sin(now + k * 0.55).toFloat() * (0.6f + 0.4f * sin(now * 0.7 + k * 1.3).toFloat())
                val bh = (3f + 15f * v.coerceIn(0f, 1f)) * d
                val bx = pad + k * 6f * d
                r2.set(bx, base - bh, bx + 3.5f * d, base)
                c.drawRoundRect(r2, 1.7f * d, 1.7f * d, p)
            }
            y += m.waveH
            if (a > 0.99f) postInvalidateDelayed(90)
        }

        if (m.progH > 0f) {
            val frac = (i.progressFn?.invoke() ?: i.progress).coerceIn(0f, 1f)
            val by = y + 10f * d * dn
            r2.set(pad, by, w - pad, by + 4f * d)
            p.color = alphaOf(th.track, a)
            c.drawRoundRect(r2, 2f * d, 2f * d, p)
            r2.right = pad + (w - 2f * pad) * frac
            var fill = if (i.kind == Kind.MEDIA) th.text else accentFor(i)
            if (i.kind == Kind.CHARGE && i.playing && !style.eco) {
                fill = alphaOf(fill, 0.7f + 0.3f * sin(SystemClock.uptimeMillis() / 260.0).toFloat())
            }
            p.color = alphaOf(fill, a)
            c.drawRoundRect(r2, 2f * d, 2f * d, p)
            y += m.progH
            if (m.timeH > 0f) {
                tp.typeface = Typeface.DEFAULT
                tp.textSize = 11f * sp
                tp.color = alphaOf(th.sub, a)
                val ty = y + m.timeH - 2f * sp
                tp.textAlign = Paint.Align.LEFT
                c.drawText(Parse.fmtDuration((frac * i.durationMs).toLong(), false), pad, ty, tp)
                tp.textAlign = Paint.Align.RIGHT
                c.drawText(Parse.fmtDuration(i.durationMs, false), w - pad, ty, tp)
                tp.textAlign = Paint.Align.LEFT
                y += m.timeH
            }
        }

        hits.clear()
        if (i.buttons.isNotEmpty()) drawButtons(c, i, w, y + m.btnGap, m.btnH, pad, a)

        if (a > 0.99f && i.progressFn != null) postInvalidateDelayed(1000)
    }

    /** Buttons share the row equally. A button shows its icon, and its label too when there is room. */
    private fun drawButtons(c: Canvas, i: Item, w: Float, top: Float, bh: Float, pad: Float, a: Float) {
        val th = style.theme
        val n = i.buttons.size
        val gap = (if (n >= 4) 6f else 10f) * d
        val bw = (w - 2f * pad - gap * (n - 1)) / n
        i.buttons.forEachIndexed { k, b ->
            val l = pad + k * (bw + gap)
            val rect = RectF(l, top, l + bw, top + bh)
            val strong = b.color != 0
            p.style = Paint.Style.FILL
            p.color = alphaOf(if (strong) b.color else th.btn, a)
            c.drawRoundRect(rect, bh / 2f, bh / 2f, p)
            if (b === pressedBtn) {
                p.color = alphaOf(Color.BLACK, 0.28f * a)
                c.drawRoundRect(rect, bh / 2f, bh / 2f, p)
            }
            val fg = if (strong) Color.WHITE else th.text
            val isz = min(20f * d, bh - 14f * d)
            val showLabel = b.label.isNotBlank() && b.iconId >= 0 && bw >= 96f * d
            if (b.iconId >= 0) {
                if (showLabel) {
                    tp.typeface = Typeface.DEFAULT_BOLD
                    tp.textSize = 13f * sp
                    val room = bw - isz - 6f * d - 20f * d
                    val label = TextUtils.ellipsize(b.label, tp, room.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
                    val tw = tp.measureText(label)
                    val sx = rect.centerX() - (isz + 6f * d + tw) / 2f
                    Icons.draw(c, b.iconId, sx + isz / 2f, rect.centerY(), isz, alphaOf(fg, a))
                    tp.color = alphaOf(fg, a)
                    tp.textAlign = Paint.Align.LEFT
                    val fm = tp.fontMetrics
                    c.drawText(label, sx + isz + 6f * d, rect.centerY() - (fm.ascent + fm.descent) / 2f, tp)
                } else {
                    Icons.draw(c, b.iconId, rect.centerX(), rect.centerY(), isz, alphaOf(fg, a))
                }
            } else if (b.icon != null) {
                val q = min(bh - 12f * d, bw - 8f * d).coerceAtLeast(8f * d)
                r2.set(rect.centerX() - q / 2f, rect.centerY() - q / 2f, rect.centerX() + q / 2f, rect.centerY() + q / 2f)
                c.save()
                path2.reset()
                path2.addRoundRect(r2, q * 0.25f, q * 0.25f, Path.Direction.CW)
                c.clipPath(path2)
                p.alpha = (255 * a).toInt()
                c.drawBitmap(b.icon, null, r2, p)
                p.alpha = 255
                c.restore()
            } else if (b.glyph == Glyph.NONE) {
                tp.typeface = Typeface.DEFAULT_BOLD
                tp.color = alphaOf(fg, a)
                tp.textAlign = Paint.Align.CENTER
                val avail = (bw - 12f * d).coerceAtLeast(0f)
                var ts = 14f * sp
                tp.textSize = ts
                if (tp.measureText(b.label) > avail) {
                    ts = 12f * sp
                    tp.textSize = ts
                    if (tp.measureText(b.label) > avail) {
                        ts = 10.5f * sp
                        tp.textSize = ts
                    }
                }
                val fm = tp.fontMetrics
                val label = TextUtils.ellipsize(b.label, tp, avail, TextUtils.TruncateAt.END).toString()
                c.drawText(label, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, tp)
                tp.textAlign = Paint.Align.LEFT
            } else {
                drawGlyph(c, b.glyph, rect.centerX(), rect.centerY(), min(18f * d, bh - 16f * d), alphaOf(fg, a))
            }
            hits.add(Pair(rect, b))
        }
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
            val ps = pulseScale(i)
            p.color = alphaOf(accentFor(i), a)
            c.drawCircle(x + s / 2f, y + s / 2f, s / 2f * ps, p)
            Icons.draw(c, if (i.iconId >= 0) i.iconId else kindIcon(i.kind), x + s / 2f, y + s / 2f, s * 0.56f, alphaOf(Color.WHITE, a))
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

    private fun drawRain(c: Canvas, w: Float, h: Float, a: Float, col: Int) {
        val now = SystemClock.uptimeMillis() / 9L
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f * d
        p.color = alphaOf(col, a * 0.35f)
        for (k in 0 until 14) {
            val x = (k * 37L * d.toLong().coerceAtLeast(1L)) % w.toLong().coerceAtLeast(1L)
            val y = ((now + k * 53L) % h.toLong().coerceAtLeast(1L)).toFloat()
            c.drawLine(x.toFloat(), y, x.toFloat() - 3f * d, y + 9f * d, p)
        }
        p.style = Paint.Style.FILL
        if (a > 0.99f) postInvalidateDelayed(66)
    }

    private fun kindColor(k: Kind): Int = when (k) {
        Kind.IDLE -> 0xFF636366.toInt()
        Kind.CALL -> 0xFF30D158.toInt()
        Kind.ALARM -> 0xFFFF9F0A.toInt()
        Kind.TIMER -> 0xFFFF9F0A.toInt()
        Kind.MEDIA -> 0xFFFF375F.toInt()
        Kind.NOTIF -> 0xFF0A84FF.toInt()
        Kind.CHARGE -> 0xFF30D158.toInt()
        Kind.LIVE -> 0xFF5E5CE6.toInt()
        Kind.VOLUME -> 0xFF64D2FF.toInt()
        Kind.PAYMENT -> 0xFF30D158.toInt()
        Kind.RECORDING -> 0xFFFF453A.toInt()
        Kind.WEATHER -> 0xFF64A0FF.toInt()
        Kind.CLIPBOARD -> 0xFF8E8E93.toInt()
        Kind.FOCUS -> 0xFF5E5CE6.toInt()
        Kind.LAUNCHER -> 0xFF0A84FF.toInt()
        Kind.NAV -> 0xFF30B0C7.toInt()
        Kind.VOICE -> 0xFFFF9F0A.toInt()
    }

    private fun kindIcon(k: Kind): Int = when (k) {
        Kind.IDLE -> Ic.CLOCK
        Kind.CALL -> Ic.PHONE
        Kind.ALARM -> Ic.CLOCK
        Kind.TIMER -> Ic.TIMER
        Kind.MEDIA -> Ic.MUSIC
        Kind.NOTIF -> Ic.BELL
        Kind.CHARGE -> Ic.BOLT
        Kind.LIVE -> Ic.PIN
        Kind.VOLUME -> Ic.VOLUME
        Kind.PAYMENT -> Ic.WALLET
        Kind.RECORDING -> Ic.REC
        Kind.WEATHER -> Ic.CLOUD
        Kind.CLIPBOARD -> Ic.CLIP
        Kind.FOCUS -> Ic.FOCUS
        Kind.LAUNCHER -> Ic.GRID
        Kind.NAV -> Ic.NAV
        Kind.VOICE -> Ic.MIC
    }
}
