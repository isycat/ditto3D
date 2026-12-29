package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent

expect fun formatFixed(value: Float, decimals: Int): String

internal expect fun motionTimeNanos(): Long
internal expect fun platformWindowFocused(): Boolean
internal expect fun androidx.compose.ui.Modifier.hideBrushPointer(): androidx.compose.ui.Modifier

/** The pen behind a pointer event that Compose hands on as a mouse's, as it does in browsers and native windows; null for anything else. */
internal expect fun PointerEvent.systemPen(): StylusReading?

/** Where the pointer was between the last event and this one [at] a position, where a browser merged those reports into it. */
internal expect fun PointerEvent.passedPoints(at: Offset): List<PenPoint>

internal data class StylusReading(val pressure: Float, val isStylus: Boolean, val isEraser: Boolean)
