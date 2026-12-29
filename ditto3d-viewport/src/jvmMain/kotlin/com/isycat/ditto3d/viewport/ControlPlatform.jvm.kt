package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import java.util.Locale

actual fun formatFixed(value: Float, decimals: Int): String = "%.${decimals}f".format(Locale.US, value)

internal actual fun motionTimeNanos(): Long = System.nanoTime()
internal actual fun platformWindowFocused(): Boolean = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null
internal actual fun PointerEvent.systemPen(): StylusReading? = null
internal actual fun PointerEvent.passedPoints(at: Offset): List<PenPoint> = emptyList()
