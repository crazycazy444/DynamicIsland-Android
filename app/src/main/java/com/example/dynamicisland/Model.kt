package com.example.dynamicisland

import android.graphics.Bitmap

enum class Kind {
    IDLE, CALL, ALARM, TIMER, MEDIA, NOTIF, CHARGE, LIVE, VOLUME,
    PAYMENT, RECORDING, WEATHER, CLIPBOARD, FOCUS, LAUNCHER, NAV, VOICE
}

enum class Glyph { NONE, PREV, PLAY, PAUSE, NEXT }

/** What a gesture can be set to do (Behavior > Gestures). The numbers are stored in preferences. */
object Act {
    const val NONE = 0
    const val TOGGLE = 1
    const val OPEN_APP = 2
    const val DISMISS = 3
    const val NEXT = 4
    const val PREV = 5
    const val SHADE = 6
    const val SETTINGS = 7
    const val COLLAPSE = 8
    const val VOICE = 9
    const val TORCH = 10
    const val SCREENSHOT = 11
    const val LAUNCHER = 12
    const val WEATHER = 13
    const val MOVE = 14

    val NAMES = listOf(
        "Nothing", "Open / close island", "Open the app", "Dismiss", "Next activity", "Previous activity",
        "Notification panel", "Island settings", "Collapse, then dismiss", "Voice command", "Flashlight",
        "Screenshot", "App launcher", "Weather", "Move the island"
    )
}

/** Gesture ids, in the order they are stored in Style.gestures. */
object G {
    const val TAP = 0
    const val DOUBLE = 1
    const val LONG = 2
    const val LEFT = 3
    const val RIGHT = 4
    const val UP = 5
    const val DOWN = 6
    val KEYS = listOf("gt", "gd", "gl", "gL", "gR", "gU", "gD")
    val DEFAULTS = listOf(Act.TOGGLE, Act.NONE, Act.SETTINGS, Act.NEXT, Act.PREV, Act.COLLAPSE, Act.SHADE)
    val NAMES = listOf("Single tap", "Double tap", "Long press", "Swipe left", "Swipe right", "Swipe up", "Swipe down")
}

/** One entry in the in-memory notification history shown in the app. */
class Hist(
    val time: Long,
    val app: String,
    val pkg: String,
    val title: String,
    val text: String,
    val open: (() -> Unit)?
)

/**
 * A button on the expanded island. color == 0 means "use the theme's button colour".
 * If iconId >= 0 a vector icon is drawn; else if icon is set that bitmap is drawn; else glyph or label.
 */
class Btn(
    val label: String = "",
    val glyph: Glyph = Glyph.NONE,
    val color: Int = 0,
    val iconId: Int = -1,
    val icon: Bitmap? = null,
    val onClick: () -> Unit
)

/** Everything the island needs to draw one piece of content. */
class Item(
    val kind: Kind,
    var title: String,
    var subtitle: String = "",
    val key: String = "",
    val pkg: String = "",
    var compact: String? = null,
    val icon: Bitmap? = null,
    val buttons: List<Btn> = emptyList(),
    var progress: Float = -1f,
    val progressFn: (() -> Float)? = null,
    val playing: Boolean = false,
    var badge: Int = 0,
    var autoExpand: Boolean = false,
    val onOpen: (() -> Unit)? = null,
    /** Vector icon used when there is no bitmap. -1 = pick by kind. */
    val iconId: Int = -1,
    /** Accent for this item only. 0 = pick by kind / theme. */
    val accent: Int = 0,
    /** Extra effect while expanded: 0 none, 1 rain streaks. */
    val fx: Int = 0,
    /** Small line of detail text drawn under the subtitle (e.g. weather forecast days). */
    var detail: String = "",
    /** Track length for the position / duration text on music. 0 = not shown. */
    val durationMs: Long = 0L
)
