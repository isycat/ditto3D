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
    val grid = PreviewGrid(width, height, w, h)
    val alpha = if (opaque) OPAQUE_ALPHA_MASK else 0
    return withTextureLock(this) {
        val source = previewSource()
        val scratch = scratchBuffer(w * h * BYTES_PER_PIXEL)
        source.copyPreviewBgraTo(grid, alpha, scratch)
        makeBgraBitmap(w, h, scratch)
    }
}

/** Extracts a single 0..255 channel byte as an opaque grayscale preview bitmap (bounded to [maxEdge]). */
fun Texture2D.channelPreviewBitmap(maxEdge: Int = PREVIEW_EDGE, extractByte: ChannelByte): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, maxEdge.coerceAtLeast(1))
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    val grid = PreviewGrid(width, height, w, h)
    return withTextureLock(this) {
        val source = previewSource()
        val scratch = scratchBuffer(w * h * BYTES_PER_PIXEL)
        source.copyChannelPreviewBgraTo(grid, extractByte, scratch)
        makeBgraBitmap(w, h, scratch)
    }
}

/** Extracts the byte at [bitShift] (0, 8, 16, or 24) of each ARGB pixel as an opaque grayscale preview bitmap. */
fun Texture2D.channelPreviewBitmap(maxEdge: Int = PREVIEW_EDGE, bitShift: Int): ImageBitmap {
    val longest = maxOf(width, height)
    val edge = minOf(longest, maxEdge.coerceAtLeast(1))
    val w = (width * edge / longest).coerceAtLeast(1)
    val h = (height * edge / longest).coerceAtLeast(1)
    val grid = PreviewGrid(width, height, w, h)
    return withTextureLock(this) {
        val source = previewSource()
        val scratch = scratchBuffer(w * h * BYTES_PER_PIXEL)
        source.copyChannelBytePreviewBgraTo(grid, bitShift, scratch)
        makeBgraBitmap(w, h, scratch)
    }
}

private fun Texture2D.scratchBuffer(size: Int): ByteArray =
    previewScratch?.takeIf { it.size == size } ?: ByteArray(size).also { previewScratch = it }

private fun makeBgraBitmap(width: Int, height: Int, bytes: ByteArray): ImageBitmap {
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return SkiaImage.makeRaster(info, bytes, width * BYTES_PER_PIXEL).toComposeImageBitmap()
}

private inline fun rasterBitmapInto(width: Int, height: Int, bytes: ByteArray, pixel: (Int) -> Int): ImageBitmap {
    repeat(width * height) { index ->
        writeBgraPixel(bytes, index * BYTES_PER_PIXEL, pixel(index))
    }
    return makeBgraBitmap(width, height, bytes)
}

private const val PREVIEW_EDGE = 512
private const val BYTES_PER_PIXEL = 4
private const val OPAQUE_ALPHA_MASK = 0xFF shl 24
