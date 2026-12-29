package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.ceil
import kotlin.math.floor

/** The pixels of a picture as [reading] says, also shrunk. The colors of each are multiplied by how much of it can be seen. */
private class SppColors(private val picture: RawPicture, private val reading: SppReading, private val components: Int) {
    private val colors = if (picture.components == 2 || picture.components == 4) picture.components - 1 else picture.components

    /** How many smaller versions of the picture there are, each half as large as the one before. */
    val versions: Int = Int.SIZE_BITS - 1 - minOf(picture.width, picture.height).countLeadingZeroBits()
    private val smaller: List<FloatArray> by lazy {
        buildList { for (version in 0 until versions) add(half(version, lastOrNull())) }
    }

    fun widthOf(version: Int): Int = picture.width shr version

    fun heightOf(version: Int): Int = picture.height shr version

    /** Adds a pixel of a [version] to [color], and returns how much of it can be seen. */
    fun add(version: Int, x: Int, y: Int, share: Float, color: FloatArray): Float =
        if (version == 0) addBasePixel(x, y, share, color) else addMipPixel(smaller[version - 1], y * widthOf(version) + x, share, color)

    private fun addBasePixel(x: Int, y: Int, share: Float, color: FloatArray): Float {
        val pixel = picture.pixel(x, y)
        val weight = share * if (colors < picture.components) picture.value(pixel, colors) else 1f
        for (c in 0 until components) color[c] += weight * read(pixel, c)
        return weight
    }

    private fun addMipPixel(values: FloatArray, at: Int, share: Float, color: FloatArray): Float {
        val first = at * (components + 1)
        for (c in 0 until components) color[c] += share * values[first + c]
        return share * values[first + components]
    }

    /** The version after [version], with the average of four of its [values] in each pixel. */
    private fun half(version: Int, values: FloatArray?): FloatArray {
        val width = widthOf(version + 1)
        val height = heightOf(version + 1)
        val srcWidth = widthOf(version)
        val stride = components + 1
        val halved = FloatArray(width * height * stride)
        val color = FloatArray(components)
        val quarter = 1f / PARTS
        var at = 0
        for (y in 0 until height) {
            val y0 = y shl 1
            val y1 = y0 + 1
            val row0 = y0 * srcWidth
            val row1 = y1 * srcWidth
            for (x in 0 until width) {
                color.fill(0f)
                val x0 = x shl 1
                val alpha = if (values == null) {
                    addBasePixel(x0, y0, quarter, color) +
                        addBasePixel(x0 + 1, y0, quarter, color) +
                        addBasePixel(x0, y1, quarter, color) +
                        addBasePixel(x0 + 1, y1, quarter, color)
                } else {
                    addMipPixel(values, row0 + x0, quarter, color) +
                        addMipPixel(values, row0 + x0 + 1, quarter, color) +
                        addMipPixel(values, row1 + x0, quarter, color) +
                        addMipPixel(values, row1 + x0 + 1, quarter, color)
                }
                for (c in 0 until components) halved[at + c] = color[c]
                halved[at + components] = alpha
                at += stride
            }
        }
        return halved
    }

    private fun read(pixel: Int, component: Int): Float = when (reading) {
        SppReading.Color -> stored(pixel, component).let { if (picture.isWhole) srgbToLinear(it) else it }
        SppReading.Gray -> gray(pixel)
        SppReading.Height -> gray(pixel).let { if (picture.isWhole) it * 2 - 1 else it }
        SppReading.Vector -> stored(pixel, component)
    }

    private fun stored(pixel: Int, component: Int): Float = picture.value(pixel, minOf(component, colors - 1))

    private fun gray(pixel: Int): Float {
        var total = 0f
        for (c in 0 until colors) total += picture.value(pixel, c)
        return total / colors
    }

    private companion object {
        const val PARTS = 4
    }
}

/** Reads a repeating picture between its pixels. */
internal class SppSampler private constructor(private val picture: RawPicture, private val pixels: SppColors, components: Int) {
    constructor(picture: RawPicture, reading: SppReading, components: Int) :
        this(picture, SppColors(picture, reading, components), components)

    /** One that reads the same, for another processor core. */
    fun another() = SppSampler(picture, pixels, color.size)

    private val sum = FloatArray(components)
    val color = FloatArray(components)
    var alpha = 1f
        private set

    fun sample(u: Float, v: Float) = blend { add(0, u, v, 1f) }

    /** Pixels that can't be seen don't count for the color. */
    private inline fun blend(addAll: () -> Unit) {
        color.fill(0f)
        alpha = 0f
        addAll()
        if (alpha > 0f) {
            val inv = 1f / alpha
            for (c in color.indices) color[c] *= inv
        }
    }

    /** What a stamp of the picture shows on a [texel] with its middle at a place that counts like those of [SppTip.strength]. */
    fun sampleStamp(x: Float, y: Float, texel: SppTexel) {
        val widest = maxOf(picture.width, picture.height)
        if (!texel.shrinks(widest)) return sample((x + 1f) / 2, (y + 1f) / 2)
        val version = texel.versionOf(widest).coerceAtMost(pixels.versions.toFloat())
        val larger = version.toInt()
        val part = version - larger
        blend {
            texel.eachReading(x, y) { atX, atY, share ->
                add(larger, (atX + 1f) / 2, (atY + 1f) / 2, share * (1f - part))
                if (part > 0f) add(larger + 1, (atX + 1f) / 2, (atY + 1f) / 2, share * part)
            }
        }
    }

    /** Like [sample], but for a part of the picture that is [wide] and [high], so that small details don't get lost between the samples. */
    fun sampleArea(u: Float, v: Float, wide: Float, high: Float) {
        val columns = ceil(wide * picture.width - ROUNDING).toInt().coerceIn(1, MAX_SAMPLES)
        val rows = ceil(high * picture.height - ROUNDING).toInt().coerceIn(1, MAX_SAMPLES)
        if (columns == 1 && rows == 1) return sample(u, v)
        sum.fill(0f)
        var weight = 0f
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                sample(u + ((column + HALF) / columns - HALF) * wide, v + ((row + HALF) / rows - HALF) * high)
                for (c in sum.indices) sum[c] += color[c] * alpha
                weight += alpha
            }
        }
        for (c in color.indices) color[c] = if (weight > 0f) sum[c] / weight else 0f
        alpha = weight / (columns * rows)
    }

    private fun add(version: Int, u: Float, v: Float, share: Float) {
        val w = pixels.widthOf(version)
        val h = pixels.heightOf(version)
        val x = u * w - HALF
        val y = (1f - v) * h - HALF
        val left = floor(x)
        val top = floor(y)
        val fx = x - left
        val fy = y - top
        val ox = 1f - fx
        val oy = 1f - fy
        val x0 = left.toInt().mod(w)
        val x1 = if (x0 + 1 == w) 0 else x0 + 1
        val y0 = top.toInt().mod(h)
        val y1 = if (y0 + 1 == h) 0 else y0 + 1
        val w00 = share * ox * oy
        val w10 = share * fx * oy
        val w01 = share * ox * fy
        val w11 = share * fx * fy
        if (w00 > 0f) alpha += pixels.add(version, x0, y0, w00, color)
        if (w10 > 0f) alpha += pixels.add(version, x1, y0, w10, color)
        if (w01 > 0f) alpha += pixels.add(version, x0, y1, w01, color)
        if (w11 > 0f) alpha += pixels.add(version, x1, y1, w11, color)
    }

    private companion object {
        const val HALF = 0.5f
        const val MAX_SAMPLES = 8
        const val ROUNDING = 0.01f
    }
}
