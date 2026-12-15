package com.example.dynamicisland

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ResolveInfo
import android.nfc.NfcAdapter
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The Modules tab: every optional feature with its own on/off switch and settings. [refresh] rebuilds this tab. */
class ModulesPage(
    private val act: Activity,
    private val ui: Ui,
    private val prefs: SharedPreferences,
    private val refresh: () -> Unit
) {
    private val pal get() = ui.pal
    private fun svc(): IslandService? = IslandService.instance

    private fun needSvc(): IslandService? {
        val s = svc()
        if (s == null) Toast.makeText(act, "Turn on notification access first", Toast.LENGTH_SHORT).show()
        return s
    }

    private fun input(title: String, cur: String, numeric: Boolean, onOk: (String) -> Unit) {
        val et = EditText(act).apply {
            setText(cur)
            setSingleLine()
            setTextColor(pal.text)
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val wrap = FrameLayout(act).apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
            addView(et)
        }
        ui.dialog().setTitle(title).setView(wrap)
            .setPositiveButton("Save") { _, _ -> onOk(et.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun appLabel(pkg: String): String = try {
        act.packageManager.getApplicationLabel(act.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    /** One card on its own, so the Settings sections can reuse the same controls as the Modules tab. */
    fun section(name: String, p: LinearLayout) {
        when (name) {
            "timers" -> timers(p)
            "battery" -> battery(p)
            "weather" -> weather(p)
            "clipboard" -> clipboard(p)
            "focus" -> focus(p)
            "voice" -> voice(p)
            "edge" -> edge(p)
            "payments" -> payments(p)
            "activities" -> activities(p)
            "launcher" -> launcher(p)
        }
    }

    fun build(p: LinearLayout) {
        timers(p)
        battery(p)
        weather(p)
        clipboard(p)
        focus(p)
        voice(p)
        edge(p)
        payments(p)
        activities(p)
        launcher(p)
    }

    // ---- timers and stopwatch -----------------------------------------------------------

    private fun timers(p: LinearLayout) {
        val c = ui.card(p, "Timers and stopwatch")
        val s = svc()
        if (s == null) {
            ui.note(c, "Turn on notification access (Home tab) to use timers.")
            return
        }
        val now = System.currentTimeMillis()
        for (e in s.timers.timers) {
            val left = Parse.fmtDuration(e.remaining(now), true)
            val running = e.state == TimerManager.State.RUNNING
            ui.linkRow(c, Ic.TIMER, 0xFFFF9F0A.toInt(), e.label.ifBlank { "Timer" }, if (running) "Running" else "Paused", left) {
                ui.dialog().setTitle(e.label.ifBlank { "Timer" } + " · $left")
                    .setItems(arrayOf(if (running) "Pause" else "Resume", "Add 1 minute", "Cancel timer")) { _, which ->
                        when (which) {
                            0 -> if (running) s.timerPause(e.id) else s.timerResume(e.id)
                            1 -> s.timerAdd(e.id, 60_000L)
                            else -> s.timerRemove(e.id)
                        }
                        refresh()
                    }.show()
            }
        }
        ui.linkRow(c, Ic.PLUS, 0xFF30D158.toInt(), "New timer", "Several can run at once") { newTimerDialog(s) }

        val sw = s.timers
        ui.linkRow(
            c, Ic.CLOCK, 0xFF5E5CE6.toInt(), "Stopwatch",
            if (sw.laps.isEmpty()) "With laps" else "${sw.laps.size} laps",
            Parse.fmtDuration(sw.swElapsed(), false)
        ) { stopwatchDialog(s) }
        ui.switchRow(c, Ic.VOLUME, 0xFF64D2FF.toInt(), "Sound when a timer ends", null, "tsnd", false)
        ui.switchRow(c, Ic.PHONE, 0xFF8E8E93.toInt(), "Vibrate when a timer ends", null, "tvib", true)
        ui.note(c, "Timers keep exact time while the phone sleeps. Android may delay the end alert by a minute or two in deep sleep.")
    }

    private fun newTimerDialog(s: IslandService) {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
        }
        val label = EditText(act).apply {
            hint = "Label (optional)"
            setSingleLine()
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
        }
        val mins = EditText(act).apply {
            hint = "Minutes"
            setText("10")
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
        }
        col.addView(label)
        col.addView(mins)
        ui.dialog().setTitle("New timer").setView(col)
            .setPositiveButton("Start") { _, _ ->
                val m = mins.text.toString().toLongOrNull() ?: 0L
                if (m > 0) {
                    s.startTimer(m * 60_000L, label.text.toString().trim())
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun stopwatchDialog(s: IslandService) {
        val sw = s.timers
        val laps = sw.laps.mapIndexed { k, l -> "Lap ${k + 1}   ${Parse.fmtDuration(l, false)}" }.reversed()
        val msg = Parse.fmtDuration(sw.swElapsed(), false) + if (laps.isEmpty()) "" else "\n\n" + laps.take(12).joinToString("\n")
        ui.dialog().setTitle("Stopwatch").setMessage(msg)
            .setPositiveButton(if (sw.swRunning) "Pause" else "Start") { _, _ ->
                s.swToggle()
                refresh()
            }
            .setNeutralButton("Lap") { _, _ ->
                s.swLap()
                refresh()
            }
            .setNegativeButton("Reset") { _, _ ->
                s.swReset()
                refresh()
            }.show()
    }

    // ---- battery ------------------------------------------------------------------------

    private fun battery(p: LinearLayout) {
        val c = ui.card(p, "Battery and charging")
        val b = BatteryMonitor.read(act)
        ui.linkRow(c, Ic.BOLT, 0xFF30D158.toInt(), "${b.level}%" + if (b.charging) " · charging" else "", b.detail().ifBlank { "Unplugged" }) {}
        ui.switchRow(c, Ic.BOLT, 0xFFFF9F0A.toInt(), "Charging and battery alerts", "Plugged in, fully charged, low battery", "fch", true)
        ui.choiceRow(c, "Charging style", listOf("Green", "Blue", "By level", "Theme"), "chg", 0)
        ui.note(c, "The time to full is Android's own estimate. If Android cannot give a reliable figure, nothing is shown.")
    }

    // ---- weather ------------------------------------------------------------------------

    private fun weather(p: LinearLayout) {
        val c = ui.card(p, "Weather")
        ui.switchRow(c, Ic.CLOUD, 0xFF64A0FF.toInt(), "Weather island", "Off until you set a place", "w_on", false) { refresh() }
        if (prefs.getBoolean("w_on", false)) {
            ui.linkRow(c, Ic.PIN, 0xFF0A84FF.toInt(), "Place name", null, prefs.getString("w_name", "")?.ifBlank { "Not set" }) {
                input("Place name", prefs.getString("w_name", "") ?: "", false) { prefs.edit().putString("w_name", it).apply(); refresh() }
            }
            ui.linkRow(c, Ic.PIN, 0xFF0A84FF.toInt(), "Latitude", "For example -1.2921", prefs.getString("w_lat", "")?.ifBlank { "Not set" }) {
                input("Latitude (-90 to 90)", prefs.getString("w_lat", "") ?: "", true) { prefs.edit().putString("w_lat", it).apply(); refresh() }
            }
            ui.linkRow(c, Ic.PIN, 0xFF0A84FF.toInt(), "Longitude", "For example 36.8219", prefs.getString("w_lon", "")?.ifBlank { "Not set" }) {
                input("Longitude (-180 to 180)", prefs.getString("w_lon", "") ?: "", true) { prefs.edit().putString("w_lon", it).apply(); refresh() }
            }
            ui.choiceRow(c, "Temperature", listOf("°C", "°F"), "w_unit", 0)
            ui.switchRow(c, Ic.CLOUD, 0xFF5E5CE6.toInt(), "Rain alerts", "Checks once an hour (battery friendly)", "w_rain", false)
            ui.linkRow(c, Ic.REFRESH, 0xFF30D158.toInt(), "Show weather now", null) { needSvc()?.showWeather() }
        }
        ui.note(c, "Provider: Open-Meteo (open-meteo.com), free and without an account or key. When on, the app sends only the " +
                "coordinates you type, and only when you open the weather or when rain alerts are on. If nothing is set up, the island " +
                "says weather is unavailable and never shows made-up weather.")
    }

    // ---- clipboard ----------------------------------------------------------------------

    private fun clipboard(p: LinearLayout) {
        val c = ui.card(p, "Clipboard")
        ui.switchRow(c, Ic.CLIP, 0xFF8E8E93.toInt(), "Clipboard island", "Off until you turn it on", "clip_on", false) { refresh() }
        if (prefs.getBoolean("clip_on", false)) {
            ui.sliderRow(c, "Items to remember", "clip_keep", 0, 50, "", 10)
            ui.linkRow(c, Ic.COPY, 0xFF5E5CE6.toInt(), "Capture clipboard now", "Reads it once, while this app is open") {
                needSvc()?.captureClipboard()
            }
            val n = svc()?.clipHistory()?.size ?: 0
            ui.linkRow(c, Ic.CLIP, 0xFF0A84FF.toInt(), "Clipboard history", "Kept in memory only", "$n") { clipHistoryDialog() }
        }
        ui.note(c, "Android only lets an app hear about copies while it is in front, so for background copies use \"Capture clipboard now\". " +
                "Passwords, PINs, one-time codes and card numbers are never shown or kept. Nothing is uploaded.")
    }

    private fun clipHistoryDialog() {
        val s = svc()
        val list = s?.clipHistory().orEmpty()
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
        }
        if (list.isEmpty()) col.addView(ui.text("Nothing yet.", 14f, pal.sub))
        var dlg: AlertDialog? = null
        for (e in list) {
            col.addView(ui.text(e.text.replace(Regex("\\s+"), " ").take(120), 14f, pal.text).apply {
                setPadding(0, ui.dp(8), 0, ui.dp(8))
                setOnClickListener {
                    val cm = act.getSystemService(android.content.ClipboardManager::class.java)
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("text", e.text))
                    Toast.makeText(act, "Copied", Toast.LENGTH_SHORT).show()
                    dlg?.dismiss()
                }
            })
        }
        dlg = ui.dialog().setTitle("Clipboard history (tap to copy)")
            .setView(ScrollView(act).apply { addView(col) })
            .setPositiveButton("Close", null)
            .setNegativeButton("Clear") { _, _ ->
                s?.clearClipHistory()
                refresh()
            }.show()
    }

    // ---- focus --------------------------------------------------------------------------

    private fun focus(p: LinearLayout) {
        val c = ui.card(p, "Focus mode")
        val prof = prefs.getInt("f_prof", 0).coerceIn(0, FocusManager.NAMES.size - 1)
        ui.segmented(c, FocusManager.NAMES, prof) {
            prefs.edit().putInt("f_prof", it).remove("f_min").apply()
            refresh()
        }
        ui.sliderRow(c, "Session length", "f_min", 5, 480, " min", FocusManager.DEFAULT_MIN[prof])
        val active = FocusManager(prefs).active()
        ui.linkRow(
            c, Ic.FOCUS, 0xFF5E5CE6.toInt(), if (active) "End focus" else "Start focus now",
            if (FocusManager.BLOCK_ALL[prof]) "Pauses all notifications in the island" else "Only allowed apps get through"
        ) {
            val s = needSvc()
            if (s != null) {
                if (active) s.focusStop() else s.focusStart(prefs.getInt("f_min", FocusManager.DEFAULT_MIN[prof]), prof)
                refresh()
            }
        }
        ui.linkRow(c, Ic.GRID, 0xFF0A84FF.toInt(), "Allowed apps", "Priority apps that still appear", "${(prefs.getStringSet("f_allow", emptySet()) ?: emptySet()).size}") {
            val page = AppsPage(act, ui, prefs, "f_allow", false, "These apps can still show notifications during a focus session.", "Select all", "Clear all").build()
            ui.dialog().setTitle("Allowed apps")
                .setView(FrameLayout(act).apply { addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(420))) })
                .setPositiveButton("Done") { _, _ -> refresh() }.show()
        }
        ui.switchRow(c, Ic.CLOCK, 0xFF8E8E93.toInt(), "Daily schedule", "Starts a session by itself", "f_sched", false) { refresh() }
        if (prefs.getBoolean("f_sched", false)) {
            ui.linkRow(c, Ic.CLOCK, 0xFF8E8E93.toInt(), "Starts at", null, Parse.fmtMinuteOfDay(prefs.getInt("f_ss", 9 * 60))) {
                val cur = prefs.getInt("f_ss", 9 * 60)
                android.app.TimePickerDialog(act, { _, hh, mm ->
                    prefs.edit().putInt("f_ss", hh * 60 + mm).apply()
                    refresh()
                }, cur / 60, cur % 60, true).show()
            }
            ui.sliderRow(c, "Scheduled length", "f_sl", 15, 600, " min", 60)
        }
        ui.note(c, "Focus only works inside the island. It never changes the system Do Not Disturb setting. Calls and alarms always show.")
    }

    // ---- voice --------------------------------------------------------------------------

    private fun voice(p: LinearLayout) {
        val c = ui.card(p, "Voice assistant")
        ui.switchRow(c, Ic.MIC, 0xFFFF9F0A.toInt(), "Mic button on the island", "Shown on the opened idle island", "mVoice", true)
        ui.linkRow(c, Ic.MIC, 0xFF30D158.toInt(), "Try a voice command", "Opens Android's speech window") {
            try {
                act.startActivity(Intent(act, VoiceActivity::class.java))
            } catch (e: Exception) {
            }
        }
        val notes = Notes.list(prefs)
        ui.linkRow(c, Ic.COPY, 0xFF5E5CE6.toInt(), "Voice notes", null, "${notes.size}") {
            ui.dialog().setTitle("Voice notes")
                .setMessage(if (notes.isEmpty()) "No notes yet. Say: note buy milk" else notes.joinToString("\n\n"))
                .setPositiveButton("Close", null)
                .setNegativeButton("Clear") { _, _ ->
                    Notes.clear(prefs)
                    refresh()
                }.show()
        }
        ui.note(c, "Try: \"start a 10 minute timer\", \"open Spotify\", \"show my battery\", \"start stopwatch\", \"activate focus mode\", " +
                "\"note buy milk\", \"remind me to call Sam in 20 minutes\". The microphone listens once, in Android's own visible window, never " +
                "in the background. This app records nothing and has no microphone permission.")
    }

    // ---- edge lighting ------------------------------------------------------------------

    private fun edge(p: LinearLayout) {
        val c = ui.card(p, "Edge lighting")
        ui.switchRow(c, Ic.SUN, 0xFFFF375F.toInt(), "Edge lighting", "A glowing frame around the screen", "edge_on", false) { refresh() }
        if (prefs.getBoolean("edge_on", false)) {
            ui.switchRow(c, Ic.BELL, 0xFF0A84FF.toInt(), "On notifications", null, "edge_n", true)
            ui.switchRow(c, Ic.BOLT, 0xFF30D158.toInt(), "While charging starts or finishes", null, "edge_ch", true)
            ui.choiceRow(c, "Style", listOf("Pulse", "Sweep"), "edge_st", 0)
            ui.choiceRow(c, "Speed", listOf("Slow", "Normal", "Fast"), "edge_sp", 1)
            ui.sliderRow(c, "Duration", "edge_dur", 1, 10, " s", 3)
            ui.colorRow(c, "Colour", "edge_c", 0, "Auto") { refresh() }
            ui.linkRow(c, Ic.REFRESH, 0xFF30D158.toInt(), "Preview", null) { needSvc()?.edgePreview() }
        }
        ui.note(c, "Drawn only while it is lit, then removed, so it costs no battery the rest of the time.")
    }

    // ---- payments, navigation, recording ------------------------------------------------

    private fun nfcState(): Pair<String, Int> {
        val a = try {
            NfcAdapter.getDefaultAdapter(act)
        } catch (e: Exception) {
            null
        }
        return when {
            a == null -> Pair("Not available", pal.sub)
            a.isEnabled -> Pair("On", pal.good)
            else -> Pair("Off", pal.warn)
        }
    }

    private fun payments(p: LinearLayout) {
        val c = ui.card(p, "Payments and NFC")
        ui.switchRow(c, Ic.WALLET, 0xFF30D158.toInt(), "Payment pop-ups", "M-Pesa and wallet notifications", "mPay", true)
        ui.switchRow(c, Ic.WALLET, 0xFF5E5CE6.toInt(), "NFC on and off alerts", "A short note when NFC is switched on or off", "mNfc", true)
        val (nfc, col) = nfcState()
        ui.linkRow(c, Ic.WALLET, 0xFF5E5CE6.toInt(), "NFC", "Tap to open NFC settings", nfc, col) {
            try {
                act.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
            } catch (e: Exception) {
            }
        }
        ui.note(c, "Read only from notifications you already receive, and only on this phone. The island never asks for or shows a PIN, " +
                "password or one-time code, never starts a payment, and only says \"Confirmed\" when the notification says so.")
    }

    private fun activities(p: LinearLayout) {
        val c = ui.card(p, "Navigation and screen recording")
        ui.switchRow(c, Ic.NAV, 0xFF30B0C7.toInt(), "Navigation", "Next turn, distance and arrival time", "mNav", true)
        ui.switchRow(c, Ic.REC, 0xFFFF453A.toInt(), "Screen recording indicator", "Shows the time while you record", "mRec", true)
        ui.note(c, "Both read the visible notification of your navigation or recorder app, so they work with any app that posts one. " +
                "This is not a direct Google Maps integration, and the island cannot start or hide a recording.")
    }

    // ---- launcher -----------------------------------------------------------------------

    private fun launcher(p: LinearLayout) {
        val c = ui.card(p, "App launcher")
        ui.switchRow(c, Ic.GRID, 0xFF0A84FF.toInt(), "Launcher button", "Shown on the opened idle island", "mLaunch", true)
        val n = AppLauncher.loadFavs(prefs).size
        ui.linkRow(c, Ic.STAR, 0xFFFFD60A.toInt(), "Favourite apps", "Order and categories", "$n") { favDialog() }
        ui.note(c, "Recent apps are apps you opened from the island or that came to the front, kept in memory only.")
    }

    private class AppRow(val label: String, val pkg: String) {
        override fun toString(): String = label
    }

    private fun favDialog() {
        val favs = AppLauncher.loadFavs(prefs)
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0)
        }
        var dlg: AlertDialog? = null

        fun redraw() {
            col.removeAllViews()
            if (favs.isEmpty()) col.addView(ui.text("No favourites yet.", 14f, pal.sub))
            favs.forEachIndexed { k, f ->
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, ui.dp(6), 0, ui.dp(6))
                }
                row.addView(ImageView(act).apply { setImageBitmap(AppLauncher.iconFor(act, f.pkg)) }, ui.lp(ui.dp(34), ui.dp(34)))
                row.addView(ui.text(appLabel(f.pkg), 14f, pal.text).apply {
                    maxLines = 1
                    setPadding(ui.dp(10), 0, 0, 0)
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(ui.text(f.cat, 12f, pal.accent, true).apply {
                    setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6))
                    setOnClickListener {
                        f.cat = AppLauncher.CATEGORIES[(AppLauncher.CATEGORIES.indexOf(f.cat) + 1) % AppLauncher.CATEGORIES.size]
                        AppLauncher.saveFavs(prefs, favs)
                        redraw()
                    }
                })
                fun small(icon: Int, onClick: () -> Unit) {
                    row.addView(IconView(act, icon, pal.sub).apply { setOnClickListener { onClick() } }, ui.lp(ui.dp(30), ui.dp(30)))
                }
                small(Ic.UP) {
                    if (k > 0) {
                        favs.add(k - 1, favs.removeAt(k))
                        AppLauncher.saveFavs(prefs, favs)
                        redraw()
                    }
                }
                small(Ic.DOWN) {
                    if (k < favs.size - 1) {
                        favs.add(k + 1, favs.removeAt(k))
                        AppLauncher.saveFavs(prefs, favs)
                        redraw()
                    }
                }
                small(Ic.CLOSE) {
                    favs.removeAt(k)
                    AppLauncher.saveFavs(prefs, favs)
                    redraw()
                }
                col.addView(row)
            }
        }
        redraw()

        dlg = ui.dialog().setTitle("Favourite apps")
            .setView(ScrollView(act).apply { addView(col) })
            .setPositiveButton("Done") { _, _ -> refresh() }
            .setNeutralButton("Add app", null)
            .show()
        // Keep the dialog open when "Add app" is pressed.
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            pickApp(favs.map { it.pkg }.toSet()) { pkg ->
                favs.add(Fav(pkg, AppLauncher.CATEGORIES[0]))
                AppLauncher.saveFavs(prefs, favs)
                redraw()
            }
        }
    }

    private fun pickApp(exclude: Set<String>, onPick: (String) -> Unit) {
        val pm = act.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val rows: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
        val items = rows.map { AppRow(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }
            .filter { it.pkg !in exclude && it.pkg != act.packageName }
            .sortedBy { it.label.lowercase() }
        val adapter = ArrayAdapter(act, android.R.layout.simple_list_item_1, items)
        val search = EditText(act).apply {
            hint = "Search apps"
            setSingleLine()
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    adapter.filter.filter(s)
                }

                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val list = ListView(act).apply { this.adapter = adapter }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0)
            addView(search)
            addView(list, ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(360)))
        }
        val d = ui.dialog().setTitle("Add an app").setView(col).setNegativeButton("Cancel", null).show()
        list.setOnItemClickListener { _, _, position, _ ->
            val row = adapter.getItem(position)
            if (row != null) onPick(row.pkg)
            d.dismiss()
        }
    }
}
