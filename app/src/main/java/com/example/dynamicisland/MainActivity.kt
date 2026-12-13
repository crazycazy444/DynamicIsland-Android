package com.example.dynamicisland

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** The settings app: Home, Style, Behavior, Apps and Tools tabs, with a live preview of the island. */
class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var ui: Ui
    private lateinit var content: FrameLayout
    private lateinit var previewWrap: LinearLayout
    private lateinit var previewBox: FrameLayout
    private lateinit var island: IslandView
    private lateinit var navItems: List<TextView>
    private lateinit var master: Switch
    private var tab = 0
    private var previewKind = 0
    private var scrollRef: ScrollView? = null

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.get(this)
        ui = Ui(this, prefs) { refreshPreview() }
        val pal = ui.pal

        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.card
        if (!pal.dark) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }

        // top bar with the master switch
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(8))
        }
        top.addView(ui.text("Dynamic Island", 24f, pal.text, true), ui.lp(0, WRAP, 1f))
        master = Switch(this).apply {
            isChecked = prefs.getBoolean("on", true)
            setOnCheckedChangeListener { _, v ->
                prefs.edit().putBoolean("on", v).apply()
                refreshPreview()
            }
        }
        top.addView(master)
        root.addView(top)

        // live preview
        previewWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(4))
        }
        previewBox = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF4A5A86.toInt(), 0xFF1D2433.toInt())
            ).apply { cornerRadius = 20f * ui.d }
            clipToOutline = true
        }
        previewBox.addView(TextView(this).apply {
            text = "12:30"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 12f
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply {
            leftMargin = ui.dp(18)
            topMargin = ui.dp(8)
        })
        previewBox.addView(TextView(this).apply {
            text = "5G ▂▄▆ 82%"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 12f
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
            rightMargin = ui.dp(18)
            topMargin = ui.dp(8)
        })
        island = IslandView(this)
        island.onToggle = { ex -> island.setExpanded(ex) }
        island.sizeCb = { w, h ->
            val l = island.layoutParams as FrameLayout.LayoutParams
            l.width = w
            l.height = h
            island.layoutParams = l
        }
        previewBox.addView(island, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        previewWrap.addView(previewBox, ui.lp(MATCH, ui.dp(132)))
        ui.segmented(previewWrap, listOf("Idle", "Notif", "Music", "Call", "Timer", "Charge"), 0) {
            previewKind = it
            refreshPreview()
        }
        root.addView(previewWrap)

        content = FrameLayout(this)
        root.addView(content, ui.lp(MATCH, 0, 1f))

        // bottom navigation
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(pal.card)
        }
        val labels = listOf("🏠\nHome", "🎨\nStyle", "⚙️\nBehavior", "📱\nApps", "🧰\nTools")
        navItems = labels.mapIndexed { i, s ->
            ui.text(s, 11f, pal.sub, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(8), 0, ui.dp(8))
                setOnClickListener { showTab(i) }
                nav.addView(this, ui.lp(0, WRAP, 1f))
            }
        }
        root.addView(nav)
        setContentView(root)

        previewBox.post {
            island.widthLimit = previewBox.width
            refreshPreview()
        }
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        if (tab == 0) showTab(0, true) // refresh the setup ticks after coming back from system settings
    }

    // ---- preview ------------------------------------------------------------------------

    private fun refreshPreview() {
        if (!::island.isInitialized) return
        val st = Style.load(this)
        island.style = st
        val l = island.layoutParams as FrameLayout.LayoutParams
        l.topMargin = (st.y * ui.d).toInt() + ui.dp(0)
        island.layoutParams = l
        island.translationX = st.x * ui.d
        island.alpha = if (st.enabled) 1f else 0.35f
        val item = when (previewKind) {
            1 -> Demo.notif()
            2 -> Demo.media()
            3 -> Demo.call()
            4 -> Demo.timer()
            5 -> Demo.charge()
            else -> Demo.idle(this, st, false, {}, {}, {})
        }
        island.bind(item)
    }

    // ---- tabs ---------------------------------------------------------------------------

    private fun showTab(i: Int, keepScroll: Boolean = false) {
        val y = if (keepScroll) (scrollRef?.scrollY ?: 0) else 0
        tab = i
        navItems.forEachIndexed { k, t -> t.setTextColor(if (k == i) ui.pal.accent else ui.pal.sub) }
        previewWrap.visibility = if (i <= 2) View.VISIBLE else View.GONE
        master.isChecked = prefs.getBoolean("on", true)
        content.removeAllViews()
        scrollRef = null
        if (i == 3) {
            content.addView(AppsPage(this, ui, prefs).build())
            return
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16))
        }
        when (i) {
            0 -> home(col)
            1 -> styleTab(col)
            2 -> behavior(col)
            4 -> tools(col)
        }
        val sv = ScrollView(this).apply { addView(col) }
        scrollRef = sv
        content.addView(sv)
        if (y > 0) sv.post { sv.scrollTo(0, y) }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun service(): IslandService? {
        val s = IslandService.instance
        if (s == null) toast("Finish the setup on the Home tab first")
        return s
    }

    private fun listenerEnabled(): Boolean =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true

    // ---- Home ---------------------------------------------------------------------------

    private fun setupRow(parent: LinearLayout, title: String, ok: Boolean, action: String, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(6), 0, ui.dp(6))
        }
        row.addView(ui.text(if (ok) "✅" else "⚠️", 18f, ui.pal.text).apply {
            setPadding(0, 0, ui.dp(10), 0)
        })
        row.addView(ui.text(title, 15f, ui.pal.text), ui.lp(0, WRAP, 1f))
        if (!ok) row.addView(ui.button(action) { onClick() })
        parent.addView(row)
    }

    private fun home(col: LinearLayout) {
        val overlay = Settings.canDrawOverlays(this)
        val listener = listenerEnabled()
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

        val setup = ui.card(col, "Setup")
        setupRow(setup, "Display over other apps", overlay, "Allow") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        setupRow(setup, "Notification access", listener, "Allow") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        setupRow(setup, "Battery set to Unrestricted", battery, "Open") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        ui.note(
            setup,
            if (overlay && listener) "Island is running: ${if (IslandService.instance != null) "yes" else "starting…"}"
            else "If notification access is greyed out: App info → ⋮ menu → Allow restricted settings."
        )

        val shape = ui.card(col, "Shape")
        ui.segmented(shape, listOf("Island", "Notch"), if (prefs.getBoolean("notch", false)) 1 else 0) { sel ->
            val e = prefs.edit()
            e.putBoolean("notch", sel == 1)
            for (k in Def.SIZE_KEYS) e.remove(k) // go back to that shape's default sizes
            e.apply()
            toast(if (sel == 1) "Notch defaults applied" else "Island defaults applied")
            refreshPreview()
        }
        ui.note(
            shape,
            "Island floats just below the top edge. Notch attaches to the top edge with curved ears, " +
                    "like a camera cut-out. Switching resets the sizes to that shape's defaults."
        )

        val test = ui.card(col, "Test it")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val names = listOf("Notif", "Call", "Music", "Charge", "Timer")
        names.forEachIndexed { k, n ->
            row.addView(ui.button(n, false) { service()?.demo(k) },
                ui.lp(0, WRAP, 1f).apply { if (k > 0) leftMargin = ui.dp(6) })
        }
        test.addView(row)
        ui.note(test, "These show on the real screen. The preview above only shows how it will look.")

        val tips = ui.card(col, "Tips")
        ui.note(
            tips,
            "• Turn off pop-up (heads-up) notifications in Settings → Notifications so Samsung's pop-ups " +
                    "don't cover the island. Wording varies by One UI version.\n" +
                    "• Tap the island to expand. Swipe up to collapse or dismiss. Long-press does what you set in Behavior.\n" +
                    "• The island cannot draw on the lock screen. Android doesn't allow it."
        )
    }

    // ---- Style --------------------------------------------------------------------------

    private fun swatch(row: LinearLayout, th: Theme?, idx: Int, selected: Boolean) {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4))
        }
        val circle = View(this)
        val g = GradientDrawable()
        g.setShape(GradientDrawable.OVAL)
        if (th == null) {
            g.setGradientType(GradientDrawable.SWEEP_GRADIENT)
            g.setColors(intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED))
        } else {
            g.setOrientation(GradientDrawable.Orientation.TL_BR)
            g.setColors(intArrayOf(th.bg1, th.bg2))
        }
        g.setStroke(ui.dp(if (selected) 3 else 1), if (selected) ui.pal.accent else ui.pal.line)
        circle.background = g
        cell.addView(circle, ui.lp(ui.dp(46), ui.dp(46)))
        cell.addView(ui.text(th?.name ?: "Custom", 11f, if (selected) ui.pal.accent else ui.pal.sub))
        cell.setOnClickListener {
            prefs.edit().putInt("th", idx).apply()
            refreshPreview()
            showTab(1, true)
        }
        row.addView(cell)
    }

    private fun styleTab(col: LinearLayout) {
        val notch = prefs.getBoolean("notch", false)

        val themeCard = ui.card(col, "Theme")
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cur = prefs.getInt("th", 0)
        PRESET_THEMES.forEachIndexed { i, t -> swatch(row, t, i, cur == i) }
        swatch(row, null, PRESET_THEMES.size, cur == PRESET_THEMES.size)
        hs.addView(row)
        themeCard.addView(hs)
        if (cur == PRESET_THEMES.size) {
            ui.colorRow(themeCard, "Background", "cbg", 0xFF101820.toInt(), null) { showTab(1, true) }
            ui.colorRow(themeCard, "Gradient end colour", "cbg2", 0, "Off") { showTab(1, true) }
            ui.colorRow(themeCard, "Accent colour", "cac", 0, "Auto") { showTab(1, true) }
        }

        val size = ui.card(col, "Size")
        ui.sliderRow(size, "Idle width", "iw", 40, 220, " dp", Def.get(prefs, "iw"))
        ui.sliderRow(size, "Idle height", "ih", 16, 48, " dp", Def.get(prefs, "ih"))
        ui.sliderRow(size, "Active width", "cw", 100, 300, " dp", Def.get(prefs, "cw"))
        ui.sliderRow(size, "Active height", "ch", 22, 64, " dp", Def.get(prefs, "ch"))
        ui.sliderRow(size, "Expanded width", "ew", 60, 100, " %", Def.get(prefs, "ew"))
        ui.sliderRow(size, "Expanded height", "eh", 100, 150, " %", Def.get(prefs, "eh"))

        val shape = ui.card(col, "Shape")
        ui.sliderRow(shape, "Roundness (collapsed)", "rc", 0, 100, " %", Def.get(prefs, "rc"))
        ui.sliderRow(shape, "Corner radius (expanded)", "re", 0, 44, " dp", Def.get(prefs, "re"))
        if (notch) ui.sliderRow(shape, "Notch ear size", "fl", 0, 24, " dp", Def.get(prefs, "fl"))

        val pos = ui.card(col, "Position")
        ui.sliderRow(pos, "Distance from top", "y", 0, 60, " dp", Def.get(prefs, "y"))
        ui.sliderRow(pos, "Horizontal offset", "x", -120, 120, " dp", Def.get(prefs, "x"))
        ui.note(pos, "Line the island up with your front camera. Negative moves left, positive moves right.")

        val look = ui.card(col, "Look")
        ui.sliderRow(look, "Opacity", "op", 30, 100, " %", 100)
        ui.sliderRow(look, "Border", "bd", 0, 4, " dp", 0)
        ui.sliderRow(look, "Text size", "ts", 80, 130, " %", 100)

        val anim = ui.card(col, "Animation")
        ui.choiceRow(anim, "Speed", listOf("Slow", "Normal", "Fast"), "as", 1)
        ui.choiceRow(anim, "Style", listOf("Bouncy", "Smooth"), "ast", 0)

        ui.button("Reset all style settings", false) {
            AlertDialog.Builder(this)
                .setMessage("Reset sizes, theme, look and animation to defaults?")
                .setPositiveButton("Reset") { _, _ ->
                    val e = prefs.edit()
                    for (k in Def.SIZE_KEYS + listOf("th", "cbg", "cbg2", "cac", "op", "bd", "ts", "as", "ast")) e.remove(k)
                    e.apply()
                    refreshPreview()
                    showTab(1)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }.also { col.addView(it) }
    }

    // ---- Behavior -----------------------------------------------------------------------

    private fun behavior(col: LinearLayout) {
        val idle = ui.card(col, "Always visible")
        ui.switchRow(idle, "Keep the island on screen", "Shows a small pill even when nothing is happening", "idle", true)
        ui.choiceRow(idle, "When idle, show", listOf("Empty", "Clock", "Battery", "Date"), "idleC", 0)
        ui.note(idle, "Tap the idle pill to open quick actions: flashlight, 5 minute timer and settings.")

        val show = ui.card(col, "Show in the island")
        ui.switchRow(show, "Music and video", null, "fm", true)
        ui.switchRow(show, "Calls and alarms", null, "fc", true)
        ui.switchRow(show, "Notifications", null, "fn", true)
        ui.switchRow(show, "Charging and low battery", null, "fch", true)
        ui.switchRow(show, "Live activities", "Navigation, stopwatch, workouts, location sharing", "fl2", true)

        val notif = ui.card(col, "Notifications")
        ui.sliderRow(notif, "Show each one for", "ns", 2, 15, " s", 5)
        ui.switchRow(notif, "Respect Do Not Disturb", "Stay quiet while DND is on", "dnd", true)
        ui.switchRow(notif, "Hide message content", "Show only the app name", "hc", false)
        ui.note(notif, "Notifications from the same app are grouped with a counter. Others wait in a short queue. Use the Apps tab to mute apps.")

        val touch = ui.card(col, "Gestures")
        ui.choiceRow(touch, "Tap on the collapsed island", listOf("Expand", "Open app"), "to", 0)
        ui.choiceRow(touch, "Long-press", listOf("Dismiss", "Open settings"), "ls", 0)
        ui.sliderRow(touch, "Collapse automatically after", "cs", 3, 30, " s", 9)
        ui.switchRow(touch, "Haptic feedback", "A small tick when it expands", "hp", true)

        val disp = ui.card(col, "Display")
        ui.switchRow(disp, "Hide in landscape", "Useful for full-screen video", "hl", true)
    }

    // ---- Tools --------------------------------------------------------------------------

    private fun tools(col: LinearLayout) {
        val t = ui.card(col, "Timer")
        val mins = listOf(1, 5, 10, 15, 30)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mins.forEachIndexed { k, m ->
            row.addView(ui.button("$m min", false) { service()?.startTimer(m * 60_000L) },
                ui.lp(0, WRAP, 1f).apply { if (k > 0) leftMargin = ui.dp(6) })
        }
        t.addView(row)
        t.addView(ui.button("Custom timer…", true) { customTimer() },
            ui.lp(MATCH, WRAP).apply { topMargin = ui.dp(8) })
        t.addView(ui.button("Start stopwatch", false) { service()?.startStopwatch() },
            ui.lp(MATCH, WRAP).apply { topMargin = ui.dp(8) })

        val q = ui.card(col, "Quick actions")
        q.addView(ui.button("Toggle flashlight", false) { service()?.toggleTorch() })
        ui.note(q, "The same actions are on the idle pill when you tap it.")
    }

    private fun customTimer() {
        val d = ui.d
        val m = NumberPicker(this).apply { minValue = 0; maxValue = 180; value = 10 }
        val s = NumberPicker(this).apply { minValue = 0; maxValue = 59; value = 0 }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (16 * d).toInt(), 0, 0)
        }
        wrap.addView(m)
        wrap.addView(TextView(this).apply { text = " min   " })
        wrap.addView(s)
        wrap.addView(TextView(this).apply { text = " sec" })
        AlertDialog.Builder(this)
            .setTitle("Custom timer")
            .setView(wrap)
            .setPositiveButton("Start") { _, _ ->
                val ms = (m.value * 60L + s.value) * 1000L
                if (ms > 0) service()?.startTimer(ms)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
