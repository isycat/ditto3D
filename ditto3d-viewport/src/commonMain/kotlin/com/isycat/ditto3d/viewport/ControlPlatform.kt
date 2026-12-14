package com.isycat.ditto3d.viewport

import androidx.compose.ui.input.pointer.PointerIcon

expect val verticalResizeCursor: PointerIcon

internal expect val horizontalResizeCursor: PointerIcon

internal expect fun formatFixed(value: Float, decimals: Int): String

internal expect fun motionTimeNanos(): Long
internal expect fun platformWindowFocused(): Boolean
internal expect fun androidx.compose.ui.Modifier.hideBrushPointer(): androidx.compose.ui.Modifier
