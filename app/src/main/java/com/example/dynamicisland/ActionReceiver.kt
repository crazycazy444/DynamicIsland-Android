package com.example.dynamicisland

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the few alarms the app sets (timer end, focus start/end, hourly rain check) and hands them to the service. */
class ActionReceiver : BroadcastReceiver() {

    companion object {
        const val TIMER = "com.example.dynamicisland.TIMER"
        const val FOCUS = "com.example.dynamicisland.FOCUS"
        const val WEATHER = "com.example.dynamicisland.WEATHER"

        private fun pi(ctx: Context, action: String): PendingIntent {
            val i = Intent(ctx, ActionReceiver::class.java).setAction(action)
            return PendingIntent.getBroadcast(ctx, action.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** One-shot alarm. Not exact (that needs a special permission), so deep sleep may delay it a little. */
        fun at(ctx: Context, action: String, wallMs: Long) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wallMs, pi(ctx, action))
            } catch (e: Exception) {
            }
        }

        /** Battery-friendly repeating alarm that Android may batch with others. */
        fun hourly(ctx: Context, action: String) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            try {
                am.setInexactRepeating(
                    AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR,
                    AlarmManager.INTERVAL_HOUR, pi(ctx, action)
                )
            } catch (e: Exception) {
            }
        }

        fun cancel(ctx: Context, action: String) {
            try {
                ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, action))
            } catch (e: Exception) {
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        IslandService.instance?.onAlarm(intent.action ?: return)
    }
}
