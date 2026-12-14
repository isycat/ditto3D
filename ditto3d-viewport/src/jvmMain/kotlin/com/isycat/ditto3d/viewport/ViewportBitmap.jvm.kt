package com.isycat.ditto3d.viewport

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

private val invisibleCursor: PointerIcon by lazy {
    val img = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(img, Point(0, 0), "ditto3d-blank"))
}

internal actual fun Modifier.hideBrushPointer(): Modifier = pointerHoverIcon(invisibleCursor)
