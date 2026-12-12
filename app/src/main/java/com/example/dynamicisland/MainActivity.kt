package com.example.dynamicisland

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Tiny setup screen, built in code so there are no layout files or libraries to load. */
class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (32 * d).toInt(), pad, pad)
        }

        fun label(text: String, size: Float, bold: Boolean = false): TextView =
            TextView(this).apply {
                setText(text)
                textSize = size
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
                col.addView(this)
            }

        fun button(text: String, parent: LinearLayout = col, onClick: () -> Unit): Button =
            Button(this).apply {
                setText(text)
                isAllCaps = false
                setOnClickListener { onClick() }
                parent.addView(this)
            }

        label("Dynamic Island", 26f, true)
        label("Media, calls, timers, notifications and charging in a small pill at the top of the screen.", 14f)
        status = label("", 14f)

        label("Setup", 18f, true)
        button("1 · Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button("2 · Allow notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button("3 · App info (Battery → Unrestricted)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        label("Try it", 18f, true)
        button("Show test island") {
            val s = IslandService.instance
            if (s == null) toast("Finish steps 1 and 2 first") else s.demo()
        }

        val timers = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(timers)
        for (min in intArrayOf(1, 5, 10)) {
            val b = button("$min min timer", timers) {
                val s = IslandService.instance
                if (s == null) toast("Finish steps 1 and 2 first") else s.startTimer(min * 60_000L)
            }
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        label("Distance from top edge", 18f, true)
        val prefs = getSharedPreferences(IslandService.PREFS, MODE_PRIVATE)
        col.addView(SeekBar(this).apply {
            max = 40
            progress = prefs.getInt(IslandService.KEY_Y, 6)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs.edit().putInt(IslandService.KEY_Y, value).apply()
                    IslandService.instance?.applyOffset()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    IslandService.instance?.demo()
                }
            })
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        val overlay = Settings.canDrawOverlays(this)
        val listener = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        val running = IslandService.instance != null
        status.text = "Overlay permission: ${mark(overlay)}\n" +
                "Notification access: ${mark(listener)}\n" +
                "Island running: ${mark(running)}"
    }

    private fun mark(ok: Boolean) = if (ok) "✓" else "✗"

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
