package com.example.dynamicisland

import android.graphics.Bitmap

enum class Kind { IDLE, CALL, ALARM, TIMER, MEDIA, NOTIF, CHARGE, LIVE, VOLUME }

enum class Glyph { NONE, PREV, PLAY, PAUSE, NEXT }

/** One entry in the in-memory notification history shown in the app. */
class Hist(
    val time: Long,
    val app: String,
    val pkg: String,
    val title: String,
    val text: String,
    val open: (() -> Unit)?
)

/** A button on the expanded island. color == 0 means "use the theme's button colour". */
class Btn(
    val label: String = "",
    val glyph: Glyph = Glyph.NONE,
    val color: Int = 0,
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
    val onOpen: (() -> Unit)? = null
)
