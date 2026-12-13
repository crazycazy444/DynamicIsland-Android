package com.example.dynamicisland

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Small dialog used for quick replies from the island. It sends the text via the notification's own reply action. */
class ReplyActivity : Activity() {

    companion object {
        const val EXTRA_ACTION = "action"
        const val EXTRA_WHO = "who"
    }

    @Suppress("DEPRECATION")
    private fun readAction(): Notification.Action? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_ACTION, Notification.Action::class.java)
        else intent.getParcelableExtra(EXTRA_ACTION)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = readAction()
        val inputs = action?.remoteInputs
        if (action == null || inputs == null || inputs.isEmpty()) {
            finish()
            return
        }
        val ri = inputs[0]
        val who = intent.getStringExtra(EXTRA_WHO).orEmpty()
        val d = resources.displayMetrics.density
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        col.addView(TextView(this).apply {
            text = if (who.isBlank()) "Reply" else "Reply to $who"
            textSize = 18f
        })
        val edit = EditText(this).apply {
            hint = ri.label ?: "Message"
            minLines = 1
            maxLines = 4
        }
        col.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(this).apply { gravity = Gravity.END }
        row.addView(Button(this).apply {
            text = "Cancel"
            setOnClickListener { finish() }
        })
        row.addView(Button(this).apply {
            text = "Send"
            setOnClickListener {
                val msg = edit.text.toString().trim()
                if (msg.isNotEmpty()) {
                    val fill = Intent()
                    val b = Bundle()
                    b.putCharSequence(ri.resultKey, msg)
                    RemoteInput.addResultsToIntent(inputs, fill, b)
                    try {
                        action.actionIntent.send(this@ReplyActivity, 0, fill)
                    } catch (e: PendingIntent.CanceledException) {
                    }
                }
                finish()
            }
        })
        col.addView(row)
        setContentView(col)
        edit.requestFocus()
    }
}
