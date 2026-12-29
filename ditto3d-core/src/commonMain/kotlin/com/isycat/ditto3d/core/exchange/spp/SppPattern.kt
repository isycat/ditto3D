package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.processorCores
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.sqrt

/** How strong something is at each place of the texture, on pixels of its own size. */
internal class SppPattern(val width: Int, val height: Int, val values: FloatArray) {
    /** Hands out what each pixel of a texture with another size shows, between the pixels. */
    inline fun eachPixelOf(ofWidth: Int, ofHeight: Int, use: (pixel: Int, strength: Float) -> Unit) {
        val between = SppBetween(width, height)
        val scaleX = width.toFloat() / ofWidth
        val scaleY = height.toFloat() / ofHeight
        var pixel = 0
        for (y in 0 until ofHeight) {
            between.setRow(y, scaleY)
            for (x in 0 until ofWidth) {
                between.setColumn(x, scaleX)
                use(pixel++, between.readSingle(values))
            }
        }
    }
}

/** Reads things that are [width] by [height] pixels large at places between the pixels. */
internal class SppBetween(private val width: Int, private val height: Int) {
    private val lastX = width - 1
    private val lastY = height - 1
    private var above = 0
    private var below = 0
    private var upperLeft = 0
    private var upperRight = 0
    private var lowerLeft = 0
    private var lowerRight = 0
    private var right = 0f
    private var lower = 0f

    /** Moves vertically to row [y] using precomputed [scaleY] = `height / ofHeight`. */
    fun setRow(y: Int, scaleY: Float) {
        val atY = (y + HALF) * scaleY - HALF
        val row = floor(atY).toInt()
        above = row.coerceIn(0, lastY) * width
        below = (row + 1).coerceIn(0, lastY) * width
        lower = atY - row
    }

    /** Moves horizontally to column [x] using precomputed [scaleX] = `width / ofWidth`. */
    fun setColumn(x: Int, scaleX: Float) {
        val atX = (x + HALF) * scaleX - HALF
        val column = floor(atX).toInt()
        val left = column.coerceIn(0, lastX)
        val next = (column + 1).coerceIn(0, lastX)
        right = atX - column
        upperLeft = above + left
        upperRight = above + next
        lowerLeft = below + left
        lowerRight = below + next
    }

    /** Single-component bilinear sample at the current position. */
    fun readSingle(from: FloatArray): Float {
        val first = from[upperLeft]
        val third = from[lowerLeft]
        val upper = first + (from[upperRight] - first) * right
        val under = third + (from[lowerRight] - third) * right
        return upper + (under - upper) * lower
    }

    /** One of the [components] of [from] at the place where this is. */
    fun read(from: FloatArray, components: Int, component: Int): Float {
        val first = from[upperLeft * components + component]
        val third = from[lowerLeft * components + component]
        val upper = first + (from[upperRight * components + component] - first) * right
        val under = third + (from[lowerRight * components + component] - third) * right
        return upper + (under - upper) * lower
    }

    private companion object {
        const val HALF = 0.5f
    }
}

/**
 * Works out the patterns that fill masks and that a project only names, such as grunge. Where such a mask decides between two looks, the
 * finished channels tell how strong it is there. Everywhere else it has its average.
 */
internal class SppPatterns(private val comparison: SppComparison, private val layers: List<SppObject>) {
    private val guesses = comparison.guesses
    private val finished = comparison.finished
    private val pixels = comparison.width * comparison.height

    /** What each pattern changes in the finished channels, for those that were found. */
    private val leverages = LinkedHashMap<SppObject, Map<SppChannel, FloatArray>>()

    /** The look without any patterns, which shows where other layers have details of their own. */
    private var plain: SppLook? = null

    /** The missing sources that fill masks. */
    private fun missing(): List<SppObject> =
        comparison.stack.guessed.filter { it.channel == null && it.source in guesses.fills }.map { it.source }.distinct().take(MOST)

    /** Returns whether any pattern was found. */
    suspend fun find(): Boolean {
        var look = comparison.lookAt(layers)
        plain = look
        // Only a look at the layers tells what is missing in them.
        val missing = missing()
        // The mask can have levels after the pattern, and several patterns can lie above each other, so that one try isn't enough.
        repeat(ROUNDS) {
            val before = look.far
            for (source in missing) look = improve(source, look)
            if (look.far >= before * SETTLED) return leverages.isNotEmpty()
        }
        return leverages.isNotEmpty()
    }

    private suspend fun show(source: SppObject, value: SppPattern?) {
        guesses.setPattern(source, value)
        comparison.stack.forget(source)
    }

    private suspend fun improve(source: SppObject, now: SppLook): SppLook {
        val before = guesses.findPattern(source)
        val asked = SppGuesses.Asked(source, channel = null)
        val average = guesses[asked]?.first() ?: UNKNOWN
        show(source, SppPattern(1, 1, floatArrayOf(0f)))
        val black = comparison.stack.show(layers)
        show(source, SppPattern(1, 1, floatArrayOf(1f)))
        val white = comparison.stack.show(layers)
        val leverage = finished.keys.associateWith { channel ->
            val from = black.getValue(channel).values
            val to = white.getValue(channel).values
            FloatArray(from.size) { to[it] - from[it] }
        }
        // Without a guess, the mask was left out so far, which says nothing about the pattern.
        val start = if (before == null && guesses[asked] == null) {
            show(source, SppPattern(1, 1, floatArrayOf(average)))
            comparison.lookAt(layers)
        } else {
            now
        }
        val strengths = strengths(leverage, start) { before?.values?.get(it) ?: average }
        show(source, SppPattern(comparison.width, comparison.height, FloatArray(pixels) { strengths[comparison.sources[it]] }))
        val after = comparison.lookAt(layers)
        val isNearer = after.far < now.far
        // One that is right on average already can still have details that are too fine for the small size.
        if (isNearer || guesses[asked] != null) leverages[source] = leverage
        if (!isNearer) show(source, before)
        return if (isNearer) after else now
    }

    /** The strengths that take away what [now] lacks. Where a pattern hardly changes anything, it gets the average of the other places. */
    private fun strengths(leverage: Map<SppChannel, FloatArray>, now: SppLook, old: (pixel: Int) -> Float): FloatArray {
        val both = FloatArray(pixels)
        val whole = FloatArray(pixels)
        for ((channel, change) in leverage) {
            val values = finished.getValue(channel)
            val shown = now.shown.getValue(channel).values
            val comps = channel.target.components
            for (pixel in 0 until pixels) {
                val base = pixel * comps
                var addBoth = 0f
                var addWhole = 0f
                for (c in 0 until comps) {
                    val at = base + c
                    val v = values[at]
                    val s = shown[at]
                    val steepness = comparison.steepness(channel, v, s)
                    val changed = change[at] * steepness
                    addBoth += (v - s) * steepness * changed
                    addWhole += changed * changed
                }
                both[pixel] += addBoth
                whole[pixel] += addWhole
            }
        }
        var sum = 0.0
        var trusted = 0.0
        val strengths = FloatArray(pixels) { pixel ->
            val strength = (old(pixel) + if (whole[pixel] > 0f) both[pixel] / whole[pixel] else 0f).coerceIn(0f, 1f)
            val trust = whole[pixel] / (whole[pixel] + NOISE)
            if (comparison.isOnIsland(pixel)) {
                sum += strength * trust
                trusted += trust
            }
            strength
        }
        val average = if (trusted > 0.0) (sum / trusted).toFloat() else return strengths
        return FloatArray(pixels) { average + (strengths[it] - average) * whole[it] / (whole[it] + NOISE) }
    }

    /**
     * Gives the patterns the details of the finished channels in [large], with [width] by [height] pixels. The layers were only mixed at
     * a small size, so this leaves out places where they have edges of their own.
     */
    suspend fun refine(large: Map<SppChannel, FloatArray>, width: Int, height: Int) {
        val quiet = quietness()
        val coarse = leverages.map { (source, leverage) ->
            val asked = SppGuesses.Asked(source, channel = null)
            val known = guesses[asked]?.first()
            val small = guesses.findPattern(source)?.values ?: FloatArray(pixels) { checkNotNull(known) }
            if (known == null) guesses[asked] = floatArrayOf(small.average().toFloat())
            Coarse(source, small, large.keys.map { leverage.getValue(it) }, FloatArray(width * height))
        }
        val channels = large.keys.toList()
        coroutineScope {
            for (first in 0 until processorCores) {
                launch {
                    val rows = Rows(channels, large.values.toList(), quiet, coarse, width, height)
                    for (y in first until height step processorCores) rows.refine(y)
                }
            }
        }
        for (each in coarse) guesses.setPattern(each.source, SppPattern(width, height, each.refined))
    }

    /** A pattern at the small size, with what it [changes] in each channel, and the [refined] one that it becomes. */
    private class Coarse(val source: SppObject, val values: FloatArray, val changes: List<FloatArray>, val refined: FloatArray)

    /** Refines the patterns row by row. Each processor core has one of its own. */
    private inner class Rows(
        private val channels: List<SppChannel>,
        private val large: List<FloatArray>,
        private val quiet: FloatArray,
        private val coarse: List<Coarse>,
        private val width: Int,
        private val height: Int,
    ) {
        private val smooth = channels.map { finished.getValue(it) }
        private val between = SppBetween(comparison.width, comparison.height)
        private val scaleX = comparison.width.toFloat() / width
        private val scaleY = comparison.height.toFloat() / height
        private val both = FloatArray(coarse.size)
        private val whole = FloatArray(coarse.size)

        // Several patterns in the same place share the details.
        private val share = 1f / coarse.size

        fun refine(y: Int) {
            between.setRow(y, scaleY)
            val rowBase = y * width
            for (x in 0 until width) {
                val pixel = rowBase + x
                between.setColumn(x, scaleX)
                both.fill(0f)
                whole.fill(NOISE)
                for (channel in channels.indices) weigh(channel, pixel)
                val part = between.readSingle(quiet) * share
                for (i in coarse.indices) {
                    val pattern = coarse[i]
                    pattern.refined[pixel] = (between.readSingle(pattern.values) + part * both[i] / whole[i]).coerceIn(0f, 1f)
                }
            }
        }

        /** Adds what the detail in a channel says about each pattern. */
        private fun weigh(channel: Int, pixel: Int) {
            val components = channels[channel].target.components
            for (c in 0 until components) {
                val seen = large[channel][pixel * components + c]
                val around = between.read(smooth[channel], components, c)
                val steepness = comparison.steepness(channels[channel], seen, around)
                val weight = steepness * steepness
                for (i in coarse.indices) {
                    val change = between.read(coarse[i].changes[channel], components, c)
                    both[i] += (seen - around) * change * weight
                    whole[i] += change * change * weight
                }
            }
        }
    }

    /** From 1 where the layers are smooth without the patterns, to 0 at their edges. */
    private fun quietness(): FloatArray {
        val shown = checkNotNull(plain).shown
        val w = comparison.width
        val h = comparison.height
        val lastX = w - 1
        val lastY = h - 1
        val invEdge = 1f / EDGE
        val out = FloatArray(pixels)
        var pixel = 0
        for (y in 0 until h) {
            val belowOffset = if (y == lastY) 0 else w
            for (x in 0 until w) {
                val right = if (x == lastX) pixel else pixel + 1
                val edge = edgeEnergy(shown, pixel, right, pixel + belowOffset)
                out[pixel] = 1f / (1f + sqrt(edge) * invEdge)
                pixel++
            }
        }
        return out
    }

    private fun edgeEnergy(shown: Map<SppChannel, SppCanvas>, pixel: Int, right: Int, below: Int): Float {
        var edge = 0f
        for ((channel, canvas) in shown) {
            val comps = canvas.components
            val values = canvas.values
            val pBase = pixel * comps
            val rBase = right * comps
            val bBase = below * comps
            for (c in 0 until channel.target.components) {
                val here = comparison.seen(channel, values[pBase + c])
                val dRight = comparison.seen(channel, values[rBase + c]) - here
                val dBelow = comparison.seen(channel, values[bBase + c]) - here
                edge += dRight * dRight + dBelow * dBelow
            }
        }
        return edge
    }

    companion object {
        /** The most pixels that a side of a pattern has. */
        const val SIZE = 2048
        private const val ROUNDS = 4
        private const val SETTLED = 0.98
        private const val MOST = 8
        private const val UNKNOWN = 0.5f

        /** Where a pattern changes the look by no more than a few steps of 8 bits, it can't be read from it. */
        private const val NOISE = 4e-4f

        /** A step from one pixel to the next, in what is seen, that counts as half an edge. */
        private const val EDGE = 0.05f
    }
}
