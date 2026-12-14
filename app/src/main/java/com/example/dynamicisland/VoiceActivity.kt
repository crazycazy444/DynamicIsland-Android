package com.example.dynamicisland

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import org.json.JSONArray

/**
 * Voice commands. Pressing the mic opens Android's own speech-recognition window, so you always SEE when the
 * microphone is listening, and it listens once. This app never records audio itself and keeps no microphone
 * permission. The recognized text is handled on the phone (see Parse.parseVoice). Whether the speech service
 * processes audio on-device or online is decided by the phone's speech service; we ask it to prefer offline.
 */
class VoiceActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command, for example: start a 10 minute timer")
        try {
            startActivityForResult(i, 7)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No speech recognition is available on this phone", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK) {
            val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            val svc = IslandService.instance
            if (said != null && svc != null) svc.runVoice(said)
            else if (said != null) Toast.makeText(this, "Turn on notification access first", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}

/** Small list of notes taken by voice. Stored privately on the phone. */
object Notes {
    fun list(p: SharedPreferences): List<String> {
        return try {
            val a = JSONArray(p.getString("notes", "[]"))
            List(a.length()) { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(p: SharedPreferences, text: String) {
        val l = list(p).toMutableList()
        l.add(0, text)
        while (l.size > 30) l.removeAt(l.size - 1)
        p.edit().putString("notes", JSONArray(l).toString()).apply()
    }

    fun clear(p: SharedPreferences) {
        p.edit().remove("notes").apply()
    }
}
