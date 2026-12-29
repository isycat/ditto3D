@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

actual fun formatFixed(value: Float, decimals: Int): String = js("value.toFixed(decimals)")

private const val NANOS_PER_MILLISECOND = 1_000_000

private fun performanceMillis(): Double = js("performance.now()")
internal actual fun motionTimeNanos(): Long = (performanceMillis() * NANOS_PER_MILLISECOND).toLong()
internal actual fun platformWindowFocused(): Boolean = js("document.hasFocus()")
internal actual fun Modifier.hideBrushPointer(): Modifier = pointerHoverIcon(noCursor)

private val noCursor = PointerIcon("none")

internal actual fun PointerEvent.systemPen(): StylusReading? {
    val event = (nativeEvent as? JsAny)?.unsafeCast<PagePointerEvent>() ?: return null
    if (event.isPen != true) return null
    val erases = event.button == ERASER_BUTTON || (event.buttons and ERASER_HELD) != 0
    return StylusReading(event.pressure.toFloat().coerceIn(0f, 1f), isStylus = true, isEraser = erases)
}

/**
 * Browsers hand on one move per frame and keep the reports it was merged from, a pen's few hundred a second among them,
 * in the event. The last of them is the event itself.
 */
internal actual fun PointerEvent.passedPoints(at: Offset): List<PenPoint> {
    val event = (nativeEvent as? JsAny)?.unsafeCast<PagePointerEvent>() ?: return emptyList()
    val reports = mergedReports(event)
    val scale = devicePixelRatio()
    return List((reports.length - 1).coerceAtLeast(0)) { i ->
        val report = checkNotNull(reports[i])
        PenPoint(
            x = at.x + ((report.clientX - event.clientX) * scale).toFloat(),
            y = at.y + ((report.clientY - event.clientY) * scale).toFloat(),
            pressure = if (event.isPen == true) report.pressure.toFloat().coerceIn(0f, 1f) else 1f,
        )
    }
}

@JsFun("(event) => event.type === 'pointermove' && event.getCoalescedEvents ? event.getCoalescedEvents() : []")
private external fun mergedReports(event: PagePointerEvent): JsArray<PagePointerEvent>

private fun devicePixelRatio(): Double = js("window.devicePixelRatio")

/** The page's pointer event, with the `isPen` that penAsMouse (ditto3d-web) sets on it. */
private external interface PagePointerEvent : JsAny {
    val isPen: Boolean?
    val pressure: Double
    val clientX: Double
    val clientY: Double
    val button: Int
    val buttons: Int
}

private const val ERASER_BUTTON = 5
private const val ERASER_HELD = 32
