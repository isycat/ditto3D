@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon

actual val verticalResizeCursor = PointerIcon.Hand

actual val horizontalResizeCursor = PointerIcon.Hand

actual fun formatFixed(value: Float, decimals: Int): String = js("value.toFixed(decimals)")

private const val NANOS_PER_MILLISECOND = 1_000_000

private fun performanceMillis(): Double = js("performance.now()")
internal actual fun motionTimeNanos(): Long = (performanceMillis() * NANOS_PER_MILLISECOND).toLong()
internal actual fun platformWindowFocused(): Boolean = js("document.hasFocus()")
internal actual fun androidx.compose.ui.Modifier.hideBrushPointer(): androidx.compose.ui.Modifier = this

internal actual fun PointerEvent.browserPen(): StylusReading? {
    val event = (nativeEvent as? JsAny)?.unsafeCast<PagePointerEvent>() ?: return null
    if (event.isPen != true) return null
    val erases = event.button == ERASER_BUTTON || (event.buttons and ERASER_HELD) != 0
    return StylusReading(event.pressure.toFloat().coerceIn(0f, 1f), isStylus = true, isEraser = erases)
}

/** The page's pointer event, with the `isPen` that penAsMouse (ditto3d-web) sets on it. */
private external interface PagePointerEvent : JsAny {
    val isPen: Boolean?
    val pressure: Double
    val button: Int
    val buttons: Int
}

private const val ERASER_BUTTON = 5
private const val ERASER_HELD = 32
