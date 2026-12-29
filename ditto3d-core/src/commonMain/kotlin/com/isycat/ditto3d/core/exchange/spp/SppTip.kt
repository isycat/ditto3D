package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** The shape that a brush leaves with one stamp. */
internal sealed interface SppTip {
    /** How strongly the tip paints at a place between -1 and 1 on both of its axes, with [y] going up, on pixels of the size [detail]. */
    fun strength(x: Float, y: Float, detail: Float): Float = shownOn(SppTexel.upright(detail)).strength(x, y)

    /** The tip on pixels that are all like [texel]. It can be read by several processor cores at once. */
    fun shownOn(texel: SppTexel): Shown

    fun interface Shown {
        fun strength(x: Float, y: Float): Float
    }

    /** How far the tip reaches from its middle, as a part of its half width. */
    val reach: Float

    /** The whole square, as for stamping a picture. */
    object Square : SppTip {
        private val whole = Shown { x, y -> if (abs(x) <= 1f && abs(y) <= 1f) 1f else 0f }

        override val reach: Float get() = DIAGONAL

        override fun shownOn(texel: SppTexel): Shown = whole
    }

    /** How bright a picture is. [roundness] below 1 squeezes its height. */
    class Picture(
        val width: Int,
        val height: Int,
        val values: FloatArray,
        val roundness: Float = 1f,
        /** Whether it only takes the place of a similar one. */
        val isOwn: Boolean = false,
    ) : SppTip {
        /** The picture, and smaller versions of it, each half as large as the one before. */
        private val sizes = generateSequence(Gray(width, height, values)) { it.half() }.toList().toTypedArray()
        private val invRoundness = 1f / roundness

        /** The smallest version of the picture. */
        val last: Int get() = sizes.lastIndex

        override val reach: Float get() = DIAGONAL

        override fun shownOn(texel: SppTexel): Shown {
            if (!texel.shrinks(width)) return Shown { x, y -> read(x, y, 0f) }
            val size = texel.versionOf(width).coerceAtMost(sizes.lastIndex.toFloat())
            // Further out than this, all places that are read lie outside of the picture.
            val smallest = sizes[minOf(size.toInt() + 1, sizes.lastIndex)]
            val farX = 1f + texel.size + 2f / smallest.width
            val farY = roundness * (1f + 2f / smallest.height) + texel.size
            if (isOwn) {
                // It is only alike anyway, so a single place is enough, which is much faster.
                val single = texel.versionOf(width, across = 1).coerceAtMost(sizes.lastIndex.toFloat())
                return Shown { x, y -> if (abs(x) <= farX && abs(y) <= farY) read(x, y, single) else 0f }
            }
            return Shown { x, y ->
                var strength = 0f
                if (abs(x) <= farX && abs(y) <= farY) {
                    texel.eachReading(x, y) { atX, atY, share -> strength += read(atX, atY, size) * share }
                }
                strength
            }
        }

        /** Between the pixels and, for a [size] that isn't whole, between two of the versions. */
        fun read(x: Float, y: Float, size: Float): Float {
            val u = (x + 1f) * HALF
            val v = (1f - y * invRoundness) * HALF
            val larger = size.toInt()
            val part = size - larger
            val value = sizes[larger].at(u, v)
            return if (part == 0f) value else value + (sizes[larger + 1].at(u, v) - value) * part
        }
    }

    /** A disc, as a [picture]. */
    class Round(val picture: Picture, val hardness: Float, val thinnestRim: Float) : SppTip {
        val size: Int get() = picture.width

        override val reach: Float get() = ROUND_REACH

        /** How far from the middle it is at its full strength. */
        private val full = (size / 2 until size).takeWhile { picture.values[size / 2 * size + it] == 1f }.size * 2f / size - 2f / size

        /** The versions of the picture from the middle to the edge, along a line halfway between the axes and the diagonals. */
        private val lines = List(picture.last + 1) { size ->
            lazy { FloatArray(FAR + 2) { picture.read(it * WIDEST / FAR * ACROSS, it * WIDEST / FAR * UP, size.toFloat()) } }
        }

        override fun shownOn(texel: SppTexel): Shown {
            if (!texel.shrinks(size)) return picture.shownOn(texel)
            val version = texel.versionOf(size).coerceAtMost(picture.last.toFloat())
            // What fades over many pixels is the same in every direction, so that a line through it is enough. That is much faster.
            val shown = if ((1f - hardness) * 2 >= SOFT * texel.size) alongLine(texel, version) else allAround(texel, version)
            // Small ones lie this little bit to the right, and hard ones also further down.
            val x = OFF_ACROSS * texel.acrossX + OFF_DOWN * hardness * texel.downX
            val y = OFF_ACROSS * texel.acrossY + OFF_DOWN * hardness * texel.downY
            return Shown { atX, atY -> shown.strength(atX - x, atY - y) }
        }

        private fun allAround(texel: SppTexel, version: Float): Shown {
            val shown = picture.shownOn(texel)
            val around = texel.size + PIXELS_AROUND * (1 shl ceil(version).toInt()) / size
            val inside = (full - around).coerceAtLeast(0f)
            val outside = 1f + around
            return Shown { x, y ->
                val away = x * x + y * y
                when {
                    away < inside * inside -> 1f
                    away > outside * outside -> 0f
                    else -> shown.strength(x, y)
                }
            }
        }

        private fun alongLine(texel: SppTexel, version: Float): Shown {
            val larger = lines[version.toInt()].value
            val smaller = lines[minOf(version.toInt() + 1, picture.last)].value
            val part = version - version.toInt()
            return Shown { x, y ->
                var strength = 0f
                texel.eachReading(x, y) { atX, atY, share ->
                    val at = sqrt(atX * atX + atY * atY) * (FAR / WIDEST)
                    if (at < FAR) {
                        val before = at.toInt()
                        val large = larger[before] + (larger[before + 1] - larger[before]) * (at - before)
                        val small = smaller[before] + (smaller[before + 1] - smaller[before]) * (at - before)
                        strength += (large + (small - large) * part) * share
                    }
                }
                strength
            }
        }

        private companion object {
            const val FAR = 2048
            const val WIDEST = 2f
            const val ACROSS = 0.92388f
            const val UP = 0.38268f
            const val OFF_ACROSS = 0.0085f
            const val OFF_DOWN = 0.01f

            /** From this many pixels for the fading on, reading along a line is off by less than 0.001. */
            const val SOFT = 40f
            const val PIXELS_AROUND = 6f
        }
    }

    private class Gray(val width: Int, val height: Int, private val values: FloatArray) {
        fun half(): Gray? {
            if (width < 2 || height < 2) return null
            val across = width ushr 1
            val down = height ushr 1
            val smaller = FloatArray(across * down)
            var dst = 0
            for (y in 0 until down) {
                val r0 = (y shl 1) * width
                val r1 = r0 + width
                var sx = 0
                for (x in 0 until across) {
                    smaller[dst++] = (values[r0 + sx] + values[r0 + sx + 1] + values[r1 + sx] + values[r1 + sx + 1]) * QUARTER
                    sx += 2
                }
            }
            return Gray(across, down, smaller)
        }

        /** Between the pixels, with nothing outside of the picture. */
        fun at(u: Float, v: Float): Float {
            val x = u * width - HALF
            val y = v * height - HALF
            val left = kotlin.math.floor(x).toInt()
            val top = kotlin.math.floor(y).toInt()
            if (left in 0 until width - 1 && top in 0 until height - 1) {
                val first = top * width + left
                val above = values[first] + (values[first + 1] - values[first]) * (x - left)
                val below = values[first + width] + (values[first + width + 1] - values[first + width]) * (x - left)
                return above + (below - above) * (y - top)
            }
            val upper = value(left, top) * (left + 1 - x) + value(left + 1, top) * (x - left)
            val lower = value(left, top + 1) * (left + 1 - x) + value(left + 1, top + 1) * (x - left)
            return upper * (top + 1 - y) + lower * (y - top)
        }

        private fun value(x: Int, y: Int): Float = if (x in 0 until width && y in 0 until height) values[y * width + x] else 0f
    }

    companion object {
        private const val DIAGONAL = 1.4143f
        private const val HALF = 0.5f
        private const val QUARTER = 0.25f

        /** Goes a little over the edge of the round tip, where the pixels of small ones do too. */
        private const val ROUND_REACH = 1.1f
        private const val SHADES = 65535f

        const val ROUND_SIZE = 1024

        /** How little the round tip fades at its rim at the greatest hardness, in the version of it with the sharper one. */
        const val THIN_RIM = 1e-4f

        /** The same in the version with the softer rim. */
        const val SOFT_RIM = 5e-3f

        /** The round tip is at its full strength up to this distance from its edge. */
        private const val FADE = 0.8f

        /**
         * A disc that fades out towards its edge, the less so the nearer [hardness] is to 1, but never within less than [thinnestRim].
         * The other program draws it as a picture, [size] pixels wide, with 16 bits for the fading.
         */
        fun round(hardness: Float, thinnestRim: Float = THIN_RIM, size: Int = ROUND_SIZE): SppTip {
            val values = FloatArray(size * size)
            val step = 2f / size
            val start = 1f / size - 1f
            val invFade = 1f / FADE
            val invShades = 1f / SHADES
            val invRim = 1f / maxOf(1f - hardness, thinnestRim)
            var idx = 0
            for (py in 0 until size) {
                val y = start + py * step
                val y2 = y * y
                for (px in 0 until size) {
                    val x = start + px * step
                    val r2 = x * x + y2
                    if (r2 < 1f) {
                        val left = kotlin.math.round(smoothStep((1f - sqrt(r2)) * invFade) * SHADES) * invShades
                        values[idx] = (left * invRim).coerceAtMost(1f)
                    }
                    idx++
                }
            }
            return Round(Picture(size, size, values), hardness, thinnestRim)
        }

        /** Brings half tones nearer to full strength. */
        fun harden(value: Float, hardness: Float): Float = when {
            value <= 0f -> 0f
            hardness >= 1f -> 1f
            else -> (value / (1f - hardness)).coerceAtMost(1f)
        }
    }
}

/** Goes from 0 to 1 while [part] does, slowly at both ends. */
internal fun smoothStep(part: Float): Float {
    val limited = part.coerceIn(0f, 1f)
    return limited * limited * (1f + 2f * (1f - limited))
}
