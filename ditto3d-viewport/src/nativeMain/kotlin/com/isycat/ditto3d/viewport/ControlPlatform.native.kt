package com.isycat.ditto3d.viewport

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.TimeSource

actual val verticalResizeCursor: PointerIcon = PointerIcon.Hand

actual val horizontalResizeCursor: PointerIcon = PointerIcon.Hand

private val clockOrigin = TimeSource.Monotonic.markNow()

actual fun formatFixed(value: Float, decimals: Int): String {
    if (!value.isFinite()) return value.toString()
    val places = decimals.coerceIn(0, MAX_DECIMALS)
    val factor = TEN.pow(places)
    val scaled = (abs(value.toDouble()) * factor).roundToLong()
    val sign = if (value < 0f && scaled > 0L) "-" else ""
    if (places == 0) return "$sign$scaled"
    val divisor = factor.toLong()
    val whole = scaled / divisor
    val frac = (scaled % divisor).toString().padStart(places, '0')
    return "$sign$whole.$frac"
}

internal actual fun motionTimeNanos(): Long = clockOrigin.elapsedNow().inWholeNanoseconds

internal actual fun platformWindowFocused(): Boolean = true

internal actual fun Modifier.hideBrushPointer(): Modifier = this

internal actual fun PointerEvent.browserPen(): StylusReading? = null

private const val MAX_DECIMALS = 6
private const val TEN = 10.0
