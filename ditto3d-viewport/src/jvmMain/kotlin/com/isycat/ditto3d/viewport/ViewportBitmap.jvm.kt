package com.isycat.ditto3d.viewport

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Image as SkiaImage

private val invisibleCursor: PointerIcon by lazy {
    val img = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(img, Point(0, 0), "ditto3d-blank"))
}

internal actual fun Modifier.hideBrushPointer(): Modifier = pointerHoverIcon(invisibleCursor)

fun IntArray.toViewportImageBitmap(width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(width * height * BYTES_PER_PIXEL)
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    for (argb in this) buffer.putInt(argb)
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private const val BYTES_PER_PIXEL = 4
