package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.withSign

/**
 * One channel of a layer, or a mask, while it is being painted. Values are as in the file, with colors in linear light. Those of a mask
 * stay between 0 and 1.
 */
internal class SppCanvas(val width: Int, val height: Int, val components: Int, val isMask: Boolean = false) {
    val values = FloatArray(width * height * components)
    val coverage = FloatArray(width * height)

    fun fill(value: Float) {
        values.fill(value)
        coverage.fill(1f)
    }

    /** Puts [value] over what is there, as far as [amount] goes. */
    inline fun paint(pixel: Int, amount: Float, mode: SppBlend = SppBlend.Normal, value: (Int) -> Float) {
        if (amount <= 0f) return
        val before = coverage[pixel]
        val kept = before * (1f - amount)
        val after = amount + kept
        val invAfter = 1f / after
        val base = pixel * components
        for (c in 0 until components) {
            val at = base + c
            val new = value(c)
            // Where nothing is below, there is nothing to mix with.
            val mixed = if (mode == SppBlend.Normal) new else new * (1f - before) + mode.mix(values[at], new) * before
            values[at] = ((if (isMask) mixed.coerceIn(0f, 1f) else mixed) * amount + values[at] * kept) * invAfter
        }
        coverage[pixel] = after
    }

    fun erase(pixel: Int, amount: Float) {
        coverage[pixel] *= 1f - amount
    }

    fun paint(other: SppCanvas, opacity: Float, mode: SppBlend) {
        if (opacity <= 0f) return
        if (mode == SppBlend.Normal && !isMask) {
            paintNormalUnclamped(other, opacity)
            return
        }
        val otherCov = other.coverage
        val otherVals = other.values
        for (pixel in coverage.indices) {
            val amount = otherCov[pixel] * opacity
            if (amount <= 0f) continue
            val base = pixel * components
            paint(pixel, amount, mode) { otherVals[base + it] }
        }
    }

    private fun paintNormalUnclamped(other: SppCanvas, opacity: Float) {
        val otherCov = other.coverage
        val otherVals = other.values
        when (components) {
            1 -> for (pixel in coverage.indices) {
                val amount = otherCov[pixel] * opacity
                if (amount <= 0f) continue
                val kept = coverage[pixel] * (1f - amount)
                val after = amount + kept
                values[pixel] = (otherVals[pixel] * amount + values[pixel] * kept) / after
                coverage[pixel] = after
            }

            RGB -> for (pixel in coverage.indices) {
                val amount = otherCov[pixel] * opacity
                if (amount <= 0f) continue
                val kept = coverage[pixel] * (1f - amount)
                val after = amount + kept
                val invAfter = 1f / after
                val base = pixel * RGB
                values[base] = (otherVals[base] * amount + values[base] * kept) * invAfter
                values[base + 1] = (otherVals[base + 1] * amount + values[base + 1] * kept) * invAfter
                values[base + 2] = (otherVals[base + 2] * amount + values[base + 2] * kept) * invAfter
                coverage[pixel] = after
            }

            else -> for (pixel in coverage.indices) {
                val amount = otherCov[pixel] * opacity
                if (amount <= 0f) continue
                val kept = coverage[pixel] * (1f - amount)
                val after = amount + kept
                val invAfter = 1f / after
                val base = pixel * components
                for (c in 0 until components) {
                    val at = base + c
                    values[at] = (otherVals[at] * amount + values[at] * kept) * invAfter
                }
                coverage[pixel] = after
            }
        }
    }

    fun copy(): SppCanvas = SppCanvas(width, height, components, isMask).also {
        values.copyInto(it.values)
        coverage.copyInto(it.coverage)
    }

    /**
     * Reads the [color] at [u], [v] between the pixels, and returns how much is covered there. The texture repeats outside of its square,
     * and between the UV islands it looks as if it were filled with [gaps].
     */
    fun sample(u: Float, v: Float, color: FloatArray, gaps: SppGaps): Float {
        val x = u * width - HALF
        val y = (1f - v) * height - HALF
        val left = floor(x).toInt()
        val top = floor(y).toInt()
        val fx = x - left
        val fy = y - top
        val ox = 1f - fx
        val oy = 1f - fy
        val x0 = left.mod(width)
        val x1 = if (x0 + 1 == width) 0 else x0 + 1
        val y0 = top.mod(height)
        val y1 = if (y0 + 1 == height) 0 else y0 + 1
        val r0 = y0 * width
        val r1 = y1 * width
        val sources = gaps.sources
        val p00 = sources[r0 + x0]
        val p10 = sources[r0 + x1]
        val p01 = sources[r1 + x0]
        val p11 = sources[r1 + x1]
        val w00 = ox * oy * coverage[p00]
        val w10 = fx * oy * coverage[p10]
        val w01 = ox * fy * coverage[p01]
        val w11 = fx * fy * coverage[p11]
        val covered = w00 + w10 + w01 + w11
        if (covered > 0f) {
            val inv = 1f / covered
            when (components) {
                1 -> color[0] = (values[p00] * w00 + values[p10] * w10 + values[p01] * w01 + values[p11] * w11) * inv
                RGB -> {
                    val b00 = p00 * RGB
                    val b10 = p10 * RGB
                    val b01 = p01 * RGB
                    val b11 = p11 * RGB
                    color[0] = (values[b00] * w00 + values[b10] * w10 + values[b01] * w01 + values[b11] * w11) * inv
                    color[1] = (values[b00 + 1] * w00 + values[b10 + 1] * w10 + values[b01 + 1] * w01 + values[b11 + 1] * w11) * inv
                    color[2] = (values[b00 + 2] * w00 + values[b10 + 2] * w10 + values[b01 + 2] * w01 + values[b11 + 2] * w11) * inv
                }

                else -> {
                    val b00 = p00 * components
                    val b10 = p10 * components
                    val b01 = p01 * components
                    val b11 = p11 * components
                    for (c in 0 until components) {
                        color[c] = (values[b00 + c] * w00 + values[b10 + c] * w10 + values[b01 + c] * w01 + values[b11 + c] * w11) * inv
                    }
                }
            }
        } else {
            color.fill(0f)
        }
        return covered.coerceIn(0f, 1f)
    }

    /** Goes from what is there to [other], as far as [amount] says for each pixel. */
    inline fun approach(other: SppCanvas, amount: (Int) -> Float) {
        for (pixel in coverage.indices) approach(pixel, amount(pixel), other.coverage[pixel]) { other.values[pixel * components + it] }
    }

    /** Goes from what is on [pixel] to a [value] that covers [covered], as far as [amount] says. Nothing covered takes paint away. */
    inline fun approach(pixel: Int, amount: Float, covered: Float, value: (Int) -> Float) {
        val old = coverage[pixel] * (1f - amount)
        val new = covered * amount
        val total = old + new
        coverage[pixel] = total
        if (total <= 0f) return
        val inv = 1f / total
        val base = pixel * components
        for (c in 0 until components) {
            val at = base + c
            values[at] = (values[at] * old + value(c) * new) * inv
        }
    }

    /** Changes the values that are there. */
    fun adjust(levels: SppLevels) {
        when (components) {
            1 -> for (i in values.indices) values[i] = levels.of(values[i], 0)
            RGB -> {
                var i = 0
                while (i < values.size) {
                    values[i] = levels.of(values[i], 0)
                    values[i + 1] = levels.of(values[i + 1], 1)
                    values[i + 2] = levels.of(values[i + 2], 2)
                    i += RGB
                }
            }

            else -> {
                var i = 0
                while (i < values.size) {
                    for (c in 0 until components) values[i + c] = levels.of(values[i + c], c)
                    i += components
                }
            }
        }
    }

    /** Fills the space between the UV islands, so that no seams show. */
    fun fill(gaps: SppGaps) {
        val sources = gaps.sources
        when (components) {
            1 -> for (pixel in sources.indices) {
                val from = sources[pixel]
                if (from == pixel) continue
                coverage[pixel] = coverage[from]
                values[pixel] = values[from]
            }

            RGB -> for (pixel in sources.indices) {
                val from = sources[pixel]
                if (from == pixel) continue
                coverage[pixel] = coverage[from]
                val dst = pixel * RGB
                val src = from * RGB
                values[dst] = values[src]
                values[dst + 1] = values[src + 1]
                values[dst + 2] = values[src + 2]
            }

            else -> for (pixel in sources.indices) {
                val from = sources[pixel]
                if (from == pixel) continue
                coverage[pixel] = coverage[from]
                val dst = pixel * components
                val src = from * components
                for (c in 0 until components) values[dst + c] = values[src + c]
            }
        }
    }
}

/** What comes out where [new] lies over [below]. */
internal fun interface SppMix {
    fun of(below: Float, new: Float): Float
}

/** How a step inside of a layer or mask is mixed with those before it. The file knows them by their [code]. */
internal enum class SppBlend(val code: Int, private val mix: SppMix) {
    Normal(code = 2, SppMix { _, new -> new }),
    Replace(code = 1, SppMix { _, new -> new }),
    Darken(code = 3, SppMix { below, new -> minOf(below, new) }),
    Multiply(code = 4, SppMix { below, new -> below * new }),
    ColorBurn(code = 5, SppMix(::burn)),
    LinearBurn(code = 6, SppMix { below, new -> below + new - 1 }),
    Lighten(code = 7, SppMix { below, new -> maxOf(below, new) }),
    Screen(code = 8, SppMix { below, new -> below + new - below * new }),
    ColorDodge(code = 9, SppMix(::dodge)),
    Add(code = 10, SppMix { below, new -> below + new }),
    Overlay(code = 11, SppMix { below, new -> hardLight(new, below) }),
    SoftLight(code = 12, SppMix(::softLight)),
    HardLight(code = 13, SppMix(::hardLight)),
    VividLight(code = 14, SppMix { below, new -> if (new < HALF) burn(below, 2 * new) else dodge(below, 2 * new - 1) }),
    LinearLight(code = 15, SppMix { below, new -> (below + 2 * new - 1).coerceIn(0f, 1f) }),
    PinLight(code = 16, SppMix { below, new -> if (new < HALF) minOf(below, 2 * new) else maxOf(below, 2 * new - 1) }),
    Difference(code = 17, SppMix { below, new -> abs(below - new) }),
    Exclusion(code = 18, SppMix { below, new -> below + new - 2 * below * new }),
    Divide(code = 23, SppMix(::divide)),
    InverseDivide(code = 24, SppMix { below, new -> divide(new, below) }),
    Subtract(code = 29, SppMix { below, new -> below - new }),
    InverseSubtract(code = 30, SppMix { below, new -> new - below }),
    SignedAdd(code = 31, SppMix { below, new -> below + 2 * new - 1 }),
    ;

    fun mix(below: Float, new: Float): Float = mix.of(below, new)

    companion object {
        private val byCode = entries.associateBy { it.code }

        fun of(code: Int): SppBlend? = byCode[code]
    }
}

private const val HALF = 0.5f
private const val RGB = 3

private fun divide(a: Float, b: Float): Float = if (b == 0f) 1f else (a / b).coerceIn(0f, 1f)

private fun burn(below: Float, new: Float): Float = if (new <= 0f) 0f else (1 - (1 - below) / new).coerceIn(0f, 1f)

private fun dodge(below: Float, new: Float): Float = if (new >= 1f) 1f else (below / (1 - new)).coerceIn(0f, 1f)

private fun hardLight(below: Float, new: Float): Float = if (new < HALF) 2 * below * new else 1 - 2 * (1 - below) * (1 - new)

private fun softLight(below: Float, new: Float): Float = if (new < HALF) {
    2 * below * new + below * below * (1 - 2 * new)
} else {
    sqrt(maxOf(below, 0f)) * (2 * new - 1) + 2 * below * (1 - new)
}

/** Stretches the values between two limits, and bends them on the way. */
internal class SppLevels(from: SppObject?) {
    private val lowest = numbers(from, "inputMinimum", 0f)
    private val highest = numbers(from, "inputMaximum", 1f)
    private val gamma = numbers(from, "gamma", 1f)
    private val start = numbers(from, "outputMinimum", 0f)
    private val end = numbers(from, "outputMaximum", 1f)
    private val invWidth = FloatArray(COLORS) {
        val w = highest[it] - lowest[it]
        if (w == 0f) 0f else 1f / w
    }
    private val outSpan = FloatArray(COLORS) { end[it] - start[it] }
    private val unitGamma = BooleanArray(COLORS) { gamma[it] == 1f }
    private val isLimited = (from?.int("clamp") ?: 0) != 0

    /** Red, green and blue have numbers of their own, for colors in linear light. A single gray has those of the first [component]. */
    fun of(value: Float, component: Int): Float {
        val iw = invWidth[component]
        val part = if (iw == 0f) (if (value > lowest[component]) 1f else 0f) else (value - lowest[component]) * iw
        val limited = if (isLimited) part.coerceIn(0f, 1f) else part
        val curved = if (unitGamma[component]) limited else abs(limited).pow(gamma[component]).withSign(limited)
        val result = start[component] + outSpan[component] * curved
        return if (result.isFinite()) result.coerceIn(0f, 1f) else 0f
    }

    private fun numbers(from: SppObject?, field: String, usual: Float): FloatArray {
        val found = from?.floats(field)
        return FloatArray(COLORS) { (found?.getOrNull(it) ?: found?.firstOrNull())?.takeIf(Float::isFinite) ?: usual }
    }

    private companion object {
        const val COLORS = 3
    }
}
