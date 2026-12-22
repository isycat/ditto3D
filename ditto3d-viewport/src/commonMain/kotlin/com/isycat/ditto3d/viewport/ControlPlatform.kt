package com.isycat.ditto3d.viewport

import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon

expect val verticalResizeCursor: PointerIcon

expect val horizontalResizeCursor: PointerIcon

expect fun formatFixed(value: Float, decimals: Int): String

internal expect fun motionTimeNanos(): Long
internal expect fun platformWindowFocused(): Boolean
internal expect fun androidx.compose.ui.Modifier.hideBrushPointer(): androidx.compose.ui.Modifier

/** The pen behind a browser's pointer event, which Compose hands on as a mouse; null elsewhere and for anything else. */
internal expect fun PointerEvent.browserPen(): StylusReading?
