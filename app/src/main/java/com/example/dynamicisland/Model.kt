package com.example.dynamicisland

import android.graphics.Bitmap

enum class Kind { CALL, TIMER, MEDIA, NOTIF, CHARGE }

enum class Glyph { NONE, PREV, PLAY, PAUSE, NEXT }

/** A button on the expanded island. Either a text label or a drawn glyph. */
class Btn(
    val label: String = "",
    val glyph: Glyph = Glyph.NONE,
    val color: Int = 0xFF2C2C2E.toInt(),
    val onClick: () -> Unit
)

/** Everything the island needs to draw one piece of content. */
class Item(
    val kind: Kind,
    var title: String,
    var subtitle: String = "",
    val key: String = "",
    var compact: String? = null,
    val icon: Bitmap? = null,
    val buttons: List<Btn> = emptyList(),
    var progress: Float = -1f,
    val progressFn: (() -> Float)? = null,
    val playing: Boolean = false,
    var autoExpand: Boolean = false,
    val onOpen: (() -> Unit)? = null
)
