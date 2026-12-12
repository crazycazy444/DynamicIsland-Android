package com.example.dynamicisland

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.WindowManager
import kotlin.math.min

/**
 * Brain of the island. It is a NotificationListenerService, so Android keeps it alive for us
 * and it costs nothing while nothing is happening. The overlay window only exists while there
 * is something to show, and is removed again afterwards.
 *
 * Priority: call > notification/charging flash > timer > media.
 */
class IslandService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: IslandService? = null

        const val PREFS = "cfg"
        const val KEY_Y = "y"

        private val SKIP_CATEGORIES = setOf(
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_STATUS
        )
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val dens: Float get() = resources.displayMetrics.density

    private var view: IslandView? = null
    private var attached = false
    private var lp: WindowManager.LayoutParams? = null

    private var call: Item? = null
    private var flashItem: Item? = null
    private var timer: Item? = null
    private var media: Item? = null

    private var timerEnd = 0L
    private var timerTotal = 1L

    private var msm: MediaSessionManager? = null
    private var ctrl: MediaController? = null
    private var dismissedTitle: String? = null
    private var artKey: String? = null
    private var artBmp: Bitmap? = null
    private var artIsFallback = false
    private var receiversOn = false

    // ---- lifecycle ----------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onListenerConnected() {
        instance = this
        startMedia()
        registerPower()
    }

    override fun onListenerDisconnected() {
        teardown()
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        h.removeCallbacksAndMessages(null)
        ctrl?.unregisterCallback(mediaCb)
        ctrl = null
        try {
            msm?.removeOnActiveSessionsChangedListener(sessListener)
        } catch (e: Exception) {
        }
        if (receiversOn) {
            try {
                unregisterReceiver(power)
            } catch (e: Exception) {
            }
            receiversOn = false
        }
        val v = view
        if (v != null && attached) {
            try {
                wm.removeView(v)
            } catch (e: Exception) {
            }
        }
        attached = false
        view = null
        call = null
        flashItem = null
        timer = null
        media = null
        if (instance === this) instance = null
    }

    // ---- window -------------------------------------------------------------------------

    private fun offsetPx(): Int =
        (getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_Y, 6) * dens).toInt()

    private fun params(w: Int, hh: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        return WindowManager.LayoutParams(
            w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = offsetPx()
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    /** Called from the settings screen when the "distance from top" slider moves. */
    fun applyOffset() {
        val l = lp ?: return
        val v = view ?: return
        if (!attached) return
        l.y = offsetPx()
        try {
            wm.updateViewLayout(v, l)
        } catch (e: Exception) {
        }
    }

    private fun pick(): Item? = call ?: flashItem ?: timer ?: media

    private fun render() {
        val cur = pick()
        if (cur == null) {
            hideIsland()
            return
        }
        if (!Settings.canDrawOverlays(this)) return

        val v = view ?: IslandView(this).also { nv ->
            nv.sizeCb = { w, hh ->
                val l = lp
                if (attached && l != null) {
                    l.width = min(w, resources.displayMetrics.widthPixels)
                    l.height = hh
                    try {
                        wm.updateViewLayout(nv, l)
                    } catch (e: Exception) {
                    }
                }
            }
            nv.onToggle = { ex ->
                nv.setExpanded(ex)
                scheduleCollapse(ex)
            }
            nv.onDismiss = { dismissCurrent() }
            view = nv
        }

        v.bind(cur)
        if (!attached) {
            val l = params(v.widthPx, v.heightPx)
            lp = l
            try {
                wm.addView(v, l)
                attached = true
            } catch (e: Exception) {
                return
            }
        }
        if (cur.autoExpand) {
            cur.autoExpand = false
            v.setExpanded(true)
            scheduleCollapse(true)
        }
    }

    private fun hideIsland() {
        val v = view ?: return
        if (!attached) return
        h.removeCallbacks(collapse)
        v.hide {
            try {
                wm.removeView(v)
            } catch (e: Exception) {
            }
            attached = false
            if (pick() != null) render()
        }
    }

    private val collapse = Runnable { view?.setExpanded(false) }

    private fun scheduleCollapse(expanded: Boolean) {
        h.removeCallbacks(collapse)
        if (expanded && pick()?.kind != Kind.CALL) h.postDelayed(collapse, 9000)
    }

    private fun dismissCurrent() {
        val cur = pick() ?: return
        when {
            cur === call -> call = null
            cur === flashItem -> {
                flashItem = null
                h.removeCallbacks(clearFlash)
            }
            cur === timer -> {
                timer = null
                h.removeCallbacks(tick)
            }
            else -> {
                dismissedTitle = media?.title
                media = null
            }
        }
        render()
    }

    // ---- short-lived items (notifications, charging, alerts) ----------------------------

    private val clearFlash = object : Runnable {
        override fun run() {
            if (attached && view?.expanded == true) {
                h.postDelayed(this, 2500)
                return
            }
            flashItem = null
            render()
        }
    }

    private fun flash(i: Item, ms: Long = 4500) {
        flashItem = i
        h.removeCallbacks(clearFlash)
        h.postDelayed(clearFlash, ms)
        render()
    }

    fun demo() {
        flash(
            Item(
                Kind.NOTIF, "Dynamic Island", "Tap to expand · long-press or swipe up to dismiss",
                compact = "Dynamic Island is working ✓",
                buttons = listOf(Btn("Nice") {
                    flashItem = null
                    render()
                })
            ), 8000
        )
    }

    // ---- notifications and calls --------------------------------------------------------

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            handle(sbn)
        } catch (e: Exception) {
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (call?.key == sbn.key) {
            call = null
            render()
        } else if (flashItem?.key == sbn.key) {
            flashItem = null
            render()
        }
    }

    private fun handle(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        if (ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) return // media is handled by the session

        val isCall = n.category == Notification.CATEGORY_CALL
        if (!isCall) {
            if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
            if (n.category != null && n.category in SKIP_CATEGORIES) return
            // Skip silent notifications, the same ones that don't make a sound or pop up.
            val rm = NotificationListenerService.Ranking()
            if (currentRanking.getRanking(sbn.key, rm) && rm.importance < NotificationManager.IMPORTANCE_DEFAULT) return
        }

        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val app = appLabel(sbn.packageName)
        val actions = (n.actions ?: emptyArray())
            .filter { it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }
            .take(2)
        val buttons = actions.map { a ->
            val label = a.title.toString()
            Btn(label = label, color = if (isCall) callColor(label) else 0xFF2C2C2E.toInt()) {
                try {
                    a.actionIntent.send()
                } catch (e: Exception) {
                }
            }
        }
        val compact = when {
            title.isBlank() -> text
            text.isBlank() -> title
            else -> "$title · $text"
        }
        val newCall = isCall && call?.key != sbn.key
        val item = Item(
            kind = if (isCall) Kind.CALL else Kind.NOTIF,
            title = title.ifBlank { app },
            subtitle = text.ifBlank { app },
            key = sbn.key,
            compact = compact,
            icon = iconFor(n, sbn.packageName),
            buttons = buttons,
            autoExpand = newCall && buttons.isNotEmpty(),
            onOpen = {
                try {
                    n.contentIntent?.send()
                } catch (e: Exception) {
                }
            }
        )
        if (isCall) {
            call = item
            render()
        } else {
            flash(item)
        }
    }

    private fun callColor(label: String): Int {
        val l = label.lowercase()
        return when {
            listOf("decline", "reject", "hang", "end", "dismiss").any { l.contains(it) } -> 0xFFFF453A.toInt()
            listOf("answer", "accept").any { l.contains(it) } -> 0xFF30D158.toInt()
            else -> 0xFF2C2C2E.toInt()
        }
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun iconFor(n: Notification, pkg: String): Bitmap? = try {
        val dr: Drawable? = n.getLargeIcon()?.loadDrawable(this) ?: packageManager.getApplicationIcon(pkg)
        dr?.let { toBmp(it, 128) }
    } catch (e: Exception) {
        null
    }

    private fun toBmp(d: Drawable, s: Int): Bitmap {
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s)
        d.draw(Canvas(b))
        return b
    }

    private fun openApp(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    // ---- media --------------------------------------------------------------------------

    private val sessListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> pickController(list) }

    private val mediaCb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            refreshControllers()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateMedia()
        }

        override fun onSessionDestroyed() {
            refreshControllers()
        }
    }

    private val dropMedia = Runnable {
        media = null
        render()
    }

    private fun startMedia() {
        try {
            val m = getSystemService(MediaSessionManager::class.java)
            msm = m
            m.addOnActiveSessionsChangedListener(sessListener, ComponentName(this, IslandService::class.java), h)
            refreshControllers()
        } catch (e: SecurityException) {
        }
    }

    private fun refreshControllers() {
        val list = try {
            msm?.getActiveSessions(ComponentName(this, IslandService::class.java))
        } catch (e: Exception) {
            null
        }
        pickController(list)
    }

    private fun pickController(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        ctrl?.unregisterCallback(mediaCb)
        ctrl = best
        best?.registerCallback(mediaCb, h)
        updateMedia()
    }

    private fun updateMedia() {
        h.removeCallbacks(dropMedia)
        val c = ctrl
        val md = c?.metadata
        val st = c?.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (c == null || md == null || st == null || title.isNullOrBlank()) {
            media = null
            render()
            return
        }
        val playing = st.state == PlaybackState.STATE_PLAYING || st.state == PlaybackState.STATE_BUFFERING
        val paused = st.state == PlaybackState.STATE_PAUSED
        if (dismissedTitle != null && title != dismissedTitle) dismissedTitle = null
        if ((!playing && !paused) || title == dismissedTitle) {
            media = null
            render()
            return
        }

        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val key = title + artist
        if (key != artKey || artBmp == null || artIsFallback) {
            artKey = key
            val raw = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            artBmp = if (raw != null) Bitmap.createScaledBitmap(raw, 128, 128, true) else try {
                toBmp(packageManager.getApplicationIcon(c.packageName), 128)
            } catch (e: Exception) {
                null
            }
            artIsFallback = raw == null
        }

        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val progress: () -> Float = {
            val pos = if (playing) {
                st.position + ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            } else st.position
            pos.toFloat() / dur
        }

        val tc = c.transportControls
        media = Item(
            kind = Kind.MEDIA,
            title = title,
            subtitle = artist,
            compact = if (artist.isBlank()) title else "$title · $artist",
            icon = artBmp,
            playing = playing,
            buttons = listOf(
                Btn(glyph = Glyph.PREV) { tc.skipToPrevious() },
                Btn(glyph = if (playing) Glyph.PAUSE else Glyph.PLAY) { if (playing) tc.pause() else tc.play() },
                Btn(glyph = Glyph.NEXT) { tc.skipToNext() }
            ),
            progressFn = if (dur > 0 && st.position >= 0) progress else null,
            onOpen = { openApp(c.packageName) }
        )
        if (!playing) h.postDelayed(dropMedia, 20_000) // forget paused players after 20 s
        render()
    }

    // ---- charging -----------------------------------------------------------------------

    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val l = batteryLevel()
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> flash(
                    Item(Kind.CHARGE, "Charging", "$l%", compact = "Charging · $l%", progress = l / 100f)
                )
                Intent.ACTION_BATTERY_LOW -> flash(
                    Item(Kind.CHARGE, "Low battery", "$l% remaining", compact = "Low battery · $l%", progress = l / 100f),
                    6000
                )
            }
        }
    }

    private fun registerPower() {
        if (receiversOn) return
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(power, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(power, f)
        receiversOn = true
    }

    private fun batteryLevel(): Int {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val l = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (l < 0 || s <= 0) 0 else l * 100 / s
    }

    // ---- timer --------------------------------------------------------------------------

    fun startTimer(ms: Long) {
        timerEnd = SystemClock.elapsedRealtime() + ms
        timerTotal = ms
        timer = Item(
            kind = Kind.TIMER,
            title = fmt(ms),
            subtitle = "Timer",
            compact = fmt(ms),
            progress = 1f,
            buttons = listOf(
                Btn("Cancel", color = 0xFFFF453A.toInt()) {
                    timer = null
                    h.removeCallbacks(tick)
                    render()
                },
                Btn("+1 min") {
                    timerEnd += 60_000
                    timerTotal += 60_000
                }
            )
        )
        h.removeCallbacks(tick)
        h.postDelayed(tick, 1000)
        render()
    }

    private val tick = object : Runnable {
        override fun run() {
            val t = timer ?: return
            val left = timerEnd - SystemClock.elapsedRealtime()
            if (left <= 0) {
                timer = null
                buzz()
                flash(Item(Kind.TIMER, "Time's up", "Timer finished"), 8000)
                return
            }
            t.title = fmt(left)
            t.compact = fmt(left)
            t.progress = left.toFloat() / timerTotal
            view?.invalidate()
            h.postDelayed(this, 1000)
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms + 999) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    private fun buzz() {
        try {
            getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 120, 200), -1))
        } catch (e: Exception) {
        }
    }
}
