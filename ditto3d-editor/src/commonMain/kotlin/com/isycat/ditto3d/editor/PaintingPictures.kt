package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.painting.bottomUp
import com.isycat.ditto3d.core.painting.resizedTo
import com.isycat.ditto3d.viewport.linearToSrgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A picture of a single texel, the same everywhere. */
internal val PLAIN_WHITE = PaintingPixels(1, 1, components = 1, PictureDepth.Bits8, byteArrayOf(-1))

/** The channels that the maps of a fill have a place for. */
internal val FILL_MAPS = setOf(
    Standard.BaseColor,
    Standard.Metallic,
    Standard.Roughness,
    Standard.Height,
    Standard.Occlusion,
    Standard.Emissive,
)

/** What a fill shows in a channel where it has no picture, as a picture of a single texel. Null where it has no value. */
internal fun FillLayerConfig.valueOf(channel: PaintingChannel): PaintingPixels? = when (channel) {
    Standard.BaseColor -> texel(floatArrayOf(linearToSrgb(baseR), linearToSrgb(baseG), linearToSrgb(baseB)))
    Standard.Metallic -> texel(floatArrayOf(metallic))
    Standard.Roughness -> texel(floatArrayOf(roughness))
    Standard.Height -> texel(floatArrayOf((height * HALF + HALF).coerceIn(0f, 1f)))
    Standard.Emissive -> texel(floatArrayOf(emissiveR * emissiveStrength, emissiveG * emissiveStrength, emissiveB * emissiveStrength))
    Standard.Opacity -> texel(floatArrayOf(opacity))
    Standard.Normal, Standard.Occlusion -> null
    is PaintingChannel.Custom -> customValues[channel.name]?.let { value -> texel(FloatArray(channel.components) { value }) }
}

private fun texel(values: FloatArray): PaintingPixels {
    val bytes = ByteArray(values.size * Float.SIZE_BYTES) {
        val bits = values[it / Float.SIZE_BYTES].toRawBits()
        (bits ushr (it % Float.SIZE_BYTES * Byte.SIZE_BITS)).toByte()
    }
    return PaintingPixels(1, 1, values.size, PictureDepth.Float32, bytes)
}

private const val HALF = 0.5f

/** This picture, whose first row is at v = 0, in the first of several UV tiles. The others stay empty. */
internal fun PaintingPixels.inFirstTile(columns: Int, rows: Int): PaintingPixels {
    if (columns * rows == 1) return this
    val row = bytes.size / height
    val wide = ByteArray(bytes.size * columns * rows)
    for (y in 0 until height) bytes.copyInto(wide, y * row * columns, y * row, (y + 1) * row)
    return PaintingPixels(width * columns, height * rows, components, depth, wide)
}

/** Flips this top-down picture to bottom-up and places it in the first of several UV tiles in one allocation. */
internal fun PaintingPixels.bottomUpInFirstTile(columns: Int, rows: Int): PaintingPixels {
    if (columns * rows == 1) return bottomUp()
    val row = bytes.size / height
    val wide = ByteArray(bytes.size * columns * rows)
    for (y in 0 until height) {
        bytes.copyInto(wide, (height - 1 - y) * row * columns, y * row, (y + 1) * row)
    }
    return PaintingPixels(width * columns, height * rows, components, depth, wide)
}

/** Places this top-down picture into the first (v = 0) UV tile while keeping rows top-down, in one allocation. */
internal fun PaintingPixels.topDownInFirstTile(columns: Int, rows: Int): PaintingPixels {
    if (columns * rows == 1) return this
    val row = bytes.size / height
    val wide = ByteArray(bytes.size * columns * rows)
    val baseRow = (rows - 1) * height
    for (y in 0 until height) {
        bytes.copyInto(wide, (baseRow + y) * row * columns, y * row, (y + 1) * row)
    }
    return PaintingPixels(width * columns, height * rows, components, depth, wide)
}

/** The pictures of a fill in the form that the kernel lays over a surface, which has 8 bits for each value. */
internal suspend fun fillMaps(content: LayerContent.Fill): FillMapPixels = withContext(Dispatchers.Default) {
    val width = content.maps.values.maxOf { it.width }
    val height = content.maps.values.maxOf { it.height }
    val alpha = IntArray(width * height) { ScenePaintLayers.OPAQUE_ALPHA }
    val maps = FillMapPixels(width, height, baseArgb = alpha, aormArgb = IntArray(width * height), emissiveArgb = alpha.copyOf())
    for (channel in FILL_MAPS) {
        val source = content.maps[channel]?.load() ?: content.config.valueOf(channel) ?: PLAIN_WHITE
        when (channel) {
            Standard.BaseColor -> source.packRgbBottomUp(width, height, maps.baseArgb)
            Standard.Emissive -> source.packRgbBottomUp(width, height, maps.emissiveArgb)
            Standard.Height -> source.packSingleBottomUp(width, height, maps.aormArgb, ALPHA)
            Standard.Occlusion -> source.packSingleBottomUp(width, height, maps.aormArgb, RED)
            Standard.Roughness -> source.packSingleBottomUp(width, height, maps.aormArgb, GREEN)
            else -> source.packSingleBottomUp(width, height, maps.aormArgb, BLUE)
        }
    }
    maps
}

private const val ALPHA = 24
private const val RED = 16
private const val GREEN = 8
private const val BLUE = 0
private const val BYTE_MAX = 255
private const val BYTE_MASK = 0xFF
private const val U16_BYTES = 2
private const val F32_BYTES = 4
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24
private const val MAX_16 = 65535f

private fun PaintingPixels.packRgbBottomUp(targetWidth: Int, targetHeight: Int, argb: IntArray) {
    if (width == 1 && height == 1) {
        val r = (value(0, 0, 0).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
        val g = (value(0, 0, 1).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
        val b = (value(0, 0, 2).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
        val mask = (r shl RED) or (g shl GREEN) or (b shl BLUE)
        if (mask != 0) {
            for (at in argb.indices) argb[at] = argb[at] or mask
        }
        return
    }
    val pixels = resizedTo(targetWidth, targetHeight)
    val src = pixels.bytes
    val stride = pixels.components * pixels.depth.bytes
    val rowBytes = targetWidth * stride
    when (pixels.depth) {
        PictureDepth.Bits8 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                val r = src[srcOff].toInt() and BYTE_MASK
                val g = src[srcOff + 1].toInt() and BYTE_MASK
                val b = src[srcOff + 2].toInt() and BYTE_MASK
                argb[dst] = argb[dst] or (r shl RED) or (g shl GREEN) or (b shl BLUE)
                srcOff += stride
                dst++
            }
        }
        PictureDepth.Bits16 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                val r = readU8FromU16(src, srcOff)
                val g = readU8FromU16(src, srcOff + U16_BYTES)
                val b = readU8FromU16(src, srcOff + U16_BYTES * 2)
                argb[dst] = argb[dst] or (r shl RED) or (g shl GREEN) or (b shl BLUE)
                srcOff += stride
                dst++
            }
        }
        PictureDepth.Float32 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                val r = readU8FromF32(src, srcOff)
                val g = readU8FromF32(src, srcOff + F32_BYTES)
                val b = readU8FromF32(src, srcOff + F32_BYTES * 2)
                argb[dst] = argb[dst] or (r shl RED) or (g shl GREEN) or (b shl BLUE)
                srcOff += stride
                dst++
            }
        }
    }
}

private fun PaintingPixels.packSingleBottomUp(targetWidth: Int, targetHeight: Int, argb: IntArray, shift: Int) {
    if (width == 1 && height == 1) {
        val byte = (value(0, 0, 0).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
        val mask = byte shl shift
        if (mask != 0) {
            for (at in argb.indices) argb[at] = argb[at] or mask
        }
        return
    }
    val pixels = resizedTo(targetWidth, targetHeight)
    val src = pixels.bytes
    val stride = pixels.components * pixels.depth.bytes
    val rowBytes = targetWidth * stride
    when (pixels.depth) {
        PictureDepth.Bits8 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                argb[dst] = argb[dst] or ((src[srcOff].toInt() and BYTE_MASK) shl shift)
                srcOff += stride
                dst++
            }
        }
        PictureDepth.Bits16 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                argb[dst] = argb[dst] or (readU8FromU16(src, srcOff) shl shift)
                srcOff += stride
                dst++
            }
        }
        PictureDepth.Float32 -> for (y in 0 until targetHeight) {
            var srcOff = (targetHeight - 1 - y) * rowBytes
            var dst = y * targetWidth
            val end = dst + targetWidth
            while (dst < end) {
                argb[dst] = argb[dst] or (readU8FromF32(src, srcOff) shl shift)
                srcOff += stride
                dst++
            }
        }
    }
}

private fun readU8FromU16(src: ByteArray, at: Int): Int {
    val u16 = (src[at].toInt() and BYTE_MASK) or ((src[at + 1].toInt() and BYTE_MASK) shl Byte.SIZE_BITS)
    return (u16 / MAX_16 * BYTE_MAX).roundToInt()
}

private fun readU8FromF32(src: ByteArray, at: Int): Int {
    val bits = (src[at].toInt() and BYTE_MASK) or
        ((src[at + 1].toInt() and BYTE_MASK) shl Byte.SIZE_BITS) or
        ((src[at + U16_BYTES].toInt() and BYTE_MASK) shl SHIFT_16) or
        ((src[at + U16_BYTES + 1].toInt() and BYTE_MASK) shl SHIFT_24)
    return (Float.fromBits(bits).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
}
