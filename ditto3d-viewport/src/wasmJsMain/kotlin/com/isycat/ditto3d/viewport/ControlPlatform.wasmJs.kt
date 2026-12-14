@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport

import androidx.compose.ui.input.pointer.PointerIcon

actual val verticalResizeCursor = PointerIcon.Hand

internal actual val horizontalResizeCursor = PointerIcon.Hand

internal actual fun formatFixed(value: Float, decimals: Int): String = js("value.toFixed(decimals)")

private const val NANOS_PER_MILLISECOND = 1_000_000

private fun performanceMillis(): Double = js("performance.now()")
internal actual fun motionTimeNanos(): Long = (performanceMillis() * NANOS_PER_MILLISECOND).toLong()
internal actual fun platformWindowFocused(): Boolean = js("document.hasFocus()")
internal actual fun androidx.compose.ui.Modifier.hideBrushPointer(): androidx.compose.ui.Modifier = this
