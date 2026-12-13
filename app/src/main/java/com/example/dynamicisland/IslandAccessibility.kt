package com.example.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional helper. Its only jobs are:
 *  1. Own the overlay window, using the accessibility overlay layer. That layer sits above the status
 *     bar and heads-up notifications, so the island really covers what is under it.
 *  2. Report which app is in front, so "Hide island in these apps" works.
 *  3. Run the actions you tap: screenshot and "open notification shade".
 * It never reads screen content or typed text (canRetrieveWindowContent is false).
 */
class IslandAccessibility : AccessibilityService() {

    companion object {
        @Volatile
        var instance: IslandAccessibility? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        IslandService.instance?.rebuildWindow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        IslandService.instance?.onForeground(pkg)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        IslandService.instance?.rebuildWindow()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
