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
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Ringtone
import android.media.RingtoneManager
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
 * The island manager. It is a NotificationListenerService, so Android keeps it alive for us, and it is the one
 * place that decides what the island shows. Feature modules (TimerManager, FocusManager, WeatherManager,
 * ClipboardModule, AppLauncher, EdgeLighting, BatteryMonitor, Parse) hold their own logic and report here.
 *
 * Priority (highest first): call 100, urgent alert or notification 90, screen recording 80, timers and stopwatch 70,
 * navigation and live activities 60, focus 50, music 40, idle pill. The first is the main pill, the second shows as
 * the split bubble, and you can switch between all of them with a swipe.
 *
 * Window: when the accessibility helper is enabled the island is drawn in the accessibility overlay layer, which sits
 * above the status bar. Otherwise it falls back to a normal "display over other apps" overlay.
 */
class IslandService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: IslandService? = null

        private val RED = 0xFFFF453A.toInt()
        private val GREEN = 0xFF30D158.toInt()
        private val ORANGE = 0xFFFF9F0A.toInt()
        private val BLUE = 0xFF0A84FF.toInt()

        private val SKIP = setOf(
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_STATUS
        )
        private val LIVE_CATS = setOf(
            Notification.CATEGORY_STOPWATCH,
            Notification.CATEGORY_WORKOUT,
            Notification.CATEGORY_LOCATION_SHARING
        )

        /** Wallet apps whose notifications are shown as payment activity. M-Pesa is recognised by its message text. */
        private val PAY_PKGS = setOf("com.google.android.apps.walletnfc", "com.samsung.android.spay")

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

    lateinit var timers: TimerManager
        private set
    private lateinit var focus: FocusManager
    private val edge = EdgeLighting()
    private var clip: ClipboardModule? = null

    private var view: IslandView? = null
    private var attached = false
    private var usingA11y = false
    private var lp: WindowManager.LayoutParams? = null
    private var screenOn = true

    private var call: Item? = null
    private var callStart = 0L
    private var flashItem: Item? = null
    private val queue = ArrayDeque<Item>()
    private val importance = HashMap<String, Int>()
    private val slots = LinkedHashMap<String, Pair<Int, Item>>()
    private val live = LinkedHashMap<String, Item>()
    private var media: Item? = null
    private var idle: Item? = null
    private var idleSig = ""
    private var rot = 0
    private var candSig = ""
    private var fgPkg = ""

    private var recKey = ""
    private var recStart = 0L
    private var recItem: Item? = null

    private var launcherPage = 0
    private var weatherLoading = false
    private var lastRainAlert = 0L
    private var lastFull = false
    private var rxSig = ""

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
    private var tone: Ringtone? = null

    private var dragBaseX = 0
    private var dragBaseY = 0

    // ---- lifecycle ----------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        style = Style.from(prefs)
        timers = TimerManager(prefs)
        focus = FocusManager(prefs)
    }

    override fun onListenerConnected() {
        instance = this
        style = Style.from(prefs)
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        registerRx()
        registerTorch()
        startMedia()
        syncModules()
        refreshIdle(true)
        checkTimers()
        focusCheck()
        scheduleTimerAlarm()
        ensureTick()
        render()
    }

    override fun onListenerDisconnected() {
        teardown()
    }

    override fun onDestroy() {
        teardown()
        Speaker.shutdown()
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
        clip?.stop()
        clip = null
        edge.stop()
        tone?.stop()
        tone = null
        removeNow()
        call = null
        flashItem = null
        queue.clear()
        slots.clear()
        live.clear()
        media = null
        idle = null
        artBmp = null
        if (instance === this) instance = null
    }

    // ---- settings -----------------------------------------------------------------------

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        h.removeCallbacks(reload)
        h.postDelayed(reload, 80)
    }

    private val reload = Runnable { applyStyle() }

    private fun applyStyle() {
        style = Style.from(prefs)
        view?.style = style
        registerRx()
        syncModules()
        if (!style.fMedia) media = null
        if (!style.fCalls) call = null
        if (!style.fLive) live.clear()
        refreshIdle(true)
        applyPosition()
        if (style.fMedia) updateMedia()
        focusCheck()
        render()
    }

    /** Turns optional modules on or off to match the settings. A module that is off holds no listener or alarm. */
    private fun syncModules() {
        if (prefs.getBoolean("clip_on", false)) {
            if (clip == null) clip = ClipboardModule(this, prefs) { item -> alert(item, 6000) }
            clip?.start()
        } else {
            clip?.stop()
            clip = null
        }
        if (WeatherManager.configured(prefs) && prefs.getBoolean("w_rain", false)) {
            ActionReceiver.hourly(this, ActionReceiver.WEATHER)
        } else {
            ActionReceiver.cancel(this, ActionReceiver.WEATHER)
        }
    }

    private fun suppressed(): Boolean =
        !style.enabled || !screenOn ||
                (style.hideLandscape && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ||
                (fgPkg.isNotEmpty() && fgPkg in style.hideIn)

    /** Called by the accessibility helper whenever a different app comes to the front. */
    fun onForeground(pkg: String) {
        if (pkg == fgPkg || pkg == packageName) return
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return // ignore system UI, keyboards
        fgPkg = pkg
        AppLauncher.noteUsed(pkg)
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
            removeNow()
            refreshIdle(true)
            render()
        }
    }

    /** Takes the window away at once, with no animation, and frees the view. */
    private fun removeNow() {
        h.removeCallbacks(collapse)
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
    }

    // ---- the manager: what is on screen, in priority order -------------------------------

    private class Cand(val prio: Int, val item: Item)

    private fun candidates(): List<Item> {
        val now = System.currentTimeMillis()
        val l = ArrayList<Cand>(8)
        call?.let { l.add(Cand(100, it)) }
        flashItem?.let { l.add(Cand(90, it)) }
        for (s in slots.values) l.add(Cand(s.first, s.second))
        for (e in timers.timers) l.add(Cand(70, timerItem(e, now)))
        if (timers.swActive) l.add(Cand(70, swItem(now)))
        for (v in live.values) l.add(Cand(60, v))
        if (focus.active(now)) l.add(Cand(50, focusItem(now)))
        media?.let { l.add(Cand(40, it)) }
        val out = l.sortedByDescending { it.prio }.map { it.item }
        val sig = out.joinToString(",") { "${it.kind}:${it.key}:${it.pkg}" }
        if (sig != candSig) {
            candSig = sig
            rot = 0
        }
        return out
    }

    /** The main item and (if there is a second activity) the one for the split bubble. */
    private fun snapshot(): Pair<Item?, Item?> {
        val l = candidates()
        if (l.isEmpty()) return Pair(idle, null)
        val main = l[rot % l.size]
        val second = if (style.split && !style.notch && l.size > 1) l[(rot + 1) % l.size] else null
        return Pair(main, second)
    }

    private fun pick(): Item? = snapshot().first

    private fun swap(delta: Int) {
        val n = candidates().size
        if (n < 2) return
        rot = ((rot + delta) % n + n) % n
        render()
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
        nv.onSwap = { swap(1) }
        nv.onGesture = { g -> perform(style.gestures[g]) }
        nv.onDrag = { dx, dy ->
            val l = lp
            if (l != null && attached) {
                l.x = dragBaseX + dx.toInt()
                l.y = (dragBaseY + dy.toInt()).coerceAtLeast(0)
                try {
                    wm.updateViewLayout(nv, l)
                } catch (e: Exception) {
                }
            }
        }
        nv.onDragEnd = {
            val l = lp
            if (l != null) {
                prefs.edit().putInt("x", (l.x / dens).toInt()).putInt("y", (l.y / dens).toInt()).apply()
            }
        }
        view = nv
        return nv
    }

    private fun canShow(): Boolean = a11y() != null || Settings.canDrawOverlays(this)

    private fun render() {
        if (suppressed()) {
            hideIsland()
            return
        }
        val (cur, second) = snapshot()
        if (cur == null) {
            hideIsland()
            return
        }
        if (!canShow()) return

        val v = view ?: createView()
        v.bind(cur, second)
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
        if (!screenOn) {
            removeNow()
            return
        }
        v.hide {
            try {
                wm.removeView(v)
            } catch (e: Exception) {
            }
            attached = false
            view = null
            lp = null
            if (pick() != null && !suppressed()) render()
        }
    }

    private val collapse = Runnable { view?.setExpanded(false) }

    private fun scheduleCollapse(expanded: Boolean) {
        h.removeCallbacks(collapse)
        val k = pick()?.kind
        if (expanded && k != Kind.CALL && k != Kind.ALARM) h.postDelayed(collapse, style.collapseSec * 1000L)
    }

    // ---- gestures ------------------------------------------------------------------------

    private fun perform(action: Int) {
        val v = view
        when (action) {
            Act.TOGGLE -> if (v != null) {
                v.setExpanded(!v.expanded)
                scheduleCollapse(v.expanded)
            }
            Act.OPEN_APP -> pick()?.onOpen?.invoke()
            Act.DISMISS -> dismissCurrent()
            Act.NEXT -> swap(1)
            Act.PREV -> swap(-1)
            Act.SHADE -> shade()
            Act.SETTINGS -> openSettings()
            Act.COLLAPSE -> if (v != null && v.expanded) v.setExpanded(false) else dismissCurrent()
            Act.VOICE -> startVoice()
            Act.TORCH -> toggleTorch()
            Act.SCREENSHOT -> capture()
            Act.LAUNCHER -> showLauncher()
            Act.WEATHER -> showWeather()
            Act.MOVE -> {
                val l = lp
                if (l != null && v != null) {
                    dragBaseX = l.x
                    dragBaseY = l.y
                    v.startDrag()
                }
            }
        }
    }

    /** Removes the item that is flashing now (notification, alert, payment ...) and moves to the next one. */
    private fun dismissFlash(cur: Item) {
        if (cur.kind == Kind.NOTIF && prefs.getBoolean("clr", false) && cur.key.isNotEmpty()) {
            try {
                cancelNotification(cur.key)
            } catch (e: Exception) {
            }
        }
        h.removeCallbacks(clearFlash)
        flashItem = queue.removeFirstOrNull()
        if (flashItem != null) h.postDelayed(clearFlash, style.notifSec * 1000L)
    }

    private fun dismissCurrent() {
        val cur = pick() ?: return
        when (cur.kind) {
            Kind.IDLE -> return
            Kind.CALL -> {
                if (call != null) {
                    call = null
                    callStart = 0L
                } else dismissFlash(cur)
            }
            Kind.TIMER -> when {
                cur.key.startsWith("sw") -> timers.swReset()
                cur.key.startsWith("done") -> dismissFlash(cur)
                else -> cur.key.substring(1).substringBefore(':').toLongOrNull()?.let { timers.remove(it) }
            }
            Kind.FOCUS -> if (cur.key == "focus") focusStop() else dismissFlash(cur)
            Kind.RECORDING -> if (cur.key == "rec") {
                slots.remove("rec")
                recStart = 0L
                recItem = null
            } else dismissFlash(cur)
            Kind.MEDIA -> if (media != null && cur.key == media?.key) {
                dismissedTitle = media?.title
                media = null
            } else dismissFlash(cur)
            Kind.LIVE, Kind.NAV -> if (live.containsKey(cur.key)) live.remove(cur.key) else dismissFlash(cur)
            else -> dismissFlash(cur)
        }
        scheduleTimerAlarm()
        ensureTick()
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

    fun clipHistory(): List<ClipEntry> = clip?.history?.toList().orEmpty()

    fun clearClipHistory() {
        clip?.clear()
    }

    /** "Capture clipboard now" from the app. Works because the app is in front when it is pressed. */
    fun captureClipboard() {
        clip?.capture()
    }

    // ---- idle pill ----------------------------------------------------------------------

    private fun idleButtons(): List<Btn> {
        val b = ArrayList<Btn>()
        b.add(Btn(iconId = Ic.SUN, color = if (torchOn) ORANGE else 0) { toggleTorch() })
        b.add(Btn(iconId = Ic.TIMER) {
            view?.setExpanded(false)
            startTimer(5 * 60_000L)
        })
        if (WeatherManager.enabled(prefs)) b.add(Btn(iconId = Ic.CLOUD) { showWeather() })
        if (prefs.getBoolean("mLaunch", true)) b.add(Btn(iconId = Ic.GRID) { showLauncher() })
        if (prefs.getBoolean("mVoice", true)) b.add(Btn(iconId = Ic.MIC) { startVoice() })
        if (a11y() != null) b.add(Btn(iconId = Ic.CAMERA) { capture() })
        if (b.size > 5) b.removeAt(1) // keep room for the settings button: the timer is also in the app
        b.add(Btn(iconId = Ic.SLIDERS) {
            view?.setExpanded(false)
            openSettings()
        })
        return b
    }

    private fun refreshIdle(force: Boolean = false) {
        if (!style.idleShow) {
            if (idle != null) {
                idle = null
                idleSig = ""
                render()
            }
            return
        }
        val built = Demo.idle(this, style, idleButtons())
        val sig = "${built.title}|${built.compact}|${built.subtitle}|$torchOn|${style.idleContent}|${a11y() != null}|" +
                "${WeatherManager.enabled(prefs)}|${prefs.getBoolean("mLaunch", true)}|${prefs.getBoolean("mVoice", true)}"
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

    /** A new notification: replaces the current one from the same app, otherwise waits its turn (most important first). */
    private fun enqueueNotif(i: Item) {
        val cur = flashItem
        if (cur == null) {
            showFlash(i, style.notifSec * 1000L)
        } else if (cur.kind == Kind.NOTIF && i.pkg.isNotEmpty() && cur.pkg == i.pkg && prefs.getBoolean("grp", true)) {
            i.badge = cur.badge + 1
            showFlash(i, style.notifSec * 1000L)
        } else {
            val dup = if (i.pkg.isNotEmpty() && prefs.getBoolean("grp", true)) {
                queue.firstOrNull { it.kind == Kind.NOTIF && it.pkg == i.pkg }
            } else null
            if (dup != null) {
                i.badge = dup.badge + 1
                queue.remove(dup)
            }
            queue.addLast(i)
            queue.sortByDescending { importance[it.key] ?: 3 }
            while (queue.size > 4) queue.removeLast()
        }
    }

    /** Something urgent (charging, timer finished, volume, payment): jumps the queue. */
    private fun alert(i: Item, ms: Long) {
        val cur = flashItem
        if (cur != null && cur.kind == Kind.NOTIF) queue.addFirst(cur)
        showFlash(i, ms)
    }

    /** Glowing screen edge. Only if turned on, only while the screen is on, and it removes itself afterwards. */
    private fun edgeFlash(event: Int, color: Int) {
        if (!prefs.getBoolean("edge_on", false) || !screenOn || suppressedByApp()) return
        if (event == 0 && !prefs.getBoolean("edge_n", true)) return
        if (event == 1 && !prefs.getBoolean("edge_ch", true)) return
        if (!canShow()) return
        val chosen = prefs.getInt("edge_c", 0)
        val a = a11y()
        edge.flash(
            a ?: this, a != null, if (chosen != 0) chosen else color,
            prefs.getInt("edge_dur", 3), prefs.getInt("edge_st", 0), prefs.getInt("edge_sp", 1)
        )
    }

    /** "Preview" button in Edge lighting settings. Ignores the on/off switches, but still needs overlay access. */
    fun edgePreview() {
        if (!canShow()) return
        val a = a11y()
        edge.flash(
            a ?: this, a != null, prefs.getInt("edge_c", 0).let { if (it != 0) it else BLUE },
            prefs.getInt("edge_dur", 3), prefs.getInt("edge_st", 0), prefs.getInt("edge_sp", 1)
        )
    }

    private fun suppressedByApp(): Boolean = fgPkg.isNotEmpty() && fgPkg in style.hideIn

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            handle(sbn)
        } catch (e: Exception) {
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val k = sbn.key
        sigs.remove(k)
        importance.remove(k)
        queue.removeAll { it.key == k }
        var changed = false
        if (call?.key == k) {
            call = null
            callStart = 0L
            changed = true
        }
        if (live.remove(k) != null) changed = true
        if (recKey == k) {
            slots.remove("rec")
            recKey = ""
            recStart = 0L
            recItem = null
            changed = true
        }
        if (flashItem?.key == k) {
            h.removeCallbacks(clearFlash)
            flashItem = queue.removeFirstOrNull()
            if (flashItem != null) h.postDelayed(clearFlash, style.notifSec * 1000L)
            changed = true
        }
        if (changed) {
            ensureTick()
            render()
        }
    }

    private fun inQuietHours(): Boolean {
        if (!style.quiet) return false
        val cal = Calendar.getInstance()
        return Parse.inWindow(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), style.qStart, style.qEnd)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!style.enabled) return
        val n = sbn.notification ?: return
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        if (ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) return // media has its own session

        val cat = n.category
        val isCall = cat == Notification.CATEGORY_CALL
        val isAlarm = cat == Notification.CATEGORY_ALARM
        val isNav = cat == Notification.CATEGORY_NAVIGATION
        val persistent = isCall || isAlarm
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val isLive = !persistent && ongoing && cat != null && (cat in LIVE_CATS || isNav)

        var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        var text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val app = appLabel(pkg)

        // screen recording: only recognised from the system's own visible notification
        if (ongoing && !persistent && prefs.getBoolean("mRec", true) && Parse.looksLikeRecording(title, text)) {
            startRecording(sbn, n)
            return
        }

        if (persistent && !style.fCalls) return
        if (isLive && (!style.fLive || (isNav && !prefs.getBoolean("mNav", true)))) return

        // payments: read from the notification only. Nothing is intercepted, started or sent anywhere.
        if (!persistent && !isLive && !ongoing && prefs.getBoolean("mPay", true)) {
            val mpesa = Parse.isMpesa(text) || Parse.isMpesa(title)
            if (mpesa || pkg in PAY_PKGS) {
                if (pkg in style.blocked || !focus.allows(pkg)) return
                val sig = (title + "\u0000" + text).hashCode()
                if (sigs[sbn.key] == sig) return
                sigs[sbn.key] = sig
                val item = paymentItem(n, pkg, title, text, app, mpesa)
                if (item != null) {
                    alert(item, 7000)
                    edgeFlash(0, GREEN)
                }
                return
            }
        }

        if (!persistent && !isLive) {
            if (!style.fNotif) return
            if (ongoing) return
            if (cat != null && cat in SKIP) return
            if (pkg in style.blocked) return
            if (inQuietHours()) return
            if (!focus.allows(pkg)) return
            // Do Not Disturb: 1 = everything allowed, higher = some filtering is on.
            if (style.dnd && currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return
            val rm = NotificationListenerService.Ranking()
            if (currentRanking.getRanking(sbn.key, rm)) {
                if (rm.importance < NotificationManager.IMPORTANCE_DEFAULT) return
                importance[sbn.key] = rm.importance
            }
            val sig = (title + "\u0000" + text).hashCode()
            if (sigs[sbn.key] == sig) return // same text re-posted (progress updates etc.)
            if (sigs.size > 80) sigs.clear()
            sigs[sbn.key] = sig
        }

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

        val open: () -> Unit = {
            try {
                n.contentIntent?.send()
            } catch (e: Exception) {
            }
        }

        if (isLive && isNav) {
            val nav = Parse.parseNav(title, text)
            val sub = listOfNotNull(nav.distance, nav.eta?.let { "ETA $it" }, app).joinToString(" · ")
            val max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            live[sbn.key] = Item(
                Kind.NAV, nav.instruction.ifBlank { title }, sub, key = sbn.key, pkg = pkg,
                compact = (nav.distance?.let { "$it · " } ?: "") + nav.instruction.ifBlank { title },
                icon = iconFor(n, pkg, true), iconId = Ic.NAV, buttons = buttons,
                progress = if (max > 0) ex.getInt(Notification.EXTRA_PROGRESS, 0).toFloat() / max else -1f,
                onOpen = open
            )
            render()
            return
        }

        // Caller name and photo from your contacts, only if you allowed it and the notification shows a bare number.
        var contactPhoto: Bitmap? = null
        if (isCall && prefs.getBoolean("call_contacts", false)) {
            val hit = Contacts.lookup(this, title)
            if (hit != null) {
                title = hit.name
                contactPhoto = hit.photo
            }
        }

        val compact = when {
            title.isBlank() -> text
            text.isBlank() -> title
            else -> "$title · $text"
        }
        val ongoingCall = isCall && ongoing
        val newPersistent = persistent && call?.key != sbn.key
        val kind = when {
            isCall -> Kind.CALL
            isAlarm -> Kind.ALARM
            isLive -> Kind.LIVE
            else -> Kind.NOTIF
        }
        var sub = text.ifBlank { app }
        var comp = compact
        if (ongoingCall) {
            val begin = if (ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0L) n.`when`
            else if (callStart > 0L) callStart else System.currentTimeMillis()
            callStart = begin
            val d = Parse.fmtDuration(System.currentTimeMillis() - begin, false)
            sub = "Ongoing · $d"
            comp = "${title.ifBlank { app }} · $d"
        } else if (isCall) {
            callStart = 0L
            if (text.isBlank()) sub = "Incoming call"
        }
        val item = Item(
            kind = kind,
            title = title.ifBlank { app },
            subtitle = sub,
            key = sbn.key,
            pkg = pkg,
            compact = comp,
            icon = contactPhoto ?: iconFor(n, pkg, !hide),
            buttons = buttons,
            autoExpand = newPersistent && !ongoingCall && buttons.isNotEmpty(),
            onOpen = open
        )
        when {
            persistent -> {
                call = item
                ensureTick()
                render()
            }
            isLive -> {
                live[sbn.key] = item
                render()
            }
            else -> {
                history.addFirst(Hist(System.currentTimeMillis(), app, pkg, title, text, open))
                while (history.size > 50) history.removeLast()
                enqueueNotif(item)
                edgeFlash(0, BLUE)
            }
        }
    }

    private fun paymentItem(n: Notification, pkg: String, title: String, text: String, app: String, mpesa: Boolean): Item? {
        val body = if (mpesa && Parse.isMpesa(text)) text else "$title. $text"
        val pay = Parse.parsePayment(body) ?: return null // looks like it holds a PIN or one-time code: never shown
        val head = if (mpesa) "M-PESA" else app
        val state = when (pay.state) {
            Parse.PayState.CONFIRMED -> "Confirmed in the notification"
            Parse.PayState.FAILED -> "Failed"
            Parse.PayState.UNCONFIRMED -> "Not confirmed in the notification"
        }
        val accent = when (pay.state) {
            Parse.PayState.CONFIRMED -> GREEN
            Parse.PayState.FAILED -> RED
            Parse.PayState.UNCONFIRMED -> 0xFF8E8E93.toInt()
        }
        val hide = style.hideContent
        val t = when {
            hide -> "$head payment"
            pay.amount != null -> "$head · ${pay.amount}"
            else -> "$head · ${pay.direction}"
        }
        val sub = if (hide) "Open the app for details" else "${pay.direction} · $state"
        val detail = if (hide) "" else pay.summary
        val open: () -> Unit = {
            try {
                n.contentIntent?.send()
            } catch (e: Exception) {
            }
        }
        return Item(
            Kind.PAYMENT, t, sub, key = "pay:$pkg", pkg = pkg, compact = t,
            icon = iconFor(n, pkg, false), iconId = Ic.WALLET, accent = accent, detail = detail, onOpen = open
        )
    }

    private fun startRecording(sbn: StatusBarNotification, n: Notification) {
        recKey = sbn.key
        recStart = if (n.`when` > 0L) n.`when` else System.currentTimeMillis()
        val stop = n.actions?.firstOrNull { it.title.toString().contains("stop", true) && it.actionIntent != null }
        val r = Item(
            Kind.RECORDING, "Recording", "Screen recording is on", key = "rec", compact = "Recording",
            accent = RED, iconId = Ic.REC,
            buttons = if (stop == null) emptyList() else listOf(
                Btn("Stop", color = RED) {
                    try {
                        stop.actionIntent.send()
                    } catch (e: Exception) {
                    }
                }
            )
        )
        recItem = r
        updateRecording(System.currentTimeMillis())
        slots["rec"] = Pair(80, r)
        ensureTick()
        render()
    }

    private fun updateRecording(now: Long) {
        val r = recItem ?: return
        val t = "Recording · " + Parse.fmtDuration((now - recStart).coerceAtLeast(0L), false)
        r.title = t
        r.compact = t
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
            listOf("decline", "reject", "hang", "end", "dismiss", "stop").any { l.contains(it) } -> RED
            listOf("answer", "accept").any { l.contains(it) } -> GREEN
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
            6 -> alert(Demo.payment(), 6000)
            7 -> alert(Demo.recording(), 6000)
            8 -> alert(Demo.nav(), 6000)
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

        // Not every player supports every control, so only offer what it says it can do.
        val acts = st.actions
        val tc = c.transportControls
        val buttons = ArrayList<Btn>()
        if (acts and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) buttons.add(Btn(glyph = Glyph.PREV) { tc.skipToPrevious() })
        buttons.add(Btn(glyph = if (playing) Glyph.PAUSE else Glyph.PLAY) { if (playing) tc.pause() else tc.play() })
        if (acts and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) buttons.add(Btn(glyph = Glyph.NEXT) { tc.skipToNext() })

        media = Item(
            kind = Kind.MEDIA,
            title = title,
            subtitle = artist,
            key = "m:$key",
            pkg = c.packageName,
            compact = if (artist.isBlank()) title else "$title · $artist",
            icon = artBmp,
            playing = playing,
            buttons = buttons,
            progressFn = if (dur > 0 && st.position >= 0) progress else null,
            durationMs = if (dur > 0) dur else 0L,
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

    // ---- battery and charging -----------------------------------------------------------

    private fun chargeItem(info: BatteryInfo, title: String? = null): Item =
        BatteryMonitor.item(this, info, prefs.getInt("chg", 0), style.theme.accent, title)

    private fun onBatteryChanged() {
        if (!style.fCharge) return
        val info = BatteryMonitor.read(this)
        if (info.full && !lastFull) {
            lastFull = true
            alert(chargeItem(info, "Fully charged"), 6000)
            edgeFlash(1, GREEN)
        } else if (!info.full) {
            lastFull = false
        }
        // keep a charging card that is already on screen up to date
        val cur = flashItem
        if (cur != null && cur.kind == Kind.CHARGE && cur.key == "batt") {
            flashItem = chargeItem(info, cur.title)
            render()
        }
    }

    // ---- receivers: charging, HUD, screen, idle refresh ----------------------------------

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> if (style.fCharge) {
                    alert(chargeItem(BatteryMonitor.read(this@IslandService)), 4500)
                    edgeFlash(1, GREEN)
                }
                Intent.ACTION_BATTERY_LOW -> if (style.fCharge) {
                    val info = BatteryMonitor.read(this@IslandService)
                    alert(chargeItem(info, "Low battery").let {
                        Item(Kind.CHARGE, it.title, it.subtitle, key = "batt", compact = it.compact,
                            progress = it.progress, accent = RED, detail = it.detail)
                    }, 6000)
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    onBatteryChanged()
                    refreshIdle()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    h.removeCallbacks(tick)
                    edge.stop()
                    removeNow()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    checkTimers()
                    focusCheck()
                    ensureTick()
                    refreshIdle(true)
                    render()
                }
                "android.nfc.action.ADAPTER_STATE_CHANGED" -> {
                    // 3 = on, 1 = off. A short note so you know tap-to-pay is ready (or not).
                    when (intent.getIntExtra("android.nfc.extra.ADAPTER_STATE", 0)) {
                        3 -> alert(Item(Kind.PAYMENT, "NFC is on", "Tap to pay is ready", key = "nfc", compact = "NFC on", iconId = Ic.WALLET), 3500)
                        1 -> alert(Item(Kind.PAYMENT, "NFC is off", "Tap to pay will not work", key = "nfc", compact = "NFC off", iconId = Ic.WALLET), 3500)
                    }
                }
                "android.media.VOLUME_CHANGED_ACTION" -> if (style.hud) onVolume(intent)
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (style.hud) onRinger()
                else -> refreshIdle() // time tick, timezone
            }
        }
    }

    private fun registerRx() {
        val sig = "${style.hud}|${style.idleShow}|${style.fCharge}|${prefs.getBoolean("mNfc", true)}"
        if (rxOn && sig == rxSig) return
        unregisterRx()
        rxSig = sig
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            if (prefs.getBoolean("mNfc", true)) addAction("android.nfc.action.ADAPTER_STATE_CHANGED")
            if (style.hud) {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            }
            if (style.idleShow || style.fCharge) addAction(Intent.ACTION_BATTERY_CHANGED)
            if (style.idleShow) {
                addAction(Intent.ACTION_TIME_TICK)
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

    // ---- timers and stopwatch -----------------------------------------------------------

    private fun timerItem(e: TimerManager.Entry, now: Long): Item {
        val left = e.remaining(now)
        val t = Parse.fmtDuration(left, true)
        val running = e.state == TimerManager.State.RUNNING
        val name = e.label.ifBlank { "Timer" }
        return Item(
            Kind.TIMER, t, if (running) name else "$name · Paused",
            key = "t${e.id}:${e.state.name}",
            compact = if (e.label.isBlank()) t else "${e.label} · $t",
            progress = left.toFloat() / e.totalMs.coerceAtLeast(1L),
            buttons = listOf(
                Btn(if (running) "Pause" else "Resume") { if (running) timerPause(e.id) else timerResume(e.id) },
                Btn("+1 min") { timerAdd(e.id, 60_000L) },
                Btn("Cancel", color = RED) { timerRemove(e.id) }
            )
        )
    }

    private fun swItem(now: Long): Item {
        val t = Parse.fmtDuration(timers.swElapsed(now), false)
        val laps = timers.laps
        val running = timers.swRunning
        val detail = laps.takeLast(3).reversed().joinToString("    ") { "Lap ${laps.indexOf(it) + 1}  ${Parse.fmtDuration(it, false)}" }
        return Item(
            Kind.TIMER, t, if (laps.isEmpty()) "Stopwatch" else "Stopwatch · ${laps.size} laps",
            key = "sw:$running:${laps.size}", compact = t, detail = detail,
            buttons = listOf(
                Btn(if (running) "Pause" else "Start") { swToggle() },
                Btn("Lap") { swLap() },
                Btn("Reset", color = RED) { swReset() }
            )
        )
    }

    fun startTimer(ms: Long, label: String = "") {
        timers.add(ms, label)
        afterTimerChange()
    }

    fun startStopwatch() {
        timers.swStart()
        afterTimerChange()
    }

    fun timerPause(id: Long) {
        timers.pause(id)
        afterTimerChange()
    }

    fun timerResume(id: Long) {
        timers.resume(id)
        afterTimerChange()
    }

    fun timerRemove(id: Long) {
        timers.remove(id)
        afterTimerChange()
    }

    fun timerAdd(id: Long, ms: Long) {
        timers.addTime(id, ms)
        afterTimerChange()
    }

    fun swToggle() {
        if (timers.swRunning) timers.swPause() else timers.swStart()
        afterTimerChange()
    }

    fun swLap() {
        timers.swLap()
        afterTimerChange()
    }

    fun swReset() {
        timers.swReset()
        afterTimerChange()
    }

    private fun afterTimerChange() {
        scheduleTimerAlarm()
        ensureTick()
        render()
    }

    private fun scheduleTimerAlarm() {
        val end = timers.nextEnd()
        if (end != null) ActionReceiver.at(this, ActionReceiver.TIMER, end + 400) else ActionReceiver.cancel(this, ActionReceiver.TIMER)
    }

    /** Finishes timers whose time has come, whether we woke up by tick or by alarm. */
    private fun checkTimers() {
        val done = timers.collectFinished()
        if (done.isEmpty()) return
        for (e in done) {
            timers.remove(e.id)
            buzz()
            alert(
                Item(Kind.TIMER, "Time's up", e.label.ifBlank { "Timer finished" }, key = "done${e.id}", accent = ORANGE),
                8000
            )
            edgeFlash(0, ORANGE)
        }
        scheduleTimerAlarm()
        ensureTick()
    }

    private fun buzz() {
        if (prefs.getBoolean("tvib", true)) {
            try {
                getSystemService(Vibrator::class.java)
                    .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 120, 200), -1))
            } catch (e: Exception) {
            }
        }
        if (prefs.getBoolean("tsnd", false)) {
            try {
                tone?.stop()
                tone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                tone?.play()
            } catch (e: Exception) {
            }
        }
    }

    // ---- one-second ticker: runs only while something needs it and the screen is on ----------

    private val tick = object : Runnable {
        override fun run() {
            tickOnce()
            if (needTick() && screenOn) h.postDelayed(this, 1000)
        }
    }

    private fun needTick(): Boolean =
        timers.anyRunning() || focus.endAt() > 0L || callStart > 0L || recStart > 0L

    private fun ensureTick() {
        h.removeCallbacks(tick)
        if (screenOn && needTick()) h.postDelayed(tick, 1000)
    }

    private fun tickOnce() {
        val now = System.currentTimeMillis()
        checkTimers()
        if (focus.endAt() > 0L && !focus.active(now)) focusDone()
        if (callStart > 0L) {
            call?.let { c ->
                val d = Parse.fmtDuration((now - callStart).coerceAtLeast(0L), false)
                c.subtitle = "Ongoing · $d"
                c.compact = "${c.title} · $d"
            }
        }
        if (recStart > 0L) updateRecording(now)
        val v = view
        if (v != null && attached && !suppressed()) {
            val (cur, second) = snapshot()
            if (cur != null) v.bind(cur, second)
        }
    }

    fun onAlarm(action: String) {
        when (action) {
            ActionReceiver.TIMER -> {
                checkTimers()
                render()
            }
            ActionReceiver.FOCUS -> {
                focusCheck()
                render()
            }
            ActionReceiver.WEATHER -> rainCheck()
        }
    }

    // ---- focus mode ---------------------------------------------------------------------

    private fun focusItem(now: Long): Item = focus.item(now, { focusStop() }, { focusExtend(10) })

    fun focusStart(minutes: Int, profile: Int) {
        focus.start(minutes, profile)
        ActionReceiver.at(this, ActionReceiver.FOCUS, focus.endAt() + 400)
        ensureTick()
        render()
    }

    fun focusExtend(minutes: Int) {
        focus.extend(minutes)
        ActionReceiver.at(this, ActionReceiver.FOCUS, focus.endAt() + 400)
        render()
    }

    fun focusStop() {
        // If the schedule says it should be running now, do not restart it straight away.
        val left = focus.scheduledMinutesLeft()
        if (left > 0) prefs.edit().putLong("f_skip", System.currentTimeMillis() + left * 60_000L).apply()
        focus.stop()
        render()
    }

    private fun focusDone() {
        focus.stop()
        buzz()
        alert(Item(Kind.FOCUS, "Focus complete", "Nice work", key = "focus-done", accent = 0xFF5E5CE6.toInt()), 6000)
        focus.nextStartWall()?.let { ActionReceiver.at(this, ActionReceiver.FOCUS, it) }
    }

    private fun focusCheck() {
        val now = System.currentTimeMillis()
        if (focus.endAt() > 0L && !focus.active(now)) focusDone()
        if (!focus.active(now)) {
            val left = focus.scheduledMinutesLeft()
            if (left > 0 && now >= prefs.getLong("f_skip", 0L)) {
                focus.start(left, focus.profile())
            }
        }
        // One alarm is enough: the end of the running session, or else the next scheduled start.
        if (focus.active(now)) ActionReceiver.at(this, ActionReceiver.FOCUS, focus.endAt() + 400)
        else focus.nextStartWall()?.let { ActionReceiver.at(this, ActionReceiver.FOCUS, it) }
        ensureTick()
    }

    // ---- weather ------------------------------------------------------------------------

    fun showWeather() {
        val setup: () -> Unit = { openSettings() }
        if (!WeatherManager.configured(prefs)) {
            alert(WeatherManager.item(prefs, null, false, { showWeather() }, setup), 7000)
            return
        }
        val c = WeatherManager.cached
        if (c != null && System.currentTimeMillis() - c.fetchedAt < 30 * 60_000L) {
            alert(WeatherManager.item(prefs, c, false, { refreshWeather() }, setup), 10_000)
        } else {
            refreshWeather()
        }
    }

    private fun refreshWeather() {
        weatherLoading = true
        alert(WeatherManager.item(prefs, WeatherManager.cached, true, { refreshWeather() }, { openSettings() }), 10_000)
        WeatherManager.fetch(prefs) { w ->
            h.post {
                weatherLoading = false
                val shown = w ?: WeatherManager.cached
                alert(WeatherManager.item(prefs, shown, false, { refreshWeather() }, { openSettings() }), 10_000)
            }
        }
    }

    /** Hourly check (inexact alarm) when "Rain alerts" is on. */
    private fun rainCheck() {
        if (!WeatherManager.configured(prefs) || !prefs.getBoolean("w_rain", false)) return
        WeatherManager.fetch(prefs) { w ->
            h.post {
                val now = System.currentTimeMillis()
                if (w != null && w.rainSoonPct >= 60 && now - lastRainAlert > 3 * 3_600_000L) {
                    lastRainAlert = now
                    alert(
                        Item(Kind.WEATHER, "Rain soon", "${w.rainSoonPct}% chance in the next 3 hours", key = "rain",
                            compact = "Rain soon · ${w.rainSoonPct}%", iconId = Ic.CLOUD, fx = 1),
                        10_000
                    )
                    edgeFlash(0, BLUE)
                }
            }
        }
    }

    // ---- launcher -----------------------------------------------------------------------

    fun showLauncher() {
        val favs = AppLauncher.loadFavs(prefs)
        val item = AppLauncher.item(this, favs, launcherPage, {
            launcherPage++
            showLauncher()
        }, { view?.setExpanded(false) }, { openSettings() })
        alert(item, 12_000)
        h.post {
            view?.setExpanded(true)
            scheduleCollapse(true)
        }
    }

    // ---- voice --------------------------------------------------------------------------

    fun startVoice() {
        val i = Intent(this, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun respond(title: String, sub: String = "") {
        alert(Item(Kind.VOICE, title, sub, key = "voice", compact = title), 5000)
        speakIfOn(if (sub.isBlank()) title else "$title. $sub")
    }

    private fun speakIfOn(text: String) {
        if (prefs.getBoolean("v_speak", false)) Speaker.speak(this, text)
    }

    fun runVoice(said: String) {
        when (val cmd = Parse.parseVoice(said)) {
            is Parse.Cmd.Timer -> {
                startTimer(cmd.ms, cmd.label)
                respond("Timer started", Parse.fmtDuration(cmd.ms, true))
            }
            is Parse.Cmd.Open -> {
                val name = cmd.app
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val hit = packageManager.queryIntentActivities(intent, 0)
                    .firstOrNull { it.loadLabel(packageManager).toString().lowercase().contains(name) }
                if (hit != null && AppLauncher.launch(this, hit.activityInfo.packageName)) {
                    respond("Opening", hit.loadLabel(packageManager).toString())
                } else {
                    respond("Could not find an app", name)
                }
            }
            is Parse.Cmd.Battery -> {
                val b = BatteryMonitor.read(this)
                alert(chargeItem(b), 6000)
                speakIfOn("Battery ${b.level} percent" + if (b.charging) ", charging" else "")
            }
            is Parse.Cmd.Weather -> showWeather()
            is Parse.Cmd.StopwatchStart -> {
                startStopwatch()
                respond("Stopwatch started")
            }
            is Parse.Cmd.StopwatchStop -> {
                swReset()
                respond("Stopwatch stopped")
            }
            is Parse.Cmd.Focus -> {
                if (cmd.on) {
                    val p = focus.profile()
                    val m = if (cmd.minutes > 0) cmd.minutes else prefs.getInt("f_min", FocusManager.DEFAULT_MIN[p])
                    focusStart(m, p)
                    respond("Focus on", "$m minutes")
                } else {
                    focusStop()
                    respond("Focus ended")
                }
            }
            is Parse.Cmd.Note -> {
                Notes.add(prefs, cmd.text)
                respond("Note saved", cmd.text.take(80))
            }
            is Parse.Cmd.Unknown -> respond("Did not understand", cmd.heard.take(80))
        }
    }
}
