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

    private fun word(at: Int): Int {
        var word = 0
        repeat(Int.SIZE_BYTES) { word = word or (byte(at + it) shl (it * Byte.SIZE_BITS)) }
        return word
    }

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
    val resized = ByteArray(newWidth * newHeight * texel)
    if (width == 1 && height == 1) {
        for (at in resized.indices) resized[at] = bytes[at % texel]
        return PaintingPixels(newWidth, newHeight, components, depth, resized)
    }
    val across = BlendedPlaces(width, newWidth)
    val down = BlendedPlaces(height, newHeight)
    var at = 0
    for (y in 0 until newHeight) {
        for (x in 0 until newWidth) {
            for (component in 0 until components) {
                fun inRow(row: Int) = mix(value(across.low[x], row, component), value(across.high[x], row, component), across.part[x])
                depth.write(mix(inRow(down.low[y]), inRow(down.high[y]), down.part[y]), resized, at)
                at += depth.bytes
            }
        }
    }
    return PaintingPixels(newWidth, newHeight, components, depth, resized)
}

/** For each texel of a side with [size] texels, the two of [from] that it lies between and how near it is to the second. */
private class BlendedPlaces(from: Int, size: Int) {
    private val places = FloatArray(size) { ((it + HALF) * from / size - HALF).coerceIn(0f, from - 1f) }
    val low = IntArray(size) { places[it].toInt() }
    val high = IntArray(size) { (low[it] + 1).coerceAtMost(from - 1) }
    val part = FloatArray(size) { places[it] - low[it] }

    private companion object {
        const val HALF = 0.5f
    }
}

private fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part

private fun PictureDepth.write(value: Float, into: ByteArray, at: Int) {
    val bits = when (this) {
        PictureDepth.Bits8 -> (value * UByte.MAX_VALUE.toFloat()).roundToInt()
        PictureDepth.Bits16 -> (value * UShort.MAX_VALUE.toFloat()).roundToInt()
        PictureDepth.Float32 -> value.toRawBits()
    }
    repeat(bytes) { into[at + it] = (bits ushr (it * Byte.SIZE_BITS)).toByte() }
}
