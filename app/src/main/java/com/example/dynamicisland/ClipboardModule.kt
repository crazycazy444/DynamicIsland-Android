package com.example.dynamicisland

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences

class ClipEntry(val time: Long, val text: String)

/**
 * Optional clipboard island. It is OFF by default and only reads the clipboard in two situations:
 * when Android tells us it changed (Android 10+ only does this while this app has focus), and when you press
 * "Capture clipboard now" inside the app. It never runs in the background polling, never uploads anything,
 * and skips anything that looks like a password, PIN, one-time code or card number.
 * History is kept in memory only, limited to the number you choose.
 */
class ClipboardModule(
    private val ctx: Context,
    private val prefs: SharedPreferences,
    private val onClip: (Item) -> Unit
) {
    val history = ArrayList<ClipEntry>()
    private var cm: ClipboardManager? = null
    private var registered = false

    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture() }

    fun start() {
        if (registered) return
        cm = ctx.getSystemService(ClipboardManager::class.java)
        cm?.addPrimaryClipChangedListener(listener)
        registered = true
    }

    fun stop() {
        if (registered) cm?.removePrimaryClipChangedListener(listener)
        registered = false
    }

    fun clear() {
        history.clear()
    }

    private fun keep(): Int = prefs.getInt("clip_keep", 10).coerceIn(0, 50)

    /** Reads the current clip (if Android allows it) and shows it. */
    fun capture() {
        val manager = cm ?: ctx.getSystemService(ClipboardManager::class.java).also { cm = it }
        val clip: ClipData = try {
            manager.primaryClip
        } catch (e: Exception) {
            null
        } ?: return
        if (clip.itemCount == 0) return
        val desc = clip.description
        val sensitiveFlag = desc?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true

        if (desc != null && !desc.hasMimeType("text/*")) {
            val what = if (desc.hasMimeType("image/*")) "Image copied" else "Item copied"
            onClip(Item(Kind.CLIPBOARD, what, "Preview not shown", key = "clip", compact = what))
            return
        }
        val text = clip.getItemAt(0).coerceToText(ctx)?.toString().orEmpty()
        if (text.isBlank()) return
        if (sensitiveFlag || Parse.looksSensitive(text)) {
            onClip(Item(Kind.CLIPBOARD, "Copied", "Sensitive content hidden", key = "clip", compact = "Copied (hidden)"))
            return
        }
        if (keep() > 0 && history.firstOrNull()?.text != text) {
            history.add(0, ClipEntry(System.currentTimeMillis(), text))
            while (history.size > keep()) history.removeAt(history.size - 1)
        }
        val preview = text.replace(Regex("\\s+"), " ").trim()
        onClip(
            Item(
                Kind.CLIPBOARD, "Copied", preview.take(160), key = "clip",
                compact = "Copied · " + preview.take(60),
                buttons = listOf(
                    Btn("Copy again") { setClip(text) },
                    Btn("Clear history") { clear() }
                )
            )
        )
    }

    fun setClip(text: String) {
        try {
            (cm ?: ctx.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("text", text))
        } catch (e: Exception) {
        }
    }
}
