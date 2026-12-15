package com.example.dynamicisland

import android.app.Activity
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

private val ANIM_NAMES = listOf("Spring", "Smooth", "Fade", "Elastic", "Wave")

/** The settings app: Home, Style, Modules and Settings tabs, with a live preview of the island. */
class MainActivity : Activity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var ui: Ui
    private lateinit var frame: FrameLayout
    private lateinit var island: IslandView
    private lateinit var previewBox: FrameLayout
    private lateinit var previewWrap: LinearLayout
    private lateinit var pageHost: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var statusDot: View
    private lateinit var masterSwitch: Switch

    private val pages = arrayOfNulls<View>(4)
    private var tab = 0
    private var sub = -1 // open section in Settings, -1 = the list
    private var previewKind = 0
    private var previewSwap = false
    private val h = Handler(Looper.getMainLooper())

    private val navCells = ArrayList<LinearLayout>()
    private val navIcons = ArrayList<IconView>()
    private val navLabels = ArrayList<TextView>()
    private val chips = ArrayList<TextView>()

    private var welcome: View? = null
    private var hero: IslandView? = null
    private var heroIdx = 0

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    // ---- lifecycle ----------------------------------------------------------------------

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.get(this)
        ui = Ui(this, prefs) { refreshPreview() }
        val pal = ui.pal

        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (!pal.dark) {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        frame = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))

        root.addView(buildHeader())
        root.addView(buildPreview())
        pageHost = FrameLayout(this)
        root.addView(pageHost, ui.lp(MATCH, 0, 1f))
        root.addView(buildNav())
        setContentView(frame)

        selectTab(0)
        updateStatus()
        previewBox.post {
            island.widthLimit = previewBox.width
            refreshPreview()
        }
        if (!prefs.getBoolean("welcomed", false)) showWelcome()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        if (pages[0] != null) rebuild(0)
        if (tab == 3 && (sub == -1 || sub == 13)) rebuild(3) // permission status may have changed
        if (welcome != null) showWelcome()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBackPressed() {
        when {
            welcome != null -> closeWelcome()
            tab == 3 && sub >= 0 -> openSection(parentOf(sub))
            tab != 0 -> selectTab(0)
            else -> super.onBackPressed()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 21) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            prefs.edit().putBoolean("call_contacts", ok).apply()
            Contacts.forget()
            if (!ok) toast("Contacts stay off. Calls will show what the notification shows.")
            if (tab == 3) rebuild(3)
        }
    }

    // ---- permission state ---------------------------------------------------------------

    private fun hasNotifAccess(): Boolean =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true

    private fun hasA11y(): Boolean = IslandAccessibility.instance != null
    private fun hasOverlay(): Boolean = Settings.canDrawOverlays(this)

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun updateStatus() {
        val (txt, col) = when {
            !prefs.getBoolean("on", true) -> Pair("Paused", ui.pal.sub)
            !hasNotifAccess() || !(hasA11y() || hasOverlay()) -> Pair("Setup needed", ui.pal.warn)
            else -> Pair("Active", ui.pal.good)
        }
        statusText.text = txt
        statusDot.background = ui.rounded(col, 5f)
    }

    private fun openNotifAccess() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: Exception) {
            toast("Could not open settings")
        }
    }

    private fun openOverlay() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("Could not open settings")
        }
    }

    private fun openBattery() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: Exception) {
            toast("Could not open settings")
        }
    }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("Could not open settings")
        }
    }

    /** Prominent disclosure, shown before sending the person to the accessibility settings. */
    private fun openA11yWithDisclosure() {
        ui.dialog()
            .setTitle("Show above everything")
            .setMessage(
                "Dynamic Island uses an Android Accessibility Service only to:\n\n" +
                        "• draw the island above the status bar and other apps\n" +
                        "• notice which app is open, so you can hide the island in chosen apps\n" +
                        "• do actions you ask for: screenshot and opening the notification panel\n\n" +
                        "It cannot read your screen, what you type or your passwords. Nothing leaves your phone."
            )
            .setPositiveButton("Agree and continue") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                    toast("Could not open settings")
                }
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    // ---- header, preview, nav -----------------------------------------------------------

    private fun buildHeader(): View {
        val pal = ui.pal
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(20), ui.dp(12), ui.dp(16), ui.dp(8))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(ui.text("Dynamic Island", 26f, pal.text, true).apply { letterSpacing = -0.01f })
        val st = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(pal.chip, 12f)
            setPadding(ui.dp(9), ui.dp(3), ui.dp(11), ui.dp(3))
        }
        statusDot = View(this)
        statusText = ui.text("", 12.5f, pal.text, true)
        st.addView(statusDot, ui.lp(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(6) })
        st.addView(statusText)
        col.addView(st, ui.lp(WRAP, WRAP).apply { topMargin = ui.dp(5) })
        row.addView(col, ui.lp(0, WRAP, 1f))
        masterSwitch = Switch(this).apply {
            isChecked = prefs.getBoolean("on", true)
            setOnCheckedChangeListener { _, v ->
                prefs.edit().putBoolean("on", v).apply()
                updateStatus()
            }
        }
        row.addView(masterSwitch)
        return row
    }

    private fun buildPreview(): View {
        val pal = ui.pal
        previewWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        previewBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setShape(GradientDrawable.RECTANGLE)
                setOrientation(GradientDrawable.Orientation.TL_BR)
                setColors(intArrayOf(0xFF2B3A67.toInt(), 0xFF7B4B94.toInt(), 0xFFE0705A.toInt()))
                setCornerRadius(20f * ui.d)
            }
        }
        // front camera dot, so the island has something to hug
        previewBox.addView(View(this).apply {
            background = ui.rounded(0xFF050505.toInt(), 7f)
        }, FrameLayout.LayoutParams(ui.dp(13), ui.dp(13), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = ui.dp(12)
        })
        previewBox.addView(ui.text("Live preview · tap it, swipe it", 11f, 0xCCFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.dp(8)
        })

        island = IslandView(this)
        island.sizeCb = { w, hh ->
            val l = island.layoutParams
            if (l != null) {
                l.width = w
                l.height = hh
                island.layoutParams = l
            }
        }
        island.onToggle = { island.setExpanded(it) }
        island.onSwap = {
            previewSwap = !previewSwap
            refreshPreview()
        }
        // The preview reacts like the real island: tap opens it, a sideways swipe swaps the split bubble.
        island.onGesture = { g ->
            when (g) {
                G.TAP -> island.setExpanded(!island.expanded)
                G.LEFT, G.RIGHT -> {
                    previewSwap = !previewSwap
                    refreshPreview()
                }
            }
        }
        previewBox.addView(island, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        previewWrap.addView(previewBox, ui.lp(MATCH, ui.dp(150)).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
            topMargin = ui.dp(4)
        })

        val names = listOf("Idle", "Message", "Music", "Call", "Timer", "Split", "Charging")
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(4))
        }
        names.forEachIndexed { k, n ->
            val t = ui.text(n, 13f, pal.text, true).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(14), ui.dp(7), ui.dp(14), ui.dp(7))
                setOnClickListener {
                    previewKind = k
                    previewSwap = false
                    island.setExpanded(false)
                    paintChips()
                    refreshPreview()
                }
            }
            chips.add(t)
            chipRow.addView(t, ui.lp(WRAP, WRAP).apply { rightMargin = ui.dp(8) })
        }
        paintChips()
        previewWrap.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        })
        return previewWrap
    }

    private fun paintChips() {
        chips.forEachIndexed { k, t ->
            if (k == previewKind) {
                t.background = ui.rounded(ui.pal.accent, 16f)
                t.setTextColor(Color.WHITE)
            } else {
                t.background = ui.rounded(ui.pal.chip, 16f)
                t.setTextColor(ui.pal.text)
            }
        }
    }

    private fun refreshPreview() {
        if (!::island.isInitialized) return
        val st = Style.load(this)
        island.style = st
        val lp = island.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.topMargin = if (st.notch) 0 else ui.dp(min(st.y.toInt(), 24) + 4)
            island.layoutParams = lp
        }
        val idle = Demo.idle(this, st, Demo.previewButtons())
        when (previewKind) {
            0 -> island.bind(idle)
            1 -> island.bind(Demo.notif())
            2 -> island.bind(Demo.media())
            3 -> island.bind(Demo.call())
            4 -> island.bind(Demo.timer())
            5 -> if (previewSwap) island.bind(Demo.media(), Demo.timer()) else island.bind(Demo.timer(), Demo.media())
            else -> island.bind(Demo.charge(Demo.batteryLevel(this)))
        }
    }

    private fun buildNav(): View {
        val pal = ui.pal
        val labels = listOf("Home", "Style", "Modules", "Settings")
        val icons = listOf(Ic.HOME, Ic.PALETTE, Ic.STAR, Ic.SLIDERS)
        val outer = FrameLayout(this).apply {
            setBackgroundColor(pal.bg)
            setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(10))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ui.rounded(pal.card, 30f, pal.line, 1)
            elevation = ui.dp(6).toFloat()
            setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        }
        labels.forEachIndexed { k, n ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, ui.dp(7), 0, ui.dp(6))
                setOnClickListener {
                    if (k == 3 && tab == 3) {
                        openSection(-1) // tapping Settings again goes back to the list
                    } else {
                        if (k == 3) sub = -1
                        selectTab(k)
                    }
                }
            }
            val iv = IconView(this, icons[k], pal.sub)
            val lb = ui.text(n, 11f, pal.sub, true)
            cell.addView(iv, ui.lp(ui.dp(22), ui.dp(22)))
            cell.addView(lb, ui.lp(WRAP, WRAP).apply { topMargin = ui.dp(2) })
            navCells.add(cell)
            navIcons.add(iv)
            navLabels.add(lb)
            bar.addView(cell, ui.lp(0, WRAP, 1f).apply { leftMargin = ui.dp(2); rightMargin = ui.dp(2) })
        }
        outer.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP))
        return outer
    }

    private fun updatePreviewVisibility() {
        val show = tab <= 1 || (tab == 3 && (sub == 3 || sub == 6 || sub == 8))
        previewWrap.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun scrollOf(v: View?): ScrollView? {
        if (v is ScrollView) return v
        if (v is ViewGroup) {
            for (k in 0 until v.childCount) {
                val c = v.getChildAt(k)
                if (c is ScrollView) return c
            }
        }
        return null
    }

    private fun selectTab(i: Int, anim: Boolean = (i != tab)) {
        tab = i
        navCells.forEachIndexed { k, cell ->
            val sel = k == i
            navIcons[k].color = if (sel) ui.pal.accent else ui.pal.sub
            navIcons[k].invalidate()
            navLabels[k].setTextColor(if (sel) ui.pal.accent else ui.pal.sub)
            cell.background = if (sel) ui.rounded(alphaOf(ui.pal.accent, 0.15f), 22f) else null
        }
        updatePreviewVisibility()
        pageHost.removeAllViews()
        val pg = pages[i] ?: buildPage(i).also { pages[i] = it }
        pageHost.addView(pg, FrameLayout.LayoutParams(MATCH, MATCH))
        if (anim) {
            pg.alpha = 0f
            pg.translationY = ui.dp(10).toFloat()
            pg.animate().alpha(1f).translationY(0f).setDuration(180L).start()
        }
    }

    private fun rebuild(i: Int) {
        val y = scrollOf(pages[i])?.scrollY ?: 0
        pages[i] = null
        if (tab == i) {
            selectTab(i, false)
            val sv = scrollOf(pages[i])
            sv?.post { sv.scrollTo(0, y) }
        }
    }

    private fun buildPage(i: Int): View = when (i) {
        0 -> scroller { homePage(it) }
        1 -> scroller { stylePage(it) }
        2 -> scroller { ModulesPage(this, ui, prefs) { rebuild(2) }.build(it) }
        else -> buildSettings()
    }

    private fun scroller(fill: (LinearLayout) -> Unit): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(4), 0, ui.dp(24))
        }
        fill(col)
        return ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun openTab(i: Int) {
        if (i == 3) sub = -1
        selectTab(i)
    }

    /** Opens a Settings section. -1 is the list. Sections 1 and 7 live on the Style tab. */
    private fun openSection(k: Int) {
        if (k == 1 || k == 7) {
            selectTab(1)
            return
        }
        sub = k
        pages[3] = null
        selectTab(3, true)
    }

    private fun parentOf(k: Int): Int = when (k) {
        18 -> 2
        19 -> 14
        else -> -1
    }

    // ---- Home ---------------------------------------------------------------------------

    private fun demo(n: Int) {
        val s = IslandService.instance
        if (s == null) toast("Turn on notification access first") else s.demo(n)
    }

    private fun pill(label: String, on: Boolean, onDark: Boolean): View {
        val t = ui.text((if (on) "✓  " else "○  ") + label, 12.5f, Color.WHITE, true)
        t.setPadding(ui.dp(11), ui.dp(6), ui.dp(12), ui.dp(6))
        t.background = ui.rounded(if (on) 0x38FFFFFF else 0x1FFFFFFF, 14f)
        t.alpha = if (on || onDark) 1f else 0.85f
        return t
    }

    private fun shapeCard(p: LinearLayout) {
        val c1 = ui.card(p)
        ui.segmented(c1, listOf("Dynamic Island", "Notch"), if (prefs.getBoolean("notch", false)) 1 else 0) { sel ->
            val e = prefs.edit().putBoolean("notch", sel == 1)
            for (k in Def.SIZE_KEYS) e.remove(k) // go back to that shape's default sizes
            e.apply()
            refreshPreview()
            pages[1] = null
        }
        ui.note(c1, "Island floats under the camera. Notch sticks to the top edge with curved ears.")
    }

    private fun homePage(p: LinearLayout) {
        val pal = ui.pal
        val notif = hasNotifAccess()
        val above = hasA11y()
        val overlay = hasOverlay()
        val ok = notif && (above || overlay)
        val done = (if (notif) 1 else 0) + (if (above || overlay) 1 else 0)

        // status card
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (ok) intArrayOf(pal.accent, 0xFF5E5CE6.toInt()) else intArrayOf(0xFFFF9F0A.toInt(), 0xFFFF453A.toInt())
            ).apply { cornerRadius = 24f * ui.d }
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18))
        }
        hero.addView(ui.text(if (ok) "Your island is live" else "Finish setup", 22f, Color.WHITE, true))
        hero.addView(ui.text(
            if (ok) (if (above) "Drawing above everything, including the status bar" else "Drawing as an overlay under the status bar")
            else "$done of 2 required steps done",
            13.5f, 0xCCFFFFFF.toInt()
        ).apply { setPadding(0, ui.dp(4), 0, ui.dp(12)) })
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipRow.addView(pill("Notifications", notif, ok), ui.lp(WRAP, WRAP).apply { rightMargin = ui.dp(8) })
        chipRow.addView(pill(if (above) "Above everything" else "Overlay", above || overlay, ok))
        hero.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        })
        hero.addView(ui.text(if (ok) "Setup guide" else "Fix now", 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(0x33FFFFFF, 14f)
            setPadding(ui.dp(16), ui.dp(11), ui.dp(16), ui.dp(11))
            setOnClickListener { showWelcome() }
        }, ui.lp(MATCH, WRAP).apply { topMargin = ui.dp(14) })
        p.addView(hero, ui.lp(MATCH, WRAP).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
            topMargin = ui.dp(6)
            bottomMargin = ui.dp(4)
        })

        ui.header(p, "Quick access")
        val cq = ui.card(p)
        ui.grid(cq, 3, listOf(
            ui.actionTile(Ic.BELL, 0xFF0A84FF.toInt(), "Notifications") { openSection(2) },
            ui.actionTile(Ic.MUSIC, 0xFFFF375F.toInt(), "Music") { openSection(3) },
            ui.actionTile(Ic.BOLT, 0xFF30D158.toInt(), "Battery") { openSection(4) },
            ui.actionTile(Ic.TIMER, 0xFFFF9F0A.toInt(), "Timers") { openSection(5) },
            ui.actionTile(Ic.FOCUS, 0xFF5E5CE6.toInt(), "Focus") { openSection(9) },
            ui.actionTile(Ic.MIC, 0xFFFF9F0A.toInt(), "Voice") { openSection(10) },
            ui.actionTile(Ic.SUN, 0xFFFF375F.toInt(), "Edge light") { openSection(11) },
            ui.actionTile(Ic.CLOUD, 0xFF64A0FF.toInt(), "Weather") { openTab(2) },
            ui.actionTile(Ic.PALETTE, 0xFFBF5AF2.toInt(), "Themes") { openTab(1) }
        ))

        ui.header(p, "Your island")
        val c0 = ui.card(p)
        val th = prefs.getInt("th", 0)
        ui.linkRow(c0, Ic.PALETTE, 0xFFBF5AF2.toInt(), "Theme", "Colours, size and shape",
            if (th in PRESET_THEMES.indices) PRESET_THEMES[th].name else "Custom") { openTab(1) }
        ui.linkRow(c0, Ic.PILL, 0xFF0A84FF.toInt(), "Animation", "Speed and style",
            ANIM_NAMES[prefs.getInt("ast", 0).coerceIn(0, ANIM_NAMES.size - 1)]) { openSection(8) }
        ui.linkRow(c0, Ic.SPLIT, 0xFF5E5CE6.toInt(), "Gestures", "Tap, swipe and hold",
            Act.NAMES[Style.load(this).gestures[G.TAP].coerceIn(0, Act.NAMES.size - 1)]) { openSection(6) }
        ui.linkRow(c0, Ic.BOLT, 0xFF30D158.toInt(), "Performance", "Battery and memory",
            if (prefs.getBoolean("eco", false)) "Saver" else "Standard") { openSection(14) }

        ui.header(p, "Active features")
        val cf = ui.card(p)
        val feats = ArrayList<View>()
        fun f(name: String, key: String, def: Boolean) {
            val on = prefs.getBoolean(key, def)
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            }
            r.addView(View(this).apply { background = ui.rounded(if (on) pal.good else pal.line, 4f) },
                ui.lp(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(8) })
            r.addView(ui.text(name, 13.5f, if (on) pal.text else pal.sub, on))
            feats.add(r)
        }
        f("Notifications", "fn", true); f("Calls", "fc", true); f("Music", "fm", true); f("Charging", "fch", true)
        f("Navigation", "mNav", true); f("Payments", "mPay", true); f("Recording", "mRec", true); f("Launcher", "mLaunch", true)
        f("Voice", "mVoice", true); f("Weather", "w_on", false); f("Clipboard", "clip_on", false); f("Edge light", "edge_on", false)
        f("Quiet hours", "qh", false); f("Focus schedule", "f_sched", false)
        ui.grid(cf, 2, feats, 4)

        ui.header(p, "Shape")
        shapeCard(p)

        ui.header(p, "Try it live")
        val c2 = ui.card(p)
        ui.grid(c2, 3, listOf(
            ui.actionTile(Ic.BELL, 0xFF0A84FF.toInt(), "Message") { demo(0) },
            ui.actionTile(Ic.PHONE, 0xFF30D158.toInt(), "Call") { demo(1) },
            ui.actionTile(Ic.MUSIC, 0xFFFF375F.toInt(), "Music") { demo(2) },
            ui.actionTile(Ic.BOLT, 0xFF30D158.toInt(), "Charging") { demo(3) },
            ui.actionTile(Ic.TIMER, 0xFFFF9F0A.toInt(), "Timer") { demo(4) },
            ui.actionTile(Ic.SPLIT, 0xFF5E5CE6.toInt(), "Split") { demo(5) },
            ui.actionTile(Ic.WALLET, 0xFF30D158.toInt(), "Payment") { demo(6) },
            ui.actionTile(Ic.REC, 0xFFFF453A.toInt(), "Recording") { demo(7) },
            ui.actionTile(Ic.NAV, 0xFF30B0C7.toInt(), "Navigation") { demo(8) }
        ))
        ui.note(c2, "These play on your real screen. The preview above shows how it will look.")

        ui.header(p, "Permissions")
        val c3 = ui.card(p)
        permissionRows(c3)

        ui.header(p, "Tips")
        val c4 = ui.card(p)
        ui.note(c4, "Tap the island to open it. Swipe up to close or dismiss it. Swipe sideways to switch between two activities. " +
                "Swipe down to pull the notification panel. Press and hold for settings. Every gesture can be changed in Settings.")
    }

    private fun permissionRows(c3: LinearLayout) {
        val pal = ui.pal
        ui.linkRow(c3, Ic.BELL, 0xFFFF453A.toInt(), "Notification access", "Required to read notifications and music",
            if (hasNotifAccess()) "On" else "Required", if (hasNotifAccess()) pal.good else pal.bad) { openNotifAccess() }
        ui.linkRow(c3, Ic.PIN, 0xFF5E5CE6.toInt(), "Show above everything", "Covers the status bar and apps",
            if (hasA11y()) "On" else "Recommended", if (hasA11y()) pal.good else pal.warn) { openA11yWithDisclosure() }
        ui.linkRow(c3, Ic.GRID, 0xFF0A84FF.toInt(), "Display over other apps", "Fallback if you skip the option above",
            if (hasOverlay()) "On" else "Off", if (hasOverlay()) pal.good else pal.sub) { openOverlay() }
        ui.linkRow(c3, Ic.BOLT, 0xFF30D158.toInt(), "Battery", "Stop Android from putting the island to sleep",
            null) { openBattery() }
    }

    // ---- Style --------------------------------------------------------------------------

    private fun stylePage(p: LinearLayout) {
        val notch = prefs.getBoolean("notch", false)
        val dm = Def.sizes(notch)
        val th = prefs.getInt("th", 0)

        ui.header(p, "Theme")
        val c0 = ui.card(p)
        val tiles = ArrayList<View>()
        PRESET_THEMES.forEachIndexed { k, t ->
            tiles.add(ThemeTile(this, ui.pal, t.name, t.bg1, t.bg2, t.accent, t.text, th == k, false).apply {
                minimumHeight = ui.dp(92)
                setOnClickListener {
                    prefs.edit().putInt("th", k).apply()
                    refreshPreview()
                    rebuild(1)
                }
            })
        }
        val custom = PRESET_THEMES.size
        tiles.add(ThemeTile(this, ui.pal, "Custom", 0, 0, 0, Color.WHITE, th !in PRESET_THEMES.indices, true).apply {
            minimumHeight = ui.dp(92)
            setOnClickListener {
                prefs.edit().putInt("th", custom).apply()
                refreshPreview()
                rebuild(1)
            }
        })
        ui.grid(c0, 3, tiles)
        if (th !in PRESET_THEMES.indices) {
            ui.colorRow(c0, "Background", "cbg", 0xFF101820.toInt(), null) { refreshPreview(); rebuild(1) }
            ui.colorRow(c0, "Second colour (gradient)", "cbg2", 0, "None") { refreshPreview(); rebuild(1) }
            ui.colorRow(c0, "Accent", "cac", 0, "Auto") { refreshPreview(); rebuild(1) }
        }

        ui.header(p, "Size")
        val c1 = ui.card(p)
        ui.sliderRow(c1, "Idle width", "iw", 40, 220, " dp", dm["iw"] ?: 96)
        ui.sliderRow(c1, "Idle height", "ih", 18, 50, " dp", dm["ih"] ?: 30)
        ui.sliderRow(c1, "Alert width", "cw", 100, 320, " dp", dm["cw"] ?: 190)
        ui.sliderRow(c1, "Alert height", "ch", 22, 60, " dp", dm["ch"] ?: 38)
        ui.sliderRow(c1, "Opened width", "ew", 60, 100, " %", dm["ew"] ?: 92)
        ui.sliderRow(c1, "Opened height", "eh", 70, 160, " %", dm["eh"] ?: 100)

        ui.header(p, "Shape and position")
        val c2 = ui.card(p)
        ui.sliderRow(c2, "Roundness (closed)", "rc", 50, 100, " %", dm["rc"] ?: 100)
        ui.sliderRow(c2, "Roundness (opened)", "re", 12, 44, " dp", dm["re"] ?: 30)
        if (notch) ui.sliderRow(c2, "Ear curve", "fl", 0, 24, " dp", dm["fl"] ?: 10)
        ui.sliderRow(c2, "Distance from top", "y", 0, 60, " dp", dm["y"] ?: 6)
        ui.sliderRow(c2, "Left / right shift", "x", -120, 120, " dp", dm["x"] ?: 0)

        ui.header(p, "Look")
        val c3 = ui.card(p)
        ui.sliderRow(c3, "Text size", "ts", 70, 150, " %", 100)
        ui.sliderRow(c3, "Opacity", "op", 40, 100, " %", 100)
        ui.sliderRow(c3, "Outline", "bd", 0, 3, " dp", 0)
        ui.sliderRow(c3, "Icon size", "isz", 60, 140, " %", 100)
        ui.sliderRow(c3, "Shadow", "sh", 0, 100, " %", 30)
        ui.colorRow(c3, "Outline colour", "bdc", 0, "Auto") { refreshPreview(); rebuild(1) }

        ui.header(p, "Reset")
        val c4 = ui.card(p)
        ui.linkRow(c4, Ic.REFRESH, 0xFFFF9F0A.toInt(), "Reset sizes and position", "Back to the defaults for this shape") {
            val e = prefs.edit()
            for (k in Def.SIZE_KEYS) e.remove(k)
            e.apply()
            refreshPreview()
            rebuild(1)
        }
    }

    // ---- Behavior -----------------------------------------------------------------------

    private fun fmtTime(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

    private fun pickTime(key: String, def: Int) {
        val cur = prefs.getInt(key, def)
        TimePickerDialog(this, { _, hh, mm ->
            prefs.edit().putInt(key, hh * 60 + mm).apply()
            rebuild(3)
        }, cur / 60, cur % 60, true).show()
    }

    private fun needService(): IslandService? {
        val s = IslandService.instance
        if (s == null) toast("Turn on notification access first")
        return s
    }

    // ---- Settings: a list of sections, each opening its own page --------------------------

    private class Sec(val id: Int, val name: String, val icon: Int, val color: Int, val sub: String)

    private val SECS = listOf(
        Sec(0, "General", Ic.SLIDERS, 0xFF8E8E93.toInt(), "App look, shape, always-on island"),
        Sec(1, "Island appearance", Ic.PILL, 0xFF0A84FF.toInt(), "Size, shape, position, colours"),
        Sec(2, "Notifications", Ic.BELL, 0xFFFF453A.toInt(), "What shows, apps, quiet hours"),
        Sec(3, "Music", Ic.MUSIC, 0xFFFF375F.toInt(), "Player, artwork, waveform"),
        Sec(4, "Battery", Ic.BOLT, 0xFF30D158.toInt(), "Charging and low battery"),
        Sec(5, "Timers", Ic.TIMER, 0xFFFF9F0A.toInt(), "Countdowns and stopwatch"),
        Sec(6, "Gestures", Ic.SPLIT, 0xFF5E5CE6.toInt(), "Tap, swipe, hold, drag"),
        Sec(7, "Themes", Ic.PALETTE, 0xFFBF5AF2.toInt(), "Presets and custom colours"),
        Sec(8, "Animations", Ic.STAR, 0xFF64D2FF.toInt(), "Style, speed, reduced motion"),
        Sec(9, "Focus mode", Ic.FOCUS, 0xFF5E5CE6.toInt(), "Sessions, schedule, allowlist"),
        Sec(10, "Voice assistant", Ic.MIC, 0xFFFF9F0A.toInt(), "Commands and spoken replies"),
        Sec(11, "Edge lighting", Ic.SUN, 0xFFFF375F.toInt(), "Glowing screen edge"),
        Sec(12, "Privacy", Ic.SHIELD, 0xFF30D158.toInt(), "What is stored and what is not"),
        Sec(13, "Permissions", Ic.PIN, 0xFF0A84FF.toInt(), "Status and why each is needed"),
        Sec(14, "Performance", Ic.BOLT, 0xFFFF9F0A.toInt(), "Battery and memory"),
        Sec(15, "Quick tools and history", Ic.TIMER, 0xFF30B0C7.toInt(), "Timers, torch, recent notifications"),
        Sec(16, "Backup and reset", Ic.COPY, 0xFF5E5CE6.toInt(), "Copy, restore or reset settings"),
        Sec(17, "About and help", Ic.INFO, 0xFF8E8E93.toInt(), "Version, troubleshooting")
    )

    private fun secValue(id: Int): Pair<String?, Int> {
        val pal = ui.pal
        fun onOff(key: String, def: Boolean): Pair<String?, Int> =
            if (prefs.getBoolean(key, def)) Pair("On", pal.good) else Pair("Off", pal.sub)
        return when (id) {
            2 -> onOff("fn", true)
            3 -> onOff("fm", true)
            4 -> onOff("fch", true)
            5 -> {
                val n = try { IslandService.instance?.timers?.timers?.size ?: 0 } catch (e: Exception) { 0 }
                if (n > 0) Pair("$n active", pal.warn) else Pair(null, 0)
            }
            6 -> Pair(Act.NAMES[Style.load(this).gestures[G.TAP].coerceIn(0, Act.NAMES.size - 1)], pal.sub)
            7 -> {
                val th = prefs.getInt("th", 0)
                Pair(if (th in PRESET_THEMES.indices) PRESET_THEMES[th].name else "Custom", pal.sub)
            }
            8 -> Pair(ANIM_NAMES[prefs.getInt("ast", 0).coerceIn(0, ANIM_NAMES.size - 1)], pal.sub)
            9 -> if (prefs.getBoolean("f_sched", false)) Pair("Scheduled", pal.good) else Pair(null, 0)
            10 -> onOff("mVoice", true)
            11 -> onOff("edge_on", false)
            13 -> if (hasNotifAccess() && (hasA11y() || hasOverlay())) Pair("All set", pal.good) else Pair("Needs setup", pal.warn)
            14 -> if (prefs.getBoolean("eco", false)) Pair("Saver", pal.good) else Pair("Standard", pal.sub)
            else -> Pair(null, 0)
        }
    }

    private fun buildSettings(): View {
        if (sub >= 0) return settingsPage(sub)
        return scroller { p ->
            fun group(vararg ids: Int) {
                val c = ui.card(p)
                for (id in ids) {
                    val s = SECS[id]
                    val (v, vc) = secValue(id)
                    ui.linkRow(c, s.icon, s.color, s.name, s.sub, v, vc) { openSection(id) }
                }
            }
            ui.header(p, "Island")
            group(0, 1, 7, 8, 6)
            ui.header(p, "Activities")
            group(2, 3, 4, 5)
            ui.header(p, "Modes")
            group(9, 10, 11)
            ui.header(p, "Privacy and system")
            group(12, 13, 14)
            ui.header(p, "More")
            group(15, 16, 17)
            ui.note(p, "Weather, clipboard, payments, navigation, screen recording and the app launcher are in the Modules tab.")
        }
    }

    private fun settingsPage(k: Int): View {
        val pal = ui.pal
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(6), ui.dp(2), ui.dp(16), ui.dp(4))
        }
        val back = IconView(this, Ic.CHEVRON, pal.accent).apply {
            rotation = 180f
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            setOnClickListener { openSection(parentOf(k)) }
        }
        bar.addView(back, ui.lp(ui.dp(44), ui.dp(44)))
        val title = when (k) {
            18 -> "App filter"
            19 -> "Hide island in apps"
            else -> SECS[k].name
        }
        bar.addView(ui.text(title, 21f, pal.text, true), ui.lp(0, WRAP, 1f))
        box.addView(bar, ui.lp(MATCH, WRAP))
        val body: View = when (k) {
            18 -> AppsPage(
                this, ui, prefs, "blocked", true,
                "Choose which apps may show notifications in the island. Calls and alarms always show.",
                "Block all", "Allow all"
            ).build()
            19 -> AppsPage(
                this, ui, prefs, "hideIn", false,
                "The island hides itself while these apps are open. Needs the accessibility option.",
                "Hide in all", "Clear all"
            ).build()
            else -> scroller { fillSection(k, it) }
        }
        box.addView(body, ui.lp(MATCH, 0, 1f))
        return box
    }

    private fun needContacts() {
        if (prefs.getBoolean("call_contacts", false) && !Contacts.granted(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 21)
        }
    }

    private fun mods(p: LinearLayout, name: String) {
        ModulesPage(this, ui, prefs) { rebuild(3) }.section(name, p)
    }

    private fun fillSection(k: Int, p: LinearLayout) {
        val pal = ui.pal
        when (k) {
            0 -> {
                ui.header(p, "This app")
                val c = ui.card(p)
                ui.text("App appearance", 16f, pal.text).let {
                    it.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0)
                    c.addView(it, ui.lp(MATCH, WRAP))
                }
                ui.segmented(c, listOf("System", "Light", "Dark"), prefs.getInt("app_mode", 0)) { sel ->
                    prefs.edit().putInt("app_mode", sel).apply()
                    recreate()
                }
                ui.colorRow(c, "Accent colour", "app_acc", 0, "Blue") { recreate() }

                ui.header(p, "Shape")
                shapeCard(p)

                ui.header(p, "Always-on island")
                val c0 = ui.card(p)
                ui.switchRow(c0, Ic.PILL, 0xFF0A84FF.toInt(), "Keep island visible", "Shows even with no notifications", "idle", true)
                ui.choiceRow(c0, "Idle text", listOf("Nothing", "Time", "Battery", "Date"), "idleC", 0)
                ui.switchRow(c0, Ic.SPLIT, 0xFF5E5CE6.toInt(), "Split bubble", "A second activity shows as a small bubble", "split", true)
                ui.switchRow(c0, Ic.SLIDERS, 0xFF64D2FF.toInt(), "Fit to content", "Closed island is only as wide as it needs", "fit", true)

                ui.header(p, "Screen")
                val c5 = ui.card(p)
                ui.switchRow(c5, Ic.PHONE, 0xFF8E8E93.toInt(), "Hide in landscape", "Good for videos and games", "hl", true)
                ui.switchRow(c5, Ic.PHONE, 0xFF8E8E93.toInt(), "Haptic feedback", "A tiny buzz when it opens", "hp", true)
            }
            2 -> {
                ui.header(p, "What it shows")
                val c1 = ui.card(p)
                ui.switchRow(c1, Ic.BELL, 0xFF0A84FF.toInt(), "Notifications", null, "fn", true)
                ui.switchRow(c1, Ic.PHONE, 0xFF30D158.toInt(), "Calls and alarms", null, "fc", true)
                ui.switchRow(c1, Ic.PIN, 0xFF5E5CE6.toInt(), "Live activities", "Navigation, stopwatch, workouts", "fl2", true)
                ui.switchRow(c1, Ic.VOLUME, 0xFF64D2FF.toInt(), "Volume and ringer", "Shows when you press the volume keys", "hud", false)

                ui.header(p, "Stack")
                val c2 = ui.card(p)
                ui.switchRow(c2, Ic.SPLIT, 0xFF5E5CE6.toInt(), "Group by app", "Several from one app show as one with a count", "grp", true)
                ui.switchRow(c2, Ic.SHIELD, 0xFF8E8E93.toInt(), "Hide message content", "Shows only the app name", "hc", false)
                ui.switchRow(c2, Ic.MOON, 0xFF5E5CE6.toInt(), "Respect Do Not Disturb", null, "dnd", true)
                ui.switchRow(c2, Ic.BELL, 0xFF8E8E93.toInt(), "Dismiss also clears the notification", "Swipe-dismiss removes it from the shade too", "clr", false)
                ui.sliderRow(c2, "Show each for", "ns", 2, 15, " s", 5)
                ui.sliderRow(c2, "Close opened island after", "cs", 3, 30, " s", 9)

                ui.header(p, "Apps")
                val c3 = ui.card(p)
                val nb = prefs.getStringSet("blocked", emptySet())?.size ?: 0
                ui.linkRow(c3, Ic.GRID, 0xFF0A84FF.toInt(), "Choose apps", "Block or allow each app", if (nb > 0) "$nb blocked" else "All allowed") { openSection(18) }
                ui.linkRow(c3, Ic.BELL, 0xFF8E8E93.toInt(), "Recent notifications", "Press and hold one to mute that app",
                    "${IslandService.instance?.historySnapshot()?.size ?: 0}") { showHistory() }

                ui.header(p, "Quiet hours")
                val c4 = ui.card(p)
                ui.switchRow(c4, Ic.MOON, 0xFF5E5CE6.toInt(), "Quiet hours", "No notification pop-ups. Calls and alarms still show.", "qh", false) { rebuild(3) }
                if (prefs.getBoolean("qh", false)) {
                    ui.linkRow(c4, Ic.CLOCK, 0xFF8E8E93.toInt(), "From", null, fmtTime(prefs.getInt("qs", 22 * 60))) { pickTime("qs", 22 * 60) }
                    ui.linkRow(c4, Ic.CLOCK, 0xFF8E8E93.toInt(), "Until", null, fmtTime(prefs.getInt("qe", 7 * 60))) { pickTime("qe", 7 * 60) }
                }
            }
            3 -> {
                ui.header(p, "Music player")
                val c = ui.card(p)
                ui.switchRow(c, Ic.MUSIC, 0xFFFF375F.toInt(), "Music controls", "Shows what is playing, with play, next and previous", "fm", true)
                ui.switchRow(c, Ic.PALETTE, 0xFFBF5AF2.toInt(), "Artwork background", "A soft blur of the album cover", "m_art", true)
                ui.switchRow(c, Ic.VOLUME, 0xFF64D2FF.toInt(), "Animated waveform", "Off in battery saver", "m_wave", true)
                ui.note(c, "Works with Spotify, YouTube Music and other players that share a media session. A player that does not offer " +
                        "next, previous or a position simply shows fewer controls.")
            }
            4 -> mods(p, "battery")
            5 -> mods(p, "timers")
            6 -> {
                ui.header(p, "Gestures")
                val c4 = ui.card(p)
                val cur = Style.load(this).gestures
                for (g in G.KEYS.indices) {
                    ui.linkRow(c4, -1, 0, G.NAMES[g], null, Act.NAMES[cur[g].coerceIn(0, Act.NAMES.size - 1)]) {
                        ui.dialog().setTitle(G.NAMES[g])
                            .setItems(Act.NAMES.toTypedArray()) { _, which ->
                                prefs.edit().putInt(G.KEYS[g], which).apply()
                                refreshPreview()
                                rebuild(3)
                            }.show()
                    }
                }
                ui.sliderRow(c4, "Gesture sensitivity", "sens", 50, 150, " %", 100)
                ui.note(c4, "Double tap adds a short wait to single taps, so it is off until you pick an action. Swipes only work on the closed " +
                        "island, so they never get in the way of its buttons. \"Move the island\" on long press lets you drag it, and it stays where you let go.")
            }
            8 -> {
                ui.header(p, "Style")
                val c = ui.card(p)
                ui.choiceRow(c, "Animation style", ANIM_NAMES, "ast", 0)
                ui.choiceRow(c, "Animation speed", listOf("Slow", "Normal", "Fast"), "as", 1)
                ui.switchRow(c, Ic.BELL, 0xFFFF9F0A.toInt(), "Arrival pop", "A small pulse when something new arrives", "pulse", true)
                val off = try {
                    android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
                } catch (e: Exception) {
                    false
                }
                ui.note(c, if (off) "Android's animations are turned off, so the island does not animate."
                else "If you turn animations off in Android (Developer options or Accessibility), the island stops animating too.")
            }
            9 -> mods(p, "focus")
            10 -> {
                mods(p, "voice")
                ui.header(p, "Spoken replies")
                val c = ui.card(p)
                ui.switchRow(c, Ic.VOLUME, 0xFF30D158.toInt(), "Speak the answer", "Uses Android's text-to-speech. Nothing is sent anywhere.", "v_speak", false)
            }
            11 -> mods(p, "edge")
            12 -> {
                ui.header(p, "On this phone")
                val c = ui.card(p)
                ui.linkRow(c, Ic.SHIELD, 0xFF30D158.toInt(), "Privacy statement", "Everything stays on your phone") { showPrivacy() }
                ui.switchRow(c, Ic.SHIELD, 0xFF8E8E93.toInt(), "Hide message content", "Shows only the app name", "hc", false)
                ui.switchRow(c, Ic.PHONE, 0xFF30D158.toInt(), "Contact names on calls", "Looks up a caller's name and photo on this phone. Asks for Contacts.", "call_contacts", false) { needContacts() }

                ui.header(p, "Clear")
                val c2 = ui.card(p)
                ui.linkRow(c2, Ic.TRASH, 0xFFFF453A.toInt(), "Notification history", "Kept in memory only") {
                    IslandService.instance?.clearHistory()
                    toast("Cleared")
                }
                ui.linkRow(c2, Ic.TRASH, 0xFFFF453A.toInt(), "Clipboard history", "Kept in memory only") {
                    IslandService.instance?.clearClipHistory()
                    toast("Cleared")
                }
                ui.linkRow(c2, Ic.TRASH, 0xFFFF453A.toInt(), "Voice notes", "Saved on this phone") {
                    Notes.clear(prefs)
                    toast("Cleared")
                }
                ui.note(c2, "No microphone or camera access. No accounts, ads or trackers. Payment text is read on the phone only, and codes and PINs are never shown or stored.")
            }
            13 -> {
                ui.header(p, "Status")
                val c = ui.card(p)
                permissionRows(c)
                ui.linkRow(c, Ic.PHONE, 0xFF30D158.toInt(), "Contacts (optional)", "Only for caller names. Off by default",
                    if (Contacts.granted(this)) "Allowed" else "Off", if (Contacts.granted(this)) pal.good else pal.sub) {
                    if (Contacts.granted(this)) openAppInfo()
                    else {
                        prefs.edit().putBoolean("call_contacts", true).apply()
                        needContacts()
                    }
                }
                ui.header(p, "Why each one is needed")
                val c2 = ui.card(p)
                ui.note(c2, "Notification access: reads notifications and music so they can be drawn in the island. Nothing leaves your phone.")
                ui.note(c2, "Show above everything (accessibility): only draws above apps, notices which app is open, and does the screenshot and " +
                        "notification-panel actions you ask for. It cannot read your screen.")
                ui.note(c2, "Display over other apps: a fallback way to draw the island under the status bar.")
                ui.note(c2, "Internet: only for weather, and only if you turn weather on.")
                ui.note(c2, "Microphone: not used. Voice commands open Android's own speech window, so you always see when it listens.")
                ui.note(c2, "Android opens these screens only when you tap a row. The app never reopens them by itself.")
            }
            14 -> {
                ui.header(p, "Battery and memory")
                val c = ui.card(p)
                ui.switchRow(c, Ic.BOLT, 0xFF30D158.toInt(), "Battery saver look", "Turns off waveforms, rain and glow animations", "eco", false)
                ui.linkRow(c, Ic.GRID, 0xFF0A84FF.toInt(), "Hide island in apps", "Videos, games, camera",
                    "${prefs.getStringSet("hideIn", emptySet())?.size ?: 0}") { openSection(19) }
                ui.linkRow(c, Ic.BOLT, 0xFF30D158.toInt(), "Battery settings", "Set to Unrestricted so it is never stopped") { openBattery() }
                ui.linkRow(c, Ic.REFRESH, 0xFFFF9F0A.toInt(), "Restart the island", "If it stops showing or reacting") {
                    IslandService.rebind(this)
                    toast("Restarting…")
                }
                ui.note(c, "The island is removed while the screen is off. It runs a one-second timer only while a timer, call, recording or focus " +
                        "session needs it, and animations stop when nothing is showing. Modules load only when used. Notification history, clipboard " +
                        "history and app icons are kept in a small amount of memory, never on disk.")
            }
            15 -> {
                ui.header(p, "Quick tools")
                val c0 = ui.card(p)
                ui.grid(c0, 3, listOf(
                    ui.actionTile(Ic.TIMER, 0xFFFF9F0A.toInt(), "1 min") { needService()?.startTimer(60_000L) },
                    ui.actionTile(Ic.TIMER, 0xFFFF9F0A.toInt(), "5 min") { needService()?.startTimer(5 * 60_000L) },
                    ui.actionTile(Ic.TIMER, 0xFFFF9F0A.toInt(), "10 min") { needService()?.startTimer(10 * 60_000L) },
                    ui.actionTile(Ic.CLOCK, 0xFF5E5CE6.toInt(), "Stopwatch") { needService()?.startStopwatch() },
                    ui.actionTile(Ic.CAMERA, 0xFF0A84FF.toInt(), "Screenshot") {
                        if (!hasA11y()) toast("Turn on \"Show above everything\" first") else needService()?.capture()
                    },
                    ui.actionTile(Ic.SUN, 0xFFFFD60A.toInt(), "Torch") { needService()?.toggleTorch() }
                ))
                ui.header(p, "History")
                val c1 = ui.card(p)
                val count = IslandService.instance?.historySnapshot()?.size ?: 0
                ui.linkRow(c1, Ic.BELL, 0xFF0A84FF.toInt(), "Recent notifications", "Kept in memory only, never saved", "$count") { showHistory() }
            }
            16 -> {
                ui.header(p, "Backup")
                val c2 = ui.card(p)
                ui.linkRow(c2, Ic.COPY, 0xFF5E5CE6.toInt(), "Copy my settings", "Puts them on the clipboard as text") {
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("Dynamic Island settings", exportSettings()))
                    toast("Settings copied")
                }
                ui.linkRow(c2, Ic.SHARE, 0xFF30D158.toInt(), "Restore from clipboard", "Paste settings you copied earlier") { restoreSettings() }
                ui.header(p, "Danger zone")
                val c5 = ui.card(p)
                ui.linkRow(c5, Ic.TRASH, 0xFFFF453A.toInt(), "Reset everything", "Clears all settings and app lists") {
                    ui.dialog().setTitle("Reset everything?")
                        .setMessage("All your settings go back to the defaults.")
                        .setPositiveButton("Reset") { _, _ ->
                            val w = prefs.getBoolean("welcomed", true)
                            prefs.edit().clear().putBoolean("welcomed", w).apply()
                            recreate()
                        }
                        .setNegativeButton("Cancel", null).show()
                }
            }
            17 -> {
                ui.header(p, "Troubleshoot")
                val c3 = ui.card(p)
                ui.linkRow(c3, Ic.REFRESH, 0xFFFF9F0A.toInt(), "Restart the island", "If it stops showing or reacting") {
                    IslandService.rebind(this)
                    toast("Restarting…")
                }
                ui.linkRow(c3, Ic.BOLT, 0xFF30D158.toInt(), "Battery settings", "Set to Unrestricted so it is never stopped") { openBattery() }
                ui.linkRow(c3, Ic.INFO, 0xFF8E8E93.toInt(), "App info", "Allow restricted settings") { openAppInfo() }
                ui.note(c3, "If the accessibility option is greyed out: open App info, tap the three dots at the top right and choose \"Allow restricted settings\", then try again.")

                ui.header(p, "About")
                val c4 = ui.card(p)
                val ver = try {
                    packageManager.getPackageInfo(packageName, 0).versionName ?: "4.0"
                } catch (e: Exception) {
                    "4.0"
                }
                ui.linkRow(c4, Ic.INFO, 0xFF0A84FF.toInt(), "Version", null, ver) {}
                ui.linkRow(c4, Ic.SHIELD, 0xFF30D158.toInt(), "Privacy", "Everything stays on your phone") { showPrivacy() }
                ui.linkRow(c4, Ic.SHARE, 0xFF5E5CE6.toInt(), "Share the app", null) {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Try Dynamic Island: https://play.google.com/store/apps/details?id=$packageName")
                    startActivity(Intent.createChooser(i, "Share"))
                }
                ui.linkRow(c4, Ic.PIN, 0xFFFF375F.toInt(), "Rate the app", null) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName")))
                    }
                }
            }
        }
    }

    private fun showPrivacy() {
        ui.dialog().setTitle("Privacy")
            .setMessage(
                "Dynamic Island has no ads, no trackers and no account.\n\n" +
                        "It reads notifications and music info only to draw them in the island. Nothing is stored except your settings. " +
                        "Notification and clipboard history live in memory until the service stops.\n\n" +
                        "The internet is used only for weather, and only if you turn weather on and type a place. Only those coordinates are sent.\n\n" +
                        "Contacts are used only if you turn on caller names. Voice commands use Android's own visible speech window, and this app " +
                        "has no microphone permission. Payment notifications are read on the phone, and PINs and codes are never shown.\n\n" +
                        "The optional accessibility service is used only to draw above other apps, notice which app is open and perform " +
                        "the screenshot and notification-panel actions you ask for."
            )
            .setPositiveButton("OK", null).show()
    }

    private fun showHistory() {
        val list = IslandService.instance?.historySnapshot().orEmpty()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
        }
        var dlg: android.app.AlertDialog? = null
        if (list.isEmpty()) {
            col.addView(ui.text("Nothing yet. Notifications the island shows will appear here. Press and hold one to stop that app from showing.", 14f, ui.pal.sub))
        }
        val now = System.currentTimeMillis()
        for (n in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, ui.dp(8), 0, ui.dp(8))
                setOnClickListener {
                    n.open?.invoke()
                    dlg?.dismiss()
                }
                setOnLongClickListener {
                    if (n.pkg.isNotEmpty()) {
                        val set = HashSet(prefs.getStringSet("blocked", emptySet()) ?: emptySet())
                        set.add(n.pkg)
                        prefs.edit().putStringSet("blocked", set).apply()
                        toast("${n.app} will not show in the island")
                    }
                    true
                }
            }
            val when_ = DateUtils.getRelativeTimeSpanString(n.time, now, DateUtils.MINUTE_IN_MILLIS)
            row.addView(ui.text("${n.app} · $when_", 12f, ui.pal.sub))
            row.addView(ui.text(n.title.ifBlank { n.app }, 15f, ui.pal.text, true))
            if (n.text.isNotBlank()) row.addView(ui.text(n.text, 13f, ui.pal.sub).apply { maxLines = 2 })
            col.addView(row)
        }
        dlg = ui.dialog().setTitle("Recent notifications")
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Close", null)
            .setNegativeButton("Clear") { _, _ ->
                IslandService.instance?.clearHistory()
                rebuild(3)
            }
            .show()
    }

    // ---- backup -------------------------------------------------------------------------

    private fun exportSettings(): String {
        val o = JSONObject()
        for ((k, v) in prefs.all) {
            if (k == "welcomed") continue
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "a").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            o.put(k, e)
        }
        return o.toString()
    }

    private fun restoreSettings() {
        val cm = getSystemService(ClipboardManager::class.java)
        val txt = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        try {
            val o = JSONObject(txt)
            val ed = prefs.edit()
            val keep = prefs.getBoolean("welcomed", true)
            ed.clear()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val e = o.getJSONObject(k)
                when (e.getString("t")) {
                    "b" -> ed.putBoolean(k, e.getBoolean("v"))
                    "i" -> ed.putInt(k, e.getInt("v"))
                    "s" -> ed.putString(k, e.getString("v"))
                    "a" -> {
                        val arr = e.getJSONArray("v")
                        val s = HashSet<String>()
                        for (j in 0 until arr.length()) s.add(arr.getString(j))
                        ed.putStringSet(k, s)
                    }
                }
            }
            ed.putBoolean("welcomed", keep)
            ed.apply()
            for (j in pages.indices) pages[j] = null
            selectTab(tab)
            refreshPreview()
            toast("Settings restored")
        } catch (e: Exception) {
            toast("The clipboard does not hold copied settings")
        }
    }

    // ---- welcome / setup guide ----------------------------------------------------------

    private val heroTick = object : Runnable {
        override fun run() {
            val hv = hero ?: return
            if (welcome == null) return
            val st = Style.load(this@MainActivity)
            hv.style = st
            when (heroIdx % 6) {
                0 -> hv.bind(Demo.idle(this@MainActivity, st, Demo.previewButtons()))
                1 -> hv.bind(Demo.notif())
                2 -> hv.bind(Demo.media())
                3 -> hv.bind(Demo.timer(), Demo.media())
                4 -> hv.bind(Demo.call())
                else -> hv.bind(Demo.charge(Demo.batteryLevel(this@MainActivity)))
            }
            heroIdx++
            h.postDelayed(this, 2600)
        }
    }

    private fun closeWelcome() {
        h.removeCallbacks(heroTick)
        welcome?.let { frame.removeView(it) }
        welcome = null
        hero = null
        prefs.edit().putBoolean("welcomed", true).apply()
        updateStatus()
        if (pages[0] != null) rebuild(0)
    }

    private fun showWelcome() {
        val pal = ui.pal
        h.removeCallbacks(heroTick)
        welcome?.let { frame.removeView(it) }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, ui.dp(24))
        }
        val heroBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setShape(GradientDrawable.RECTANGLE)
                setOrientation(GradientDrawable.Orientation.TL_BR)
                setColors(intArrayOf(0xFF2B3A67.toInt(), 0xFF7B4B94.toInt(), 0xFFE0705A.toInt()))
                setCornerRadius(24f * ui.d)
            }
        }
        heroBox.addView(View(this).apply { background = ui.rounded(0xFF050505.toInt(), 7f) },
            FrameLayout.LayoutParams(ui.dp(13), ui.dp(13), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(14) })
        val hv = IslandView(this)
        hv.sizeCb = { w, hh ->
            val l = hv.layoutParams
            if (l != null) {
                l.width = w
                l.height = hh
                hv.layoutParams = l
            }
        }
        hv.onToggle = { hv.setExpanded(it) }
        hero = hv
        heroBox.addView(hv, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(10) })
        col.addView(heroBox, ui.lp(MATCH, ui.dp(190)).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
            topMargin = ui.dp(20)
        })
        heroBox.post {
            hv.widthLimit = heroBox.width
            h.post(heroTick)
        }

        col.addView(ui.text("Welcome to Dynamic Island", 26f, pal.text, true).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(20), ui.dp(22), ui.dp(20), 0)
        })
        col.addView(ui.text("Notifications, music, calls and timers, in a live island at the top of your screen. Three quick steps:", 14f, pal.sub).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(28), ui.dp(8), ui.dp(28), ui.dp(8))
        })

        val c = ui.card(col)
        ui.linkRow(c, Ic.BELL, 0xFFFF453A.toInt(), "1. Notification access", "Required",
            if (hasNotifAccess()) "Done" else "Allow", if (hasNotifAccess()) pal.good else pal.accent) { openNotifAccess() }
        ui.linkRow(c, Ic.PIN, 0xFF5E5CE6.toInt(), "2. Show above everything", "Recommended: covers the status bar",
            if (hasA11y()) "Done" else "Allow", if (hasA11y()) pal.good else pal.accent) { openA11yWithDisclosure() }
        ui.linkRow(c, Ic.GRID, 0xFF0A84FF.toInt(), "3. Display over other apps", "Only if you skip step 2",
            if (hasOverlay()) "Done" else "Allow", if (hasOverlay()) pal.good else pal.accent) { openOverlay() }
        ui.linkRow(c, Ic.BOLT, 0xFF30D158.toInt(), "Battery (optional)", "Keeps the island running", null) { openBattery() }

        col.addView(ui.button("Done") { closeWelcome() }, ui.lp(MATCH, WRAP).apply {
            leftMargin = ui.dp(16)
            rightMargin = ui.dp(16)
            topMargin = ui.dp(16)
        })
        col.addView(ui.text("Skip for now", 14f, pal.sub, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(14), 0, ui.dp(6))
            setOnClickListener { closeWelcome() }
        })
        col.addView(ui.text("Everything stays on your phone. The internet is used only for weather, if you turn it on.", 12f, pal.sub).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(20), ui.dp(6), ui.dp(20), 0)
        })

        val sv = ScrollView(this).apply {
            setBackgroundColor(pal.bg)
            isVerticalScrollBarEnabled = false
            isClickable = true
            addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        welcome = sv
        frame.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
    }
}
