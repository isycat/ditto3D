package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.abs

/** The layers as they come out with some guesses, and how [far] away from the finished channels that is. */
internal class SppLook(val shown: Map<SppChannel, SppCanvas>, val far: Double)

/** Holds the layers of a texture set at a small size against its [finished] channels. */
internal class SppComparison(
    /** A small version of the texture set. */
    private val place: SppWorkplace,
    val finished: Map<SppChannel, FloatArray>,
    everyLayer: Map<Long, SppObject>,
) {
    val stack = SppStack(place, finished.keys.toList(), everyLayer)
    val guesses: SppGuesses get() = place.guesses
    val width: Int get() = place.width
    val height: Int get() = place.height

    /** For each pixel the one that it shows, which is another one between the UV islands. */
    val sources: IntArray = place.gapSources()

    fun isOnIsland(pixel: Int): Boolean = sources[pixel] == pixel

    suspend fun lookAt(layers: List<SppObject>): SppLook {
        val shown = stack.show(layers)
        var far = 0.0
        val pixelCount = sources.size
        for ((channel, values) in finished) {
            val found = shown.getValue(channel).values
            val comps = channel.target.components
            for (pixel in 0 until pixelCount) {
                if (!isOnIsland(pixel)) continue
                val base = pixel * comps
                for (c in 0 until comps) {
                    val at = base + c
                    val away = (seen(channel, values[at]) - seen(channel, found[at])).toDouble()
                    far += away * away
                }
            }
        }
        return SppLook(shown, far)
    }

    /** The part of the surface where [layers] show no paint in [channel], although the finished one is clearly different there. */
    suspend fun bareShare(layers: List<SppObject>, channel: SppChannel): Float {
        val found = stack.show(layers).getValue(channel).values
        val values = finished.getValue(channel)
        val components = channel.target.components
        val unpaintedSeen = FloatArray(components) { seen(channel, channel.unpainted(it)) }
        var islandCount = 0
        var bareCount = 0
        for (pixel in sources.indices) {
            if (!isOnIsland(pixel)) continue
            islandCount++
            if (isBarePixel(channel, found, values, unpaintedSeen, pixel * components)) bareCount++
        }
        return if (islandCount == 0) 0f else bareCount.toFloat() / islandCount
    }

    private fun isBarePixel(channel: SppChannel, found: FloatArray, values: FloatArray, unpaintedSeen: FloatArray, base: Int): Boolean {
        var maxFromUnpainted = 0f
        var maxFromFinished = 0f
        for (c in unpaintedSeen.indices) {
            val shownSeen = seen(channel, found[base + c])
            maxFromUnpainted = maxOf(maxFromUnpainted, abs(shownSeen - unpaintedSeen[c]))
            maxFromFinished = maxOf(maxFromFinished, abs(shownSeen - seen(channel, values[base + c])))
        }
        return maxFromUnpainted < STEP && maxFromFinished > CLEAR
    }

    /** Colors count as they are in sRGB, where dark ones are as far apart as they look. */
    fun seen(channel: SppChannel, value: Float): Float = if (channel.reading == SppReading.Color) toSrgb(value) else value

    /** How much further apart [one] and [other] are where they are [seen]. */
    fun steepness(channel: SppChannel, one: Float, other: Float): Float {
        if (channel.reading != SppReading.Color) return 1f
        val from = minOf(one, other).coerceIn(0f, 1f - STEP)
        val to = maxOf(one, other).coerceIn(from + STEP, 1f)
        return (toSrgb(to) - toSrgb(from)) / (to - from)
    }

    private companion object {
        private const val SHADES = 8192
        private val srgb = FloatArray(SHADES + 2) { linearToSrgb(it.toFloat() / SHADES) }

        /** Reads from a table, as the exact way takes most of the time. */
        fun toSrgb(value: Float): Float {
            if (value !in 0f..1f) return linearToSrgb(value)
            val at = value * SHADES
            val before = at.toInt()
            return srgb[before] + (srgb[before + 1] - srgb[before]) * (at - before)
        }

        const val STEP = 0.004f
        const val CLEAR = 0.05f
    }
}
