package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Image as SkiaImage

fun IntArray.toViewportImageBitmap(width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(width * height * BYTES_PER_PIXEL)
    forEachIndexed { index, argb ->
        val offset = index * BYTES_PER_PIXEL
        bytes[offset] = argb.toByte()
        bytes[offset + 1] = (argb ushr Byte.SIZE_BITS).toByte()
        bytes[offset + 2] = (argb ushr Short.SIZE_BITS).toByte()
        bytes[offset + ALPHA_BYTE] = (argb ushr (Int.SIZE_BITS - Byte.SIZE_BITS)).toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private const val ALPHA_BYTE = 3
private const val BYTES_PER_PIXEL = 4
