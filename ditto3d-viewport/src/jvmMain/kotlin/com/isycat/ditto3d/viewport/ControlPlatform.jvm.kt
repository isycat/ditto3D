package com.isycat.ditto3d.viewport

import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.Cursor
import java.util.Locale

actual val verticalResizeCursor = PointerIcon(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR))

actual val horizontalResizeCursor = PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR))

actual fun formatFixed(value: Float, decimals: Int): String = "%.${decimals}f".format(Locale.US, value)

internal actual fun motionTimeNanos(): Long = System.nanoTime()
internal actual fun platformWindowFocused(): Boolean = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null
internal actual fun PointerEvent.browserPen(): StylusReading? = null
