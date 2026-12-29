package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A filter of the other program that is worked out here from what it was seen to do. */
internal sealed interface SppFilter {
    /** Changes what is painted so far. Filters that are [isCoded] get colors in sRGB. */
    suspend fun apply(canvas: SppCanvas)

    val isCoded: Boolean get() = true

    /** Whether it also changes which places are painted. */
    val spreads: Boolean get() = false

    class Contrast(private val contrast: Float, private val luminosity: Float) : SppFilter {
        override suspend fun apply(canvas: SppCanvas) {
            forEachOnAllCores(canvas.values.size) { canvas.values[it] = of(canvas.values[it]) }
        }

        private fun of(value: Float): Float {
            val away = value - HALF
            val steep = when {
                contrast >= 1f -> if (away > 0f) 1f else 0f
                contrast >= 0f -> away / (1f - contrast) + HALF
                else -> away * (1f + contrast) + HALF
            }.coerceIn(0f, 1f)
            return if (luminosity < 0f) steep * (1f + luminosity) else luminosity + steep * (1f - luminosity)
        }
    }

    /** All three are a half where they change nothing. */
    class HueAndSaturation(private val hue: Float, val saturation: Float, private val luminosity: Float) : SppFilter {
        private val shiftHue = hue != HALF
        private val hueDelta = SIXTHS * 2f * (hue - HALF)
        private val satScale = 2f * saturation
        private val darken = luminosity <= HALF
        private val lumFactor = if (darken) 2f * luminosity else 2f * luminosity - 1f

        override suspend fun apply(canvas: SppCanvas) {
            val values = canvas.values
            val components = canvas.components
            inParts(canvas.coverage.size) { pixels ->
                when (components) {
                    COLORS -> for (pixel in pixels) applyRgbPixel(values, pixel * COLORS)
                    1 -> for (pixel in pixels) values[pixel] = applyLuminosity(values[pixel])
                    else -> for (pixel in pixels) {
                        val start = pixel * components
                        for (c in 0 until components) values[start + c] = applyLuminosity(values[start + c])
                    }
                }
            }
        }

        private fun applyRgbPixel(values: FloatArray, start: Int) {
            var r = values[start]
            var g = values[start + 1]
            var b = values[start + 2]
            var high = maxOf(r, g, b)
            var low = minOf(r, g, b)
            if (shiftHue) {
                val range = high - low
                if (range > 0f) {
                    val old = when (high) {
                        r -> (g - b) / range
                        g -> (b - r) / range + HUE_STEP
                        else -> (r - g) / range + BLUE_HUE_OFFSET
                    }
                    val turned = old + hueDelta
                    val halfSixths = SIXTHS * HALF
                    r = low + range * (HUE_STEP - abs((turned + halfSixths).mod(SIXTHS) - halfSixths)).coerceIn(0f, 1f)
                    g = low + range * (HUE_STEP - abs((turned - HUE_STEP + halfSixths).mod(SIXTHS) - halfSixths)).coerceIn(0f, 1f)
                    b = low + range * (HUE_STEP - abs((turned - BLUE_HUE_OFFSET + halfSixths).mod(SIXTHS) - halfSixths)).coerceIn(0f, 1f)
                    high = maxOf(r, g, b)
                    low = minOf(r, g, b)
                }
            }
            val lightness = (high + low) * HALF
            r = lightness + satScale * (r - lightness)
            g = lightness + satScale * (g - lightness)
            b = lightness + satScale * (b - lightness)
            values[start] = applyLuminosity(r)
            values[start + 1] = applyLuminosity(g)
            values[start + 2] = applyLuminosity(b)
        }

        private fun applyLuminosity(value: Float): Float {
            val lit = if (darken) value * lumFactor else value + (1f - value) * lumFactor
            return lit.coerceIn(0f, 1f)
        }
    }

    class Blur(private val intensity: Float) : SppFilter {
        override val isCoded: Boolean get() = false
        override val spreads: Boolean get() = true

        override suspend fun apply(canvas: SppCanvas) {
            val spread = SPREAD * intensity * canvas.width / REFERENCE
            if (spread <= 0f) return
            canvas.changePlanes { plane ->
                alongRows(plane, canvas.width, canvas.height, spread)
                alongRows(plane, canvas.height, canvas.width, spread, rowStep = 1, step = canvas.width)
            }
        }

        private suspend fun alongRows(plane: FloatArray, length: Int, rows: Int, spread: Float, rowStep: Int = length, step: Int = 1) {
            val weights = if (spread <= SMALL) weightsOf(spread) else null
            // Three plain averages after each other are as good as the curve itself, and much faster when it is wide.
            val reach = ((sqrt(4 * spread * spread + 1) - 1) / 2)
            (0 until rows).chunked(ROWS_TOGETHER).onAllCores { some ->
                var line = FloatArray(length)
                var next = FloatArray(length)
                for (row in some) {
                    val base = row * rowStep
                    if (step == 1) {
                        plane.copyInto(line, 0, base, base + length)
                    } else {
                        var p = base
                        for (i in 0 until length) {
                            line[i] = plane[p]
                            p += step
                        }
                    }
                    repeat(if (weights == null) PASSES else 1) {
                        if (weights == null) average(line, next, reach) else weigh(line, next, weights)
                        line = next.also { next = line }
                    }
                    if (step == 1) {
                        line.copyInto(plane, base)
                    } else {
                        var p = base
                        for (i in 0 until length) {
                            plane[p] = line[i]
                            p += step
                        }
                    }
                }
            }
        }

        private fun weightsOf(spread: Float): FloatArray {
            val raw = FloatArray(ceil(3 * spread).toInt() + 1) { exp(-it * it / (2 * spread * spread)) }
            val sum = 2 * raw.sum() - raw[0]
            return FloatArray(raw.size) { raw[it] / sum }
        }

        /** Textures repeat, so the pixels before the first are the last ones. */
        private fun weigh(line: FloatArray, into: FloatArray, weights: FloatArray) {
            val n = line.size
            val radius = weights.size - 1
            val w0 = weights[0]
            if (radius * 2 < n) {
                for (i in 0 until radius) {
                    var sum = line[i] * w0
                    for (k in 1..radius) sum += weights[k] * (line[(i - k).mod(n)] + line[i + k])
                    into[i] = sum
                }
                for (i in radius until n - radius) {
                    var sum = line[i] * w0
                    for (k in 1..radius) sum += weights[k] * (line[i - k] + line[i + k])
                    into[i] = sum
                }
                for (i in n - radius until n) {
                    var sum = line[i] * w0
                    for (k in 1..radius) sum += weights[k] * (line[i - k] + line[(i + k).mod(n)])
                    into[i] = sum
                }
            } else {
                for (i in 0 until n) {
                    var sum = line[i] * w0
                    for (k in 1..radius) sum += weights[k] * (line[(i - k).mod(n)] + line[(i + k).mod(n)])
                    into[i] = sum
                }
            }
        }

        /** The average of [reach] pixels to each side, where the outermost ones count in part. */
        private fun average(line: FloatArray, into: FloatArray, reach: Float) {
            val n = line.size
            val whole = floor(reach).toInt()
            val part = (reach - whole).toDouble()
            val inv = 1.0 / (2.0 * reach + 1.0)
            var sum = 0.0
            for (k in -whole..whole) sum += line[k.mod(n)]
            var leftPrev = (-whole - 1).mod(n)
            var leftOut = (-whole).mod(n)
            var rightIn = (whole + 1).mod(n)
            for (i in 0 until n) {
                val rightVal = line[rightIn]
                val ends = line[leftPrev] + rightVal
                into[i] = ((sum + part * ends) * inv).toFloat()
                sum += rightVal - line[leftOut]
                if (++leftPrev == n) leftPrev = 0
                if (++leftOut == n) leftOut = 0
                if (++rightIn == n) rightIn = 0
            }
        }
    }

    class DirectionalBlur(private val intensity: Float, private val turn: Float) : SppFilter {
        override val spreads: Boolean get() = true

        override suspend fun apply(canvas: SppCanvas) {
            val length = 2 * intensity * canvas.width / REFERENCE
            if (length <= 0f) return
            val steps = ceil(length).toInt().coerceAtMost(MAX_STEPS)
            val angle = turn * 2 * PI.toFloat()
            val stepX = cos(angle) * length / steps
            val stepY = sin(angle) * length / steps
            val readings = readingsOf(steps, stepX, stepY)
            val width = canvas.width
            val height = canvas.height
            val prepared = PreparedReadings(
                width = width,
                height = height,
                rights = IntArray(readings.size) { readings[it].right.mod(width) },
                downs = IntArray(readings.size) { readings[it].down },
                shares = FloatArray(readings.size) { readings[it].share },
            )
            canvas.changePlanes { plane ->
                val before = plane.copyOf()
                (0 until height).chunked(ROWS_TOGETHER).onAllCores { rows ->
                    val sums = FloatArray(width)
                    for (row in rows) blur(before, plane, sums, row, prepared)
                }
            }
        }

        /** A pixel that is so far away, and how much it counts. */
        private class Reading(val right: Int, val down: Int, val share: Float)

        private class PreparedReadings(val width: Int, val height: Int, val rights: IntArray, val downs: IntArray, val shares: FloatArray)

        /** What is read between pixels counts for the four around it. That is the same for all pixels, so it is only worked out once. */
        private fun readingsOf(steps: Int, stepX: Float, stepY: Float): List<Reading> {
            val shares = LinkedHashMap<Pair<Int, Int>, Float>()
            for (step in 0..steps) {
                val x = (step - steps / 2f) * stepX
                val y = (step - steps / 2f) * stepY
                val left = floor(x)
                val top = floor(y)
                val share = (if (step == 0 || step == steps) HALF else 1f) / steps

                fun add(right: Int, down: Int, part: Float) {
                    val at = left.toInt() + right to top.toInt() + down
                    if (part > 0f) shares[at] = (shares[at] ?: 0f) + part * share
                }
                add(0, 0, (1f - (x - left)) * (1f - (y - top)))
                add(1, 0, (x - left) * (1f - (y - top)))
                add(0, 1, (1f - (x - left)) * (y - top))
                add(1, 1, (x - left) * (y - top))
            }
            return shares.map { (at, share) -> Reading(at.first, at.second, share) }
        }

        /** Textures repeat, so a row that is read further to the right goes on with its beginning. */
        private fun blur(from: FloatArray, into: FloatArray, sums: FloatArray, row: Int, prepared: PreparedReadings) {
            val width = prepared.width
            val height = prepared.height
            val rights = prepared.rights
            val downs = prepared.downs
            val shares = prepared.shares
            sums.fill(0f)
            for (r in shares.indices) {
                val start = (row + downs[r]).mod(height) * width
                val right = rights[r]
                val share = shares[r]
                val split = width - right
                val srcA = start + right
                for (x in 0 until split) sums[x] += from[srcA + x] * share
                val srcB = start + right - width
                for (x in split until width) sums[x] += from[srcB + x] * share
            }
            sums.copyInto(into, row * width)
        }
    }

    class Sharpen(private val intensity: Float) : SppFilter {
        override suspend fun apply(canvas: SppCanvas) {
            val before = canvas.values.copyOf()
            val values = canvas.values
            val coverage = canvas.coverage
            val width = canvas.width
            val height = canvas.height
            val components = canvas.components
            (0 until height).chunked(ROWS_TOGETHER).onAllCores { rows ->
                for (y in rows) {
                    val row = y * width
                    val upRow = (if (y == 0) height - 1 else y - 1) * width
                    val downRow = (if (y + 1 == height) 0 else y + 1) * width
                    for (x in 0 until width) {
                        val pixel = row + x
                        if (coverage[pixel] <= 0f) continue
                        val right = row + if (x + 1 == width) 0 else x + 1
                        val left = row + if (x == 0) width - 1 else x - 1
                        val down = downRow + x
                        val up = upRow + x
                        val hasRight = coverage[right] > 0f
                        val hasLeft = coverage[left] > 0f
                        val hasDown = coverage[down] > 0f
                        val hasUp = coverage[up] > 0f
                        val base = pixel * components
                        val rBase = right * components
                        val lBase = left * components
                        val dBase = down * components
                        val uBase = up * components
                        for (c in 0 until components) {
                            val own = before[base + c]
                            var delta = 0f
                            // Unpainted neighbours have no value to differ in.
                            if (hasRight) delta += own - before[rBase + c]
                            if (hasLeft) delta += own - before[lBase + c]
                            if (hasDown) delta += own - before[dBase + c]
                            if (hasUp) delta += own - before[uBase + c]
                            values[base + c] = (own + intensity * delta).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val HALF = 0.5f
        private const val COLORS = 3
        private const val HUE_STEP = 2f
        private const val BLUE_HUE_OFFSET = 4f
        private const val SIXTHS = 6f

        /** The strength of a blur counts for a picture of this width. */
        private const val REFERENCE = 256f
        private const val SPREAD = 0.6f
        private const val SMALL = 3f
        private const val PASSES = 3
        private const val MAX_STEPS = 1_024
        private const val ROWS_TOGETHER = 32

        /** Null if it isn't known what the step does. */
        fun of(action: SppObject): SppFilter? {
            fun setting(name: String, usual: Float) = action.tweak(name)?.takeIf { it.isFinite() } ?: usual

            // How strong these are without a setting isn't known.
            val intensity = (action.tweak("Intensity") ?: action.tweak("intensity"))?.takeIf { it.isFinite() }?.coerceAtLeast(0f)
            return when (action.graphName) {
                "contrast_luminosity" ->
                    Contrast(setting("Contrast", 0f).coerceIn(-1f, 1f), setting("Luminosity", 0f).coerceIn(-1f, 1f))
                "hsl_perceptive" -> HueAndSaturation(setting("hue", HALF), setting("saturation", HALF), setting("luminosity", HALF))
                "blur" -> intensity?.let { Blur(it) }
                "blur_directional" -> intensity?.let { DirectionalBlur(it, setting("Angle", 0f)) }
                "sharpen" -> intensity?.let { Sharpen(it) }
                else -> null
            }
        }

        /** Whether the filter does the same as in the other program. */
        fun isExact(filter: SppFilter): Boolean = filter !is HueAndSaturation || filter.saturation <= HALF
    }
}

/** Gives [change] each component and at last the coverage as a plane of its own. Places count for as much as they are covered. */
private suspend inline fun SppCanvas.changePlanes(change: (FloatArray) -> Unit) {
    val weights = coverage.copyOf()
    change(coverage)
    if (components <= 0) return
    val plane = FloatArray(coverage.size)
    for (c in 0 until components) {
        forEachOnAllCores(plane.size) { plane[it] = values[it * components + c] * weights[it] }
        change(plane)
        forEachOnAllCores(plane.size) { if (coverage[it] > 0f) values[it * components + c] = plane[it] / coverage[it] }
    }
}

/** Applies [filter] in the measure that it works in, with [opacity] over what was there. */
internal suspend fun SppCanvas.apply(filter: SppFilter, isColor: Boolean, opacity: Float) {
    val before = if (opacity < 1f) values.copyOf() to coverage.copyOf() else null
    val coded = isColor && filter.isCoded
    if (coded) forEachOnAllCores(values.size) { values[it] = linearToSrgb(values[it]) }
    filter.apply(this)
    if (coded) forEachOnAllCores(values.size) { values[it] = srgbToLinear(values[it]) }
    if (isMask) forEachOnAllCores(values.size) { values[it] = values[it].coerceIn(0f, 1f) }
    if (before != null) {
        val (oldValues, oldCoverage) = before
        forEachOnAllCores(values.size) { values[it] = oldValues[it] + (values[it] - oldValues[it]) * opacity }
        forEachOnAllCores(coverage.size) { coverage[it] = oldCoverage[it] + (coverage[it] - oldCoverage[it]) * opacity }
    }
}
