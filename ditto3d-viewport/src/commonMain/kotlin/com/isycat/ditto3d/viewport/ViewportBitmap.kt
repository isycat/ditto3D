package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Image as SkiaImage

fun IntArray.toViewportImageBitmap(width: Int, height: Int): ImageBitmap = rasterBitmap(width, height) { this[it] }

/** Sample texel centers directly, bounding both source reads and BGRA scratch space (1 MiB). */
fun Texture2D.previewBitmap(): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, PREVIEW_EDGE)
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    return withTextureLock(this) {
        val source = previewSource()
        rasterBitmap(w, h) { index ->
            val x = ((index % w) * 2 + 1) * width / (2 * w)
            val y = ((index / w) * 2 + 1) * height / (2 * h)
            source.argbAt(y * width + x)
        }
    }
}

/** Extracts a single 0..255 channel byte as an opaque grayscale preview bitmap (bounded to [PREVIEW_EDGE]). */
fun Texture2D.channelPreviewBitmap(extractByte: (Int) -> Int): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, PREVIEW_EDGE)
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    return withTextureLock(this) {
        val source = previewSource()
        rasterBitmap(w, h) { index ->
            val x = ((index % w) * 2 + 1) * width / (2 * w)
            val y = ((index / w) * 2 + 1) * height / (2 * h)
            val v = extractByte(source.argbAt(y * width + x)) and BYTE_MASK
            OPAQUE_ALPHA_MASK or (v shl Short.SIZE_BITS) or (v shl Byte.SIZE_BITS) or v
        }
    }
}

private inline fun rasterBitmap(width: Int, height: Int, pixel: (Int) -> Int): ImageBitmap {
    val bytes = ByteArray(width * height * BYTES_PER_PIXEL)
    repeat(width * height) { index ->
        val argb = pixel(index)
        val offset = index * BYTES_PER_PIXEL
        bytes[offset] = argb.toByte()
        bytes[offset + 1] = (argb ushr Byte.SIZE_BITS).toByte()
        bytes[offset + 2] = (argb ushr Short.SIZE_BITS).toByte()
        bytes[offset + ALPHA_BYTE] = (argb ushr (Int.SIZE_BITS - Byte.SIZE_BITS)).toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private const val PREVIEW_EDGE = 512
private const val ALPHA_BYTE = 3
private const val BYTES_PER_PIXEL = 4
private const val BYTE_MASK = 0xFF
private const val OPAQUE_ALPHA_MASK = 0xFF shl 24
