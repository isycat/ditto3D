package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Image as SkiaImage

fun IntArray.toViewportImageBitmap(width: Int, height: Int): ImageBitmap =
    rasterBitmapInto(width, height, ByteArray(width * height * BYTES_PER_PIXEL)) { this[it] }

/** Sample texel centers directly, bounding both source reads and BGRA scratch space. [opaque] leaves the alpha out. */
fun Texture2D.previewBitmap(maxEdge: Int = PREVIEW_EDGE, opaque: Boolean = false): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, maxEdge.coerceAtLeast(1))
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    val srcX = IntArray(w) { ((it * 2 + 1) * width) / (2 * w) }
    val alpha = if (opaque) OPAQUE_ALPHA_MASK else 0
    return withTextureLock(this) {
        val source = previewSource()
        val scratch = scratchBuffer(w * h * BYTES_PER_PIXEL)
        rasterGridInto(w, h, scratch) { y ->
            val rowOff = (((y * 2 + 1) * height) / (2 * h)) * width
            var dst = y * w * BYTES_PER_PIXEL
            for (x in 0 until w) {
                writeBgra(scratch, dst, source.argbAt(rowOff + srcX[x]) or alpha)
                dst += BYTES_PER_PIXEL
            }
        }
    }
}

/** Extracts a single 0..255 channel byte as an opaque grayscale preview bitmap (bounded to [maxEdge]). */
fun Texture2D.channelPreviewBitmap(maxEdge: Int = PREVIEW_EDGE, extractByte: (Int) -> Int): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, maxEdge.coerceAtLeast(1))
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    val srcX = IntArray(w) { ((it * 2 + 1) * width) / (2 * w) }
    return withTextureLock(this) {
        val source = previewSource()
        val scratch = scratchBuffer(w * h * BYTES_PER_PIXEL)
        rasterGridInto(w, h, scratch) { y ->
            val rowOff = (((y * 2 + 1) * height) / (2 * h)) * width
            var dst = y * w * BYTES_PER_PIXEL
            for (x in 0 until w) {
                val v = extractByte(source.argbAt(rowOff + srcX[x])) and BYTE_MASK
                val gray = OPAQUE_ALPHA_MASK or (v shl Short.SIZE_BITS) or (v shl Byte.SIZE_BITS) or v
                writeBgra(scratch, dst, gray)
                dst += BYTES_PER_PIXEL
            }
        }
    }
}

private fun Texture2D.scratchBuffer(size: Int): ByteArray =
    previewScratch?.takeIf { it.size == size } ?: ByteArray(size).also { previewScratch = it }

private inline fun rasterGridInto(width: Int, height: Int, bytes: ByteArray, writeRow: (y: Int) -> Unit): ImageBitmap {
    for (y in 0 until height) writeRow(y)
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private fun writeBgra(bytes: ByteArray, offset: Int, argb: Int) {
    bytes[offset] = argb.toByte()
    bytes[offset + 1] = (argb ushr Byte.SIZE_BITS).toByte()
    bytes[offset + 2] = (argb ushr Short.SIZE_BITS).toByte()
    bytes[offset + ALPHA_BYTE] = (argb ushr (Int.SIZE_BITS - Byte.SIZE_BITS)).toByte()
}

private inline fun rasterBitmapInto(width: Int, height: Int, bytes: ByteArray, pixel: (Int) -> Int): ImageBitmap {
    repeat(width * height) { index ->
        writeBgra(bytes, index * BYTES_PER_PIXEL, pixel(index))
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private const val PREVIEW_EDGE = 512
private const val ALPHA_BYTE = 3
private const val BYTES_PER_PIXEL = 4
private const val BYTE_MASK = 0xFF
private const val OPAQUE_ALPHA_MASK = 0xFF shl 24
