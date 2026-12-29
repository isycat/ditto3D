package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class SppGapsTest {
    private val width = 23
    private val height = 17

    private fun distance(one: Int, other: Int): Int {
        val x = one % width - other % width
        val y = one / width - other / width
        return x * x + y * y
    }

    @Test
    fun gapsShowTheNearestPixelOfAnIsland() {
        val random = Random(5)
        repeat(20) {
            val covered = BooleanArray(width * height) { random.nextInt(40) == 0 }
            val everything = BooleanArray(covered.size) { true }
            val sources = SppGaps(width, height, covered, everything).sources
            val island = covered.indices.filter { pixel ->
                covered.indices.any { covered[it] && maxOf(distance(pixel % width, it % width), distance(pixel / width, it / width)) <= 1 }
            }
            for (pixel in sources.indices) assertEquals(island.minOfOrNull { distance(pixel, it) } ?: 0, distance(pixel, sources[pixel]))
        }
    }

    @Test
    fun ofTwoTheUpperAndTheRightOneCount() {
        fun sourceBetween(one: Int, other: Int): Int {
            val covered = BooleanArray(width * height) { it == one || it == other }
            return SppGaps(width, height, covered, covered).sources[(one + other) / 2]
        }
        assertEquals(2 * width + 5, sourceBetween(2 * width + 5, 10 * width + 5))
        assertEquals(4 * width + 12, sourceBetween(4 * width + 2, 4 * width + 12))
    }

    @Test
    fun clearPixelsAreAsFarFromAnyGapAsTheySay() {
        val random = Random(7)
        repeat(20) {
            val covered = BooleanArray(width * height) { random.nextInt(4) > 0 }
            val gaps = SppGaps(width, height, covered, BooleanArray(covered.size) { random.nextInt(60) > 0 })
            for (pixel in covered.indices) {
                val x = pixel % width
                val y = pixel / width
                val toEdge = minOf(minOf(x, width - 1 - x), minOf(y, height - 1 - y)) + 1
                val toGap = covered.indices.filter {
                    gaps.sources[it] != it
                }.minOfOrNull { maxOf(abs(it % width - x), abs(it / width - y)) }
                assertEquals(minOf(toEdge, toGap ?: toEdge), gaps.clear[pixel].toInt())
            }
        }
    }

    @Test
    fun withoutAnyIslandNothingChanges() {
        val nothing = BooleanArray(width * height)
        assertEquals(nothing.indices.toList(), SppGaps(width, height, nothing, nothing).sources.toList())
    }
}
