package com.example.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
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
import java.util.Calendar
import kotlin.math.min

/**
 * Brain of the island. It is a NotificationListenerService, so Android keeps it alive for us.
 *
 * Priority: call/alarm > notification or alert > timer > live activity > media > idle pill.
 * The second item in that list (if any) shows as a small split bubble next to the main pill.
 *
 * Window: when the accessibility helper is enabled the island is drawn in the accessibility overlay
 * layer, which sits above the status bar and covers everything below it. Otherwise it falls back to a
 * normal "display over other apps" overlay.
 */
class IslandService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: IslandService? = null

        private val SKIP = setOf(
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_STATUS
        )
        private val LIVE_CATS = setOf(
            Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_STOPWATCH,
            Notification.CATEGORY_WORKOUT,
            Notification.CATEGORY_LOCATION_SHARING
        )

        /** Ask Android to reconnect the notification listener (used by the Troubleshoot button). */
        fun rebind(ctx: Context) {
            try {
                NotificationListenerService.requestRebind(ComponentName(ctx, IslandService::class.java))
            } catch (e: Exception) {
            }
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var style: Style

    private var view: IslandView? = null
    private var attached = false
    private var usingA11y = false
    private var lp: WindowManager.LayoutParams? = null

    private var call: Item? = null
    private var flashItem: Item? = null
    private val queue = ArrayDeque<Item>()
    private var timer: Item? = null
    private val live = LinkedHashMap<String, Item>()
    private var media: Item? = null
    private var idle: Item? = null
    private var idleSig = ""
    private var rot = 0
    private var candSig = ""
    private var fgPkg = ""

    private var stopwatch = false
    private var timerStart = 0L
    private var timerEnd = 0L
    private var timerTotal = 1L

    private val sigs = HashMap<String, Int>()
    private val history = ArrayDeque<Hist>()

    private var msm: MediaSessionManager? = null
    private var ctrl: MediaController? = null
    private var dismissedTitle: String? = null
    private var artKey: String? = null
    private var artBmp: Bitmap? = null
    private var artIsFallback = false
    private var rxOn = false
    private var torchOn = false
    private var torchCb: CameraManager.TorchCallback? = null

    // ---- lifecycle ----------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        style = Style.from(prefs)
    }

    override fun onListenerConnected() {
        instance = this
        style = Style.from(prefs)
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        registerRx()
        registerTorch()
        startMedia()
        refreshIdle(true)
        render()
    }

    override fun onListenerDisconnected() {
        teardown()
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        h.post {
            view?.style = style // re-measure for the new screen size
            render()
        }
    }

    private fun teardown() {
        h.removeCallbacksAndMessages(null)
        try {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        } catch (e: Exception) {
        }
        ctrl?.unregisterCallback(mediaCb)
        ctrl = null
        try {
            msm?.removeOnActiveSessionsChangedListener(sessListener)
        } catch (e: Exception) {
        }
        unregisterRx()
        try {
            torchCb?.let { getSystemService(CameraManager::class.java).unregisterTorchCallback(it) }
        } catch (e: Exception) {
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
        queue.clear()
        timer = null
        live.clear()
        media = null
        idle = null
        if (instance === this) instance = null
    }

    // ---- settings -----------------------------------------------------------------------

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        h.removeCallbacks(reload)
        h.postDelayed(reload, 80)
    }

    private val reload = Runnable { applyStyle() }

    private fun applyStyle() {
        val old = style
        style = Style.from(prefs)
        view?.style = style
        if (old.idleShow != style.idleShow || old.hud != style.hud) registerRx()
        if (!style.fMedia) media = null
        if (!style.fCalls) call = null
        if (!style.fLive) live.clear()
        refreshIdle(true)
        applyPosition()
        if (style.fMedia) updateMedia()
        render()
    }

    private fun suppressed(): Boolean =
        !style.enabled ||
                (style.hideLandscape && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ||
                (fgPkg.isNotEmpty() && fgPkg in style.hideIn)

    /** Called by the accessibility helper whenever a different app comes to the front. */
    fun onForeground(pkg: String) {
        if (pkg == fgPkg || pkg == packageName) return
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return // ignore system UI, keyboards
        fgPkg = pkg
        if (style.hideIn.isNotEmpty()) render()
    }

    // ---- window -------------------------------------------------------------------------

    private val dens: Float get() = resources.displayMetrics.density

    private fun a11y(): IslandAccessibility? = IslandAccessibility.instance

    private fun params(w: Int, hh: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val type = if (usingA11y) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        return WindowManager.LayoutParams(w, hh, type, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (style.y * dens).toInt()
            x = (style.x * dens).toInt()
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun applyPosition() {
        val l = lp ?: return
        val v = view ?: return
        if (!attached) return
        l.y = (style.y * dens).toInt()
        l.x = (style.x * dens).toInt()
        try {
            wm.updateViewLayout(v, l)
        } catch (e: Exception) {
        }
    }

    /** The accessibility helper was turned on or off: move the island to the right window layer. */
    fun rebuildWindow() {
        h.post {
            val v = view
            if (v != null && attached) {
                try {
                    wm.removeView(v)
                } catch (e: Exception) {
                }
            }
            attached = false
            view = null
            lp = null
            render()
        }
    }

    // Candidates, in priority order. The first is the main pill, the next one is the bubble.
    private fun candidates(): List<Item> {
        val l = ArrayList<Item>(4)
        call?.let { l.add(it) }
        flashItem?.let { l.add(it) }
        timer?.let { l.add(it) }
        for (v in live.values) l.add(v)
        media?.let { l.add(it) }
        val sig = l.joinToString(",") { "${it.kind}:${it.key}:${it.pkg}" }
        if (sig != candSig) {
            candSig = sig
            rot = 0
        }
        return l
    }

    private fun pick(): Item? {
        val l = candidates()
        return if (l.isEmpty()) idle else l[rot % l.size]
    }

    private fun second(): Item? {
        if (!style.split || style.notch) return null
        val l = candidates()
        return if (l.size < 2) null else l[(rot + 1) % l.size]
    }

    private fun createView(): IslandView {
        val oc: Context = a11y() ?: this
        usingA11y = oc !== this
        wm = oc.getSystemService(WINDOW_SERVICE) as WindowManager
        val nv = IslandView(oc)
        nv.style = style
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
        nv.onLong = { if (style.longSettings) openSettings() else dismissCurrent() }
        nv.onSwap = {
            rot = (rot + 1) % 8
            render()
        }
        nv.onSwipeDown = { if (style.swipeDown) shade() }
        view = nv
        return nv
    }

    private fun canShow(): Boolean = a11y() != null || Settings.canDrawOverlays(this)

    private fun render() {
        if (suppressed()) {
            hideIsland()
            return
        }
        val cur = pick()
        if (cur == null) {
            hideIsland()
            return
        }
        if (!canShow()) return

        val v = view ?: createView()
        v.bind(cur, second())
        if (!attached) {
            val l = params(v.winWidth, v.winHeight)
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
            if (pick() != null && !suppressed()) render()
        }
    }

    private val collapse = Runnable { view?.setExpanded(false) }

    private fun scheduleCollapse(expanded: Boolean) {
        h.removeCallbacks(collapse)
        val k = pick()?.kind
        if (expanded && k != Kind.CALL && k != Kind.ALARM) h.postDelayed(collapse, style.collapseSec * 1000L)
    }

    private fun dismissCurrent() {
        val cur = pick() ?: return
        when {
            cur === idle -> return
            cur === call -> call = null
            cur === flashItem -> {
                h.removeCallbacks(clearFlash)
                flashItem = queue.removeFirstOrNull()
                if (flashItem != null) h.postDelayed(clearFlash, style.notifSec * 1000L)
            }
            cur === timer -> {
                timer = null
                h.removeCallbacks(tick)
            }
            cur === media -> {
                dismissedTitle = media?.title
                media = null
            }
            else -> live.keys.firstOrNull()?.let { live.remove(it) }
        }
        render()
    }

    fun openSettings() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    // ---- actions that need the accessibility helper -------------------------------------

    fun shade() {
        a11y()?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
    }

    fun capture() {
        view?.setExpanded(false)
        h.postDelayed({
            a11y()?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        }, 450)
    }

    // ---- notification history (kept in memory only) -------------------------------------

    fun historySnapshot(): List<Hist> = history.toList()

    fun clearHistory() {
        history.clear()
    }

    // ---- idle pill ----------------------------------------------------------------------

    private fun refreshIdle(force: Boolean = false) {
        if (!style.idleShow) {
            if (idle != null) {
                idle = null
                idleSig = ""
                render()
            }
            return
        }
        val capFn: () -> Unit = { capture() }
        val built = Demo.idle(
            this, style, torchOn,
            onTorch = { toggleTorch() },
            onTimer = {
                view?.setExpanded(false)
                startTimer(5 * 60_000L)
            },
            onSettings = {
                view?.setExpanded(false)
                openSettings()
            },
            onCapture = if (a11y() != null) capFn else null
        )
        val sig = "${built.title}|${built.compact}|${built.subtitle}|$torchOn|${style.idleContent}|${a11y() != null}"
        if (!force && sig == idleSig && idle != null) return
        idleSig = sig
        val wasShown = pick() === idle
        idle = built
        if (wasShown || pick() === idle) render()
    }

    // ---- notifications and alerts -------------------------------------------------------

    private val clearFlash = object : Runnable {
        override fun run() {
            if (attached && view?.expanded == true) {
                h.postDelayed(this, 2500)
                return
            }
            flashItem = queue.removeFirstOrNull()
            if (flashItem != null) h.postDelayed(this, style.notifSec * 1000L)
            render()
        }
    }

    private fun showFlash(i: Item, ms: Long) {
        flashItem = i
        h.removeCallbacks(clearFlash)
        h.postDelayed(clearFlash, ms)
        render()
    }

    /** A new notification: replaces the current one from the same app, otherwise waits its turn. */
    private fun enqueueNotif(i: Item) {
        val cur = flashItem
        if (cur == null) {
            showFlash(i, style.notifSec * 1000L)
        } else if (cur.kind == Kind.NOTIF && i.pkg.isNotEmpty() && cur.pkg == i.pkg) {
            i.badge = cur.badge + 1
            showFlash(i, style.notifSec * 1000L)
        } else {
            queue.addLast(i)
            while (queue.size > 4) queue.removeFirst()
        }
    }

    /** Something urgent (charging, timer finished, volume): jumps the queue. */
    private fun alert(i: Item, ms: Long) {
        val cur = flashItem
        if (cur != null && cur.kind == Kind.NOTIF) queue.addFirst(cur)
        showFlash(i, ms)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            handle(sbn)
        } catch (e: Exception) {
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val k = sbn.key
        sigs.remove(k)
        queue.removeAll { it.key == k }
        var changed = false
        if (call?.key == k) {
            call = null
            changed = true
        }
        if (live.remove(k) != null) changed = true
        if (flashItem?.key == k) {
            h.removeCallbacks(clearFlash)
            flashItem = queue.removeFirstOrNull()
            if (flashItem != null) h.postDelayed(clearFlash, style.notifSec * 1000L)
            changed = true
        }
        if (changed) render()
    }

    private fun inQuietHours(): Boolean {
        if (!style.quiet) return false
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val s = style.qStart
        val e = style.qEnd
        return if (s <= e) now in s until e else (now >= s || now < e)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!style.enabled) return
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        if (ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) return // media has its own session

        val cat = n.category
        val isCall = cat == Notification.CATEGORY_CALL
        val isAlarm = cat == Notification.CATEGORY_ALARM
        val persistent = isCall || isAlarm
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val isLive = !persistent && ongoing && cat != null && cat in LIVE_CATS

        if (persistent && !style.fCalls) return
        if (isLive && !style.fLive) return
        if (!persistent && !isLive) {
            if (!style.fNotif) return
            if (ongoing) return
            if (cat != null && cat in SKIP) return
            if (sbn.packageName in style.blocked) return
            if (inQuietHours()) return
            // Do Not Disturb: 1 = everything allowed, higher = some filtering is on.
            if (style.dnd && currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return
            val rm = NotificationListenerService.Ranking()
            if (currentRanking.getRanking(sbn.key, rm) && rm.importance < NotificationManager.IMPORTANCE_DEFAULT) return
        }

        var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        var text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        if (!persistent && !isLive) {
            val sig = (title + "\u0000" + text).hashCode()
            if (sigs[sbn.key] == sig) return // same text re-posted (progress updates etc.)
            if (sigs.size > 80) sigs.clear()
            sigs[sbn.key] = sig
        }

        val app = appLabel(sbn.packageName)
        val hide = style.hideContent && !persistent && !isLive
        if (hide) {
            title = app
            text = "New notification"
        }

        val actions = (n.actions ?: emptyArray()).filter { it.actionIntent != null }
        val replyAction = if (hide || persistent || isLive) null
        else actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
        val plain: List<Notification.Action> =
            if (hide) emptyList() else actions.filter { it.remoteInputs.isNullOrEmpty() }

        val buttons = ArrayList<Btn>()
        if (replyAction != null) {
            val who = title.ifBlank { app }
            buttons.add(Btn("Reply") { openReply(replyAction, who) })
        }
        for (a in plain.take(if (replyAction != null) 1 else 2)) {
            val label = a.title.toString()
            buttons.add(
                Btn(label = label, color = if (persistent) actionColor(label) else 0) {
                    try {
                        a.actionIntent.send()
                    } catch (e: Exception) {
                    }
                }
            )
        }

        val compact = when {
            title.isBlank() -> text
            text.isBlank() -> title
            else -> "$title · $text"
        }
        val newPersistent = persistent && call?.key != sbn.key
        val kind = when {
            isCall -> Kind.CALL
            isAlarm -> Kind.ALARM
            isLive -> Kind.LIVE
            else -> Kind.NOTIF
        }
        val open: () -> Unit = {
            try {
                n.contentIntent?.send()
            } catch (e: Exception) {
            }
        }
        val item = Item(
            kind = kind,
            title = title.ifBlank { app },
            subtitle = text.ifBlank { app },
            key = sbn.key,
            pkg = sbn.packageName,
            compact = compact,
            icon = iconFor(n, sbn.packageName, !hide),
            buttons = buttons,
            autoExpand = newPersistent && buttons.isNotEmpty(),
            onOpen = open
        )
        when {
            persistent -> {
                call = item
                render()
            }
            isLive -> {
                live[sbn.key] = item
                render()
            }
            else -> {
                history.addFirst(Hist(System.currentTimeMillis(), app, sbn.packageName, title, text, open))
                while (history.size > 50) history.removeLast()
                enqueueNotif(item)
            }
        }
    }

    private fun openReply(a: Notification.Action, who: String) {
        val i = Intent(this, ReplyActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(ReplyActivity.EXTRA_ACTION, a)
            .putExtra(ReplyActivity.EXTRA_WHO, who)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun actionColor(label: String): Int {
        val l = label.lowercase()
        return when {
            listOf("decline", "reject", "hang", "end", "dismiss", "stop").any { l.contains(it) } -> 0xFFFF453A.toInt()
            listOf("answer", "accept").any { l.contains(it) } -> 0xFF30D158.toInt()
            else -> 0
        }
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun iconFor(n: Notification, pkg: String, useLarge: Boolean): Bitmap? = try {
        val big: Drawable? = if (useLarge) n.getLargeIcon()?.loadDrawable(this) else null
        val dr: Drawable? = big ?: packageManager.getApplicationIcon(pkg)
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

    // ---- demos (used by the "try it" tiles in the app) ----------------------------------

    fun demo(kind: Int) {
        when (kind) {
            0 -> enqueueNotif(Demo.notif())
            1 -> {
                call = Demo.call {
                    call = null
                    render()
                }.also { it.autoExpand = true }
                render()
                h.postDelayed({
                    if (call?.key == "demo-call") {
                        call = null
                        render()
                    }
                }, 20_000)
            }
            2 -> alert(Demo.media(), 8000)
            3 -> alert(Demo.charge(Demo.batteryLevel(this)), 5000)
            4 -> startTimer(5 * 60_000L)
            5 -> { // split bubble: a timer plus music
                media = Demo.media()
                h.removeCallbacks(dropMedia)
                h.postDelayed(dropMedia, 25_000)
                startTimer(5 * 60_000L)
            }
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
        if (!style.fMedia || c == null || md == null || st == null || title.isNullOrBlank()) {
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
            pkg = c.packageName,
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

    // ---- volume and ringer HUD ----------------------------------------------------------

    private fun onVolume(i: Intent) {
        if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return
        val v = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
        val am = getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (v < 0 || max <= 0) return
        val pct = v * 100 / max
        alert(Item(Kind.VOLUME, "Volume", "$pct%", compact = "Volume · $pct%", progress = v.toFloat() / max), 1600)
    }

    private fun onRinger() {
        val am = getSystemService(AudioManager::class.java)
        val label = when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "Silent"
            AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
            else -> "Ring"
        }
        alert(Item(Kind.VOLUME, label, "Ringer mode", compact = label), 2000)
    }

    // ---- receivers: charging, HUD, idle refresh -----------------------------------------

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> if (style.fCharge) {
                    alert(Demo.charge(Demo.batteryLevel(this@IslandService)), 4500)
                }
                Intent.ACTION_BATTERY_LOW -> if (style.fCharge) {
                    val l = Demo.batteryLevel(this@IslandService)
                    alert(
                        Item(Kind.CHARGE, "Low battery", "$l% remaining", compact = "Low battery · $l%", progress = l / 100f),
                        6000
                    )
                }
                "android.media.VOLUME_CHANGED_ACTION" -> if (style.hud) onVolume(intent)
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (style.hud) onRinger()
                else -> refreshIdle() // time tick, battery level, timezone
            }
        }
    }

    private fun registerRx() {
        unregisterRx()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            if (style.hud) {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            }
            if (style.idleShow) {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(rx, f)
        rxOn = true
    }

    private fun unregisterRx() {
        if (!rxOn) return
        try {
            unregisterReceiver(rx)
        } catch (e: Exception) {
        }
        rxOn = false
    }

    // ---- torch --------------------------------------------------------------------------

    private fun registerTorch() {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val cb = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    torchOn = enabled
                    refreshIdle()
                }
            }
            torchCb = cb
            cm.registerTorchCallback(cb, h)
        } catch (e: Exception) {
        }
    }

    fun toggleTorch() {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            cm.setTorchMode(id, !torchOn)
        } catch (e: Exception) {
        }
    }

    // ---- timer and stopwatch ------------------------------------------------------------

    fun startTimer(ms: Long) {
        stopwatch = false
        timerEnd = SystemClock.elapsedRealtime() + ms
        timerTotal = ms
        timer = Item(
            kind = Kind.TIMER,
            title = fmt(ms, true),
            subtitle = "Timer",
            compact = fmt(ms, true),
            progress = 1f,
            buttons = listOf(
                Btn("Cancel", color = 0xFFFF453A.toInt()) { stopTimer() },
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

    fun startStopwatch() {
        stopwatch = true
        timerStart = SystemClock.elapsedRealtime()
        timer = Item(
            kind = Kind.TIMER,
            title = "0:00",
            subtitle = "Stopwatch",
            compact = "0:00",
            buttons = listOf(
                Btn("Stop", color = 0xFFFF453A.toInt()) { stopTimer() },
                Btn("Reset") { timerStart = SystemClock.elapsedRealtime() }
            )
        )
        h.removeCallbacks(tick)
        h.postDelayed(tick, 1000)
        render()
    }

    private fun stopTimer() {
        timer = null
        h.removeCallbacks(tick)
        render()
    }

    private val tick = object : Runnable {
        override fun run() {
            val t = timer ?: return
            val now = SystemClock.elapsedRealtime()
            if (stopwatch) {
                val s = fmt(now - timerStart, false)
                t.title = s
                t.compact = s
            } else {
                val left = timerEnd - now
                if (left <= 0) {
                    timer = null
                    buzz()
                    alert(Item(Kind.TIMER, "Time's up", "Timer finished"), 8000)
                    return
                }
                val s = fmt(left, true)
                t.title = s
                t.compact = s
                t.progress = left.toFloat() / timerTotal
            }
            val v = view
            if (v != null && v.item === t) v.bind(t, second()) else v?.invalidate()
            h.postDelayed(this, 1000)
        }
    }

    private fun fmt(ms: Long, ceil: Boolean): String {
        val s = if (ceil) (ms + 999) / 1000 else ms / 1000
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
