package com.isycat.ditto3d.core.exchange.spp

/**
 * Works out how bright and how strong pictures and materials are on average that a project only names. The layers are mixed at a small
 * size, once with each of them black and once white, and the finished channels tell what lies between.
 */
internal class SppEstimate(private val comparison: SppComparison) {
    private val finished = comparison.finished
    private val guesses = comparison.guesses

    suspend fun make(layers: List<SppObject>) {
        var look = comparison.lookAt(layers)
        val missing = comparison.stack.guessed.groupBy { it.source }.toList().take(MOST)
        // What one of them takes on changes what is left for the others.
        repeat(MOST_ROUNDS) {
            val before = look.far
            for ((source, asked) in missing) look = improve(layers, source, asked, look)
            if (look.far >= before * SETTLED) return
        }
    }

    /** Changes the guesses for one [source] if that brings the layers nearer to the finished channels than they are [now]. */
    private suspend fun improve(layers: List<SppObject>, source: SppObject, asked: List<SppGuesses.Asked>, now: SppLook): SppLook {
        val before = asked.associateWith { guesses[it] }

        fun guess(value: (SppGuesses.Asked) -> FloatArray?) {
            asked.forEach { guesses[it] = value(it) }
            comparison.stack.forget(source)
        }
        guess { FloatArray(componentsOf(it.channel)) }
        val black = comparison.stack.show(layers)
        guess { all -> FloatArray(componentsOf(all.channel)) { 1f } }
        val white = comparison.stack.show(layers)
        guess { between(it.channel, black, white, now.shown) ?: before[it] }
        val after = comparison.lookAt(layers)
        if (after.far < now.far) return after
        guess { before[it] }
        return now
    }

    /** Where the finished channels lie between [black] and [white]: for each color of [channel], or in all of them for a mask. */
    private fun between(
        channel: SppChannel?,
        black: Map<SppChannel, SppCanvas>,
        white: Map<SppChannel, SppCanvas>,
        now: Map<SppChannel, SppCanvas>,
    ): FloatArray? {
        val parts = List(componentsOf(channel)) { Part() }
        for ((each, _) in finished) {
            if (channel != null && channel !== each) continue
            addChannel(each, black.getValue(each).values, white.getValue(each).values, now.getValue(each).values, parts)
        }
        return if (parts.all { it.isKnown }) FloatArray(parts.size) { parts[it].value } else null
    }

    private fun addChannel(each: SppChannel, from: FloatArray, to: FloatArray, found: FloatArray, parts: List<Part>) {
        val values = finished.getValue(each)
        val pixelCount = comparison.sources.size
        val singlePart = parts.size == 1
        val comps = each.target.components
        for (pixel in 0 until pixelCount) {
            if (!comparison.isOnIsland(pixel)) continue
            val base = pixel * comps
            for (c in 0 until comps) {
                val at = base + c
                val steepness = comparison.steepness(each, values[at], found[at])
                val part = if (singlePart) parts[0] else parts[c]
                part.add((values[at] - from[at]) * steepness, (to[at] - from[at]) * steepness)
            }
        }
    }

    private class Part {
        private var both = 0.0
        private var whole = 0.0
        val isKnown: Boolean get() = whole > LEAST
        val value: Float get() = (both / whole).coerceIn(0.0, 1.0).toFloat()

        fun add(finished: Float, white: Float) {
            both += finished.toDouble() * white
            whole += white.toDouble() * white
        }
    }

    companion object {
        const val SIZE = 256
        private const val MOST_ROUNDS = 8

        /** Another round is worth it while each takes away a hundredth of the difference. */
        private const val SETTLED = 0.99
        private const val MOST = 32
        private const val LEAST = 1e-3
    }
}
