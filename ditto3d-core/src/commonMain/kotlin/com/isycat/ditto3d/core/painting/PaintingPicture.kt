package com.isycat.ditto3d.core.painting

import kotlin.math.roundToInt

/** How a picture stores one component. Numbers of several bytes have the lowest byte first. */
enum class PictureDepth(val bytes: Int) {
    /** 0 to 255 stand for 0 to 1. */
    Bits8(bytes = 1),

    /** 0 to 65535 stand for 0 to 1. */
    Bits16(bytes = 2),

    /** The number itself. */
    Float32(bytes = 4),
}

/** A picture that is only read when it is needed, since the layers of a project can be larger than the memory. */
interface PaintingPicture {
    val width: Int
    val height: Int
    val components: Int

    /** Throws [InvalidPainting] if the project is damaged there. May take seconds. The app calls it off the UI thread, and lets go of each result before it loads the next one. */
    suspend fun load(): PaintingPixels
}

/** Rows run from the top of the UV square (v = 1) to the bottom, and the components of a texel stand together. */
class PaintingPixels(
    override val width: Int,
    override val height: Int,
    override val components: Int,
    val depth: PictureDepth,
    val bytes: ByteArray,
) : PaintingPicture {
    init {
        val expected = width.toLong() * height * components * depth.bytes
        require(width > 0 && height > 0 && components in 1..MAX_COMPONENTS) { "The picture has no size" }
        require(bytes.size.toLong() == expected) { "The picture has ${bytes.size} bytes instead of $expected" }
    }

    override suspend fun load(): PaintingPixels = this

    /** [x] runs from the left and [y] from the top. */
    fun value(x: Int, y: Int, component: Int = 0): Float {
        val at = ((y * width + x) * components + component) * depth.bytes
        return when (depth) {
            PictureDepth.Bits8 -> byte(at) / MAX_8
            PictureDepth.Bits16 -> (byte(at) or (byte(at + 1) shl Byte.SIZE_BITS)) / MAX_16
            PictureDepth.Float32 -> Float.fromBits(word(at))
        }
    }

    private fun word(at: Int): Int = byte(at) or
        (byte(at + 1) shl Byte.SIZE_BITS) or
        (byte(at + OFFSET_2) shl SHIFT_16) or
        (byte(at + OFFSET_3) shl SHIFT_24)

    private fun byte(at: Int): Int = bytes[at].toInt() and BYTE_MASK

    private companion object {
        const val MAX_COMPONENTS = 4
        const val MAX_8 = 255f
        const val MAX_16 = 65535f
        const val BYTE_MASK = 0xFF
    }
}

/** The same picture with the row at v = 0 first, as the kernel has it. */
fun PaintingPixels.bottomUp(): PaintingPixels {
    if (height == 1) return this
    val row = bytes.size / height
    val turned = ByteArray(bytes.size)
    for (y in 0 until height) bytes.copyInto(turned, (height - 1 - y) * row, y * row, (y + 1) * row)
    return PaintingPixels(width, height, components, depth, turned)
}

/** The picture at another size, blended from the nearest four texels. */
fun PaintingPixels.resizedTo(newWidth: Int, newHeight: Int): PaintingPixels {
    if (width == newWidth && height == newHeight) return this
    val texel = components * depth.bytes
    val totalBytes = newWidth * newHeight * texel
    val resized = ByteArray(totalBytes)
    if (width == 1 && height == 1) {
        bytes.copyInto(resized, 0, 0, texel)
        var filled = texel
        while (filled < totalBytes) {
            val step = filled.coerceAtMost(totalBytes - filled)
            resized.copyInto(resized, filled, 0, step)
            filled += step
        }
        return PaintingPixels(newWidth, newHeight, components, depth, resized)
    }
    val across = BlendedPlaces(width, newWidth, texel)
    val down = BlendedPlaces(height, newHeight, width * texel)
    when (depth) {
        PictureDepth.Bits8 -> resizeBits8(bytes, resized, components, across, down)
        PictureDepth.Bits16 -> resizeBits16(bytes, resized, components, across, down)
        PictureDepth.Float32 -> resizeFloat32(bytes, resized, components, across, down)
    }
    return PaintingPixels(newWidth, newHeight, components, depth, resized)
}

private const val BYTE_MASK_RESIZE = 0xFF
private const val U16_BYTES = 2
private const val OFFSET_2 = 2
private const val OFFSET_3 = 3
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24

private fun resizeBits8(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    val lowX = across.lowOffset
    val highX = across.highOffset
    val partX = across.part
    val newWidth = partX.size
    val newHeight = down.part.size
    var at = 0
    for (y in 0 until newHeight) {
        val row0 = down.lowOffset[y]
        val row1 = down.highOffset[y]
        val fy = down.part[y]
        for (x in 0 until newWidth) {
            val fx = partX[x]
            val o00 = row0 + lowX[x]
            val o10 = row0 + highX[x]
            val o01 = row1 + lowX[x]
            val o11 = row1 + highX[x]
            for (c in 0 until components) {
                val v00 = (src[o00 + c].toInt() and BYTE_MASK_RESIZE).toFloat()
                val v10 = (src[o10 + c].toInt() and BYTE_MASK_RESIZE).toFloat()
                val v01 = (src[o01 + c].toInt() and BYTE_MASK_RESIZE).toFloat()
                val v11 = (src[o11 + c].toInt() and BYTE_MASK_RESIZE).toFloat()
                val top = v00 + (v10 - v00) * fx
                val bot = v01 + (v11 - v01) * fx
                dst[at++] = (top + (bot - top) * fy).roundToInt().toByte()
            }
        }
    }
}

private fun resizeBits16(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    val lowX = across.lowOffset
    val highX = across.highOffset
    val partX = across.part
    val newWidth = partX.size
    val newHeight = down.part.size
    var at = 0
    for (y in 0 until newHeight) {
        val row0 = down.lowOffset[y]
        val row1 = down.highOffset[y]
        val fy = down.part[y]
        for (x in 0 until newWidth) {
            val fx = partX[x]
            val o00 = row0 + lowX[x]
            val o10 = row0 + highX[x]
            val o01 = row1 + lowX[x]
            val o11 = row1 + highX[x]
            var cOff = 0
            for (c in 0 until components) {
                val v00 = readU16Le(src, o00 + cOff).toFloat()
                val v10 = readU16Le(src, o10 + cOff).toFloat()
                val v01 = readU16Le(src, o01 + cOff).toFloat()
                val v11 = readU16Le(src, o11 + cOff).toFloat()
                val top = v00 + (v10 - v00) * fx
                val bot = v01 + (v11 - v01) * fx
                val bits = (top + (bot - top) * fy).roundToInt()
                dst[at] = bits.toByte()
                dst[at + 1] = (bits ushr Byte.SIZE_BITS).toByte()
                at += U16_BYTES
                cOff += U16_BYTES
            }
        }
    }
}

private fun resizeFloat32(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    val lowX = across.lowOffset
    val highX = across.highOffset
    val partX = across.part
    val newWidth = partX.size
    val newHeight = down.part.size
    var at = 0
    for (y in 0 until newHeight) {
        val row0 = down.lowOffset[y]
        val row1 = down.highOffset[y]
        val fy = down.part[y]
        for (x in 0 until newWidth) {
            val fx = partX[x]
            val o00 = row0 + lowX[x]
            val o10 = row0 + highX[x]
            val o01 = row1 + lowX[x]
            val o11 = row1 + highX[x]
            var cOff = 0
            for (c in 0 until components) {
                val v00 = readF32Le(src, o00 + cOff)
                val v10 = readF32Le(src, o10 + cOff)
                val v01 = readF32Le(src, o01 + cOff)
                val v11 = readF32Le(src, o11 + cOff)
                val top = v00 + (v10 - v00) * fx
                val bot = v01 + (v11 - v01) * fx
                val bits = (top + (bot - top) * fy).toRawBits()
                dst[at] = bits.toByte()
                dst[at + 1] = (bits ushr Byte.SIZE_BITS).toByte()
                dst[at + OFFSET_2] = (bits ushr SHIFT_16).toByte()
                dst[at + OFFSET_3] = (bits ushr SHIFT_24).toByte()
                at += Float.SIZE_BYTES
                cOff += Float.SIZE_BYTES
            }
        }
    }
}

private fun readU16Le(bytes: ByteArray, at: Int): Int =
    (bytes[at].toInt() and BYTE_MASK_RESIZE) or ((bytes[at + 1].toInt() and BYTE_MASK_RESIZE) shl Byte.SIZE_BITS)

private fun readF32Le(bytes: ByteArray, at: Int): Float = Float.fromBits(
    (bytes[at].toInt() and BYTE_MASK_RESIZE) or
        ((bytes[at + 1].toInt() and BYTE_MASK_RESIZE) shl Byte.SIZE_BITS) or
        ((bytes[at + OFFSET_2].toInt() and BYTE_MASK_RESIZE) shl SHIFT_16) or
        ((bytes[at + OFFSET_3].toInt() and BYTE_MASK_RESIZE) shl SHIFT_24),
)

/** For each texel of a side with [size] texels, the pre-scaled byte offsets of the two of [from] that it lies between and its blend factor. */
private class BlendedPlaces(from: Int, size: Int, stride: Int) {
    val lowOffset = IntArray(size)
    val highOffset = IntArray(size)
    val part = FloatArray(size)

    init {
        val last = from - 1
        val maxPlace = last.toFloat()
        val scale = from.toFloat() / size
        for (i in 0 until size) {
            val place = ((i + HALF) * scale - HALF).coerceIn(0f, maxPlace)
            val lo = place.toInt()
            val hi = if (lo < last) lo + 1 else last
            lowOffset[i] = lo * stride
            highOffset[i] = hi * stride
            part[i] = place - lo
        }
    }

    private companion object {
        const val HALF = 0.5f
    }
}
