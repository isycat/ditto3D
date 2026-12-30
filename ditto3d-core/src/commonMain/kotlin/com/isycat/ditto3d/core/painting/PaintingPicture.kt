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
private const val CHANNELS_RGB = 3
private const val CHANNELS_RGBA = 4

private fun resizeBits8(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    Bits8Resizer(src, dst, components, across, down).run()
}

private fun resizeBits16(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    Bits16Resizer(src, dst, components, across, down).run()
}

private fun resizeFloat32(src: ByteArray, dst: ByteArray, components: Int, across: BlendedPlaces, down: BlendedPlaces) {
    Float32Resizer(src, dst, components, across, down).run()
}

/**
 * Caches up to two horizontally-blended source rows so adjacent output rows that share a source row
 * avoid re-decoding and re-interpolating it. Produces bit-exact IEEE 754 results.
 */
private abstract class TwoRowResizer(
    protected val components: Int,
    protected val across: BlendedPlaces,
    private val down: BlendedPlaces,
    private val bytesPerChannel: Int,
) {
    protected val newWidth = across.part.size
    protected val rowFloats = newWidth * components
    private val bufA = FloatArray(rowFloats)
    private val bufB = FloatArray(rowFloats)
    private var rowOffsetA = -1
    private var rowOffsetB = -1
    private var useANext = true

    protected abstract fun fillHorizontalRow(srcRowOffset: Int, row: FloatArray)

    protected abstract fun writeSingleRow(top: FloatArray, dstOffset: Int)

    protected abstract fun writeBlendedRow(top: FloatArray, bot: FloatArray, fy: Float, dstOffset: Int)

    fun run() {
        val newHeight = down.part.size
        val lowY = down.lowOffset
        val highY = down.highOffset
        val partY = down.part
        val dstRowStride = rowFloats * bytesPerChannel
        for (y in 0 until newHeight) {
            val row0 = lowY[y]
            val row1 = highY[y]
            val fy = partY[y]
            val top = getRow(row0, row1)
            val dstOffset = y * dstRowStride
            if (fy == 0f || row0 == row1) {
                writeSingleRow(top, dstOffset)
            } else {
                val bot = getRow(row1, row0)
                writeBlendedRow(top, bot, fy, dstOffset)
            }
        }
    }

    private fun getRow(srcRowOffset: Int, keepOffset: Int): FloatArray {
        if (srcRowOffset == rowOffsetA) return bufA
        if (srcRowOffset == rowOffsetB) return bufB
        val target = when {
            rowOffsetA == keepOffset -> {
                rowOffsetB = srcRowOffset
                useANext = true
                bufB
            }
            rowOffsetB == keepOffset -> {
                rowOffsetA = srcRowOffset
                useANext = false
                bufA
            }
            useANext -> {
                rowOffsetA = srcRowOffset
                useANext = false
                bufA
            }
            else -> {
                rowOffsetB = srcRowOffset
                useANext = true
                bufB
            }
        }
        fillHorizontalRow(srcRowOffset, target)
        return target
    }
}

private class Bits8Resizer(
    private val src: ByteArray,
    private val dst: ByteArray,
    components: Int,
    across: BlendedPlaces,
    down: BlendedPlaces,
) : TwoRowResizer(components, across, down, bytesPerChannel = 1) {
    private fun lerpByte(o0: Int, o1: Int, fx: Float): Float {
        val v0 = (src[o0].toInt() and BYTE_MASK_RESIZE).toFloat()
        val v1 = (src[o1].toInt() and BYTE_MASK_RESIZE).toFloat()
        return v0 + (v1 - v0) * fx
    }

    override fun fillHorizontalRow(srcRowOffset: Int, row: FloatArray) {
        if (across.isIdentity) {
            for (i in 0 until rowFloats) {
                row[i] = (src[srcRowOffset + i].toInt() and BYTE_MASK_RESIZE).toFloat()
            }
            return
        }
        val lowX = across.lowOffset
        val highX = across.highOffset
        val partX = across.part
        when (components) {
            1 -> for (x in 0 until newWidth) {
                row[x] = lerpByte(srcRowOffset + lowX[x], srcRowOffset + highX[x], partX[x])
            }
            CHANNELS_RGB -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpByte(o0, o1, fx)
                    row[at + 1] = lerpByte(o0 + 1, o1 + 1, fx)
                    row[at + OFFSET_2] = lerpByte(o0 + OFFSET_2, o1 + OFFSET_2, fx)
                    at += CHANNELS_RGB
                }
            }
            CHANNELS_RGBA -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpByte(o0, o1, fx)
                    row[at + 1] = lerpByte(o0 + 1, o1 + 1, fx)
                    row[at + OFFSET_2] = lerpByte(o0 + OFFSET_2, o1 + OFFSET_2, fx)
                    row[at + OFFSET_3] = lerpByte(o0 + OFFSET_3, o1 + OFFSET_3, fx)
                    at += CHANNELS_RGBA
                }
            }
            else -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    for (c in 0 until components) {
                        row[at++] = lerpByte(o0 + c, o1 + c, fx)
                    }
                }
            }
        }
    }

    override fun writeSingleRow(top: FloatArray, dstOffset: Int) {
        for (i in 0 until rowFloats) {
            dst[dstOffset + i] = top[i].roundToInt().toByte()
        }
    }

    override fun writeBlendedRow(top: FloatArray, bot: FloatArray, fy: Float, dstOffset: Int) {
        for (i in 0 until rowFloats) {
            val t = top[i]
            dst[dstOffset + i] = (t + (bot[i] - t) * fy).roundToInt().toByte()
        }
    }
}

private class Bits16Resizer(
    private val src: ByteArray,
    private val dst: ByteArray,
    components: Int,
    across: BlendedPlaces,
    down: BlendedPlaces,
) : TwoRowResizer(components, across, down, bytesPerChannel = U16_BYTES) {
    private fun writeU16(at: Int, bits: Int) {
        dst[at] = bits.toByte()
        dst[at + 1] = (bits ushr Byte.SIZE_BITS).toByte()
    }

    private fun lerpU16(o0: Int, o1: Int, fx: Float): Float {
        val v0 = readU16Le(src, o0).toFloat()
        val v1 = readU16Le(src, o1).toFloat()
        return v0 + (v1 - v0) * fx
    }

    override fun fillHorizontalRow(srcRowOffset: Int, row: FloatArray) {
        if (across.isIdentity) {
            var at = srcRowOffset
            for (i in 0 until rowFloats) {
                row[i] = readU16Le(src, at).toFloat()
                at += U16_BYTES
            }
            return
        }
        val lowX = across.lowOffset
        val highX = across.highOffset
        val partX = across.part
        when (components) {
            1 -> for (x in 0 until newWidth) {
                row[x] = lerpU16(srcRowOffset + lowX[x], srcRowOffset + highX[x], partX[x])
            }
            CHANNELS_RGB -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpU16(o0, o1, fx)
                    row[at + 1] = lerpU16(o0 + U16_BYTES, o1 + U16_BYTES, fx)
                    row[at + OFFSET_2] = lerpU16(o0 + U16_CH2, o1 + U16_CH2, fx)
                    at += CHANNELS_RGB
                }
            }
            CHANNELS_RGBA -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpU16(o0, o1, fx)
                    row[at + 1] = lerpU16(o0 + U16_BYTES, o1 + U16_BYTES, fx)
                    row[at + OFFSET_2] = lerpU16(o0 + U16_CH2, o1 + U16_CH2, fx)
                    row[at + OFFSET_3] = lerpU16(o0 + U16_CH3, o1 + U16_CH3, fx)
                    at += CHANNELS_RGBA
                }
            }
            else -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    var cOff = 0
                    for (c in 0 until components) {
                        row[at++] = lerpU16(o0 + cOff, o1 + cOff, fx)
                        cOff += U16_BYTES
                    }
                }
            }
        }
    }

    override fun writeSingleRow(top: FloatArray, dstOffset: Int) {
        var at = dstOffset
        for (i in 0 until rowFloats) {
            writeU16(at, top[i].roundToInt())
            at += U16_BYTES
        }
    }

    override fun writeBlendedRow(top: FloatArray, bot: FloatArray, fy: Float, dstOffset: Int) {
        var at = dstOffset
        for (i in 0 until rowFloats) {
            val t = top[i]
            writeU16(at, (t + (bot[i] - t) * fy).roundToInt())
            at += U16_BYTES
        }
    }

    private companion object {
        const val U16_CH2 = 4
        const val U16_CH3 = 6
    }
}

private class Float32Resizer(
    private val src: ByteArray,
    private val dst: ByteArray,
    components: Int,
    across: BlendedPlaces,
    down: BlendedPlaces,
) : TwoRowResizer(components, across, down, bytesPerChannel = Float.SIZE_BYTES) {
    private fun writeF32(at: Int, value: Float) {
        val bits = value.toRawBits()
        dst[at] = bits.toByte()
        dst[at + 1] = (bits ushr Byte.SIZE_BITS).toByte()
        dst[at + OFFSET_2] = (bits ushr SHIFT_16).toByte()
        dst[at + OFFSET_3] = (bits ushr SHIFT_24).toByte()
    }

    private fun lerpF32(o0: Int, o1: Int, fx: Float): Float {
        val v0 = readF32Le(src, o0)
        val v1 = readF32Le(src, o1)
        return v0 + (v1 - v0) * fx
    }

    override fun fillHorizontalRow(srcRowOffset: Int, row: FloatArray) {
        if (across.isIdentity) {
            var at = srcRowOffset
            for (i in 0 until rowFloats) {
                row[i] = readF32Le(src, at)
                at += Float.SIZE_BYTES
            }
            return
        }
        val lowX = across.lowOffset
        val highX = across.highOffset
        val partX = across.part
        when (components) {
            1 -> for (x in 0 until newWidth) {
                row[x] = lerpF32(srcRowOffset + lowX[x], srcRowOffset + highX[x], partX[x])
            }
            CHANNELS_RGB -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpF32(o0, o1, fx)
                    row[at + 1] = lerpF32(o0 + F32_CH1, o1 + F32_CH1, fx)
                    row[at + OFFSET_2] = lerpF32(o0 + F32_CH2, o1 + F32_CH2, fx)
                    at += CHANNELS_RGB
                }
            }
            CHANNELS_RGBA -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    row[at] = lerpF32(o0, o1, fx)
                    row[at + 1] = lerpF32(o0 + F32_CH1, o1 + F32_CH1, fx)
                    row[at + OFFSET_2] = lerpF32(o0 + F32_CH2, o1 + F32_CH2, fx)
                    row[at + OFFSET_3] = lerpF32(o0 + F32_CH3, o1 + F32_CH3, fx)
                    at += CHANNELS_RGBA
                }
            }
            else -> {
                var at = 0
                for (x in 0 until newWidth) {
                    val fx = partX[x]
                    val o0 = srcRowOffset + lowX[x]
                    val o1 = srcRowOffset + highX[x]
                    var cOff = 0
                    for (c in 0 until components) {
                        row[at++] = lerpF32(o0 + cOff, o1 + cOff, fx)
                        cOff += Float.SIZE_BYTES
                    }
                }
            }
        }
    }

    override fun writeSingleRow(top: FloatArray, dstOffset: Int) {
        var at = dstOffset
        for (i in 0 until rowFloats) {
            writeF32(at, top[i])
            at += Float.SIZE_BYTES
        }
    }

    override fun writeBlendedRow(top: FloatArray, bot: FloatArray, fy: Float, dstOffset: Int) {
        var at = dstOffset
        for (i in 0 until rowFloats) {
            val t = top[i]
            writeF32(at, t + (bot[i] - t) * fy)
            at += Float.SIZE_BYTES
        }
    }

    private companion object {
        const val F32_CH1 = 4
        const val F32_CH2 = 8
        const val F32_CH3 = 12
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
    val isIdentity = from == size
    val lowOffset = IntArray(size)
    val highOffset = IntArray(size)
    val part = FloatArray(size)

    init {
        if (isIdentity) {
            for (i in 0 until size) {
                val off = i * stride
                lowOffset[i] = off
                highOffset[i] = off
            }
        } else {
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
    }

    private companion object {
        const val HALF = 0.5f
    }
}
