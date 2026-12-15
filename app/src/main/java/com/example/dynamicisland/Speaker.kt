package com.example.dynamicisland

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Optional spoken replies to voice commands, using Android's built-in text-to-speech. It needs no permission and
 * sends nothing anywhere. The engine is created only when something is spoken and released shortly afterwards,
 * so it does not sit in memory.
 */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private val h = Handler(Looper.getMainLooper())
    private val release = Runnable { shutdown() }

    fun speak(ctx: Context, text: String) {
        if (text.isBlank()) return
        pending = text
        if (tts == null) {
            ready = false
            tts = TextToSpeech(ctx.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    try {
                        tts?.setLanguage(Locale.getDefault())
                    } catch (e: Exception) {
                    }
                    flush()
                } else {
                    shutdown()
                }
            }
        } else if (ready) {
            flush()
        }
        h.removeCallbacks(release)
        h.postDelayed(release, 15000L)
    }

    private fun flush() {
        val t = pending ?: return
        pending = null
        try {
            tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "di")
        } catch (e: Exception) {
        }
    }

    fun shutdown() {
        h.removeCallbacks(release)
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
        ready = false
        pending = null
    }
}
