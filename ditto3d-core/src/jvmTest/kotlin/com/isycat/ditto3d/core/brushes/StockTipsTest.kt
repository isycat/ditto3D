package com.isycat.ditto3d.core.brushes

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StockTipsTest {
    @Test
    fun aDirtTipIsASolidSquareWithRaggedEdges() {
        val dirt = tip(DIRT)
        assertEquals(0.45, dirt.average(), 0.03)
        assertTrue(dirt.count { it in 0.05f..0.95f } < dirt.size / 20, "Nearly black and white")
        for (i in dirt.indices) if (away(i) < 0.4f) assertEquals(1f, dirt[i], "The middle is solid")
        val rim = dirt.indices.filter { away(it) in 0.97f..1f }
        assertTrue(rim.all { dirt[it] < 0.1f }, "The rim is free")
        assertTrue(dirt.indices.any { away(it) in 0.8f..0.95f && dirt[it] > 0.9f }, "Specks lie around it")
        val across = changes(dirt, 1)
        assertTrue(across > changes(dirt, SIZE) * 1.3, "Its splinters stand upright")
    }

    @Test
    fun theSettingsOfADirtTipChangeIt() {
        assertEquals(0.0, tip(DIRT, "hardness" to 0f).average())
        val soft = tip(DIRT, "hardness" to 0.5f).average()
        assertTrue(soft > 0.05 && soft < 0.3, "A soft one leaves streaks: $soft")
        val sizes = listOf(0f, 0.3f, 0.47f, 0.7f, 1f).map { tip(DIRT, "shape" to it).average() }
        assertEquals(sizes.sortedDescending(), sizes)
        assertTrue(tip(DIRT, "invert" to 0f).average() > tip(DIRT).average())
    }

    @Test
    fun scratchesAreAsDenseAsMeasured() {
        assertEquals(0.064, tip(SCRATCHES).average(), 0.008)
        assertEquals(0.0, tip(SCRATCHES, "hardness" to 0f).average())
        assertTrue(tip(SCRATCHES, "hardness" to 1f).average() > tip(SCRATCHES).average() * 1.4)
        assertTrue(tip(SCRATCHES, "number" to 30f).average() > tip(SCRATCHES).average() * 1.8)
        val upright = tip(SCRATCHES, "turnVariation" to 0f)
        val lying = tip(SCRATCHES, "turnVariation" to 0f, "turn" to 0.25f)
        assertTrue(changes(upright, 1) > changes(upright, SIZE) * 5)
        assertTrue(changes(lying, SIZE) > changes(lying, 1) * 5)
    }

    @Test
    fun scratchesFanOutUpwards() {
        val tuft = tip(SCRATCHES)

        /** Where the lines are on average between two heights, and how far they reach to both sides. */
        fun across(heights: ClosedFloatingPointRange<Float>): Pair<Double, Double> {
            val row = tuft.indices.filter { -place(it / SIZE) in heights }
            val weight = row.sumOf { tuft[it].toDouble() }
            val middle = row.sumOf { tuft[it].toDouble() * place(it % SIZE) } / weight
            return middle to sqrt(row.sumOf { tuft[it].toDouble() * (place(it % SIZE) - middle).pow(2) } / weight)
        }
        val (low, narrow) = across(-0.5f..-0.1f)
        val (high, wide) = across(0.4f..0.8f)
        assertTrue(high > low + 0.05, "They lean to the right: $low to $high")
        assertTrue(wide > narrow * 1.2, "They spread upwards: $narrow to $wide")
    }

    @Test
    fun aTipIsTheSameEveryTimeAndOthersAreUnknown() {
        assertContentEquals(tip(DIRT), tip(DIRT))
        assertNull(stockTip("alpha_of_no_one", emptyMap(), SIZE))
    }

    private fun tip(name: String, vararg settings: Pair<String, Float>) = assertNotNull(stockTip(name, mapOf(*settings), SIZE))

    private fun away(pixel: Int) = max(abs(place(pixel % SIZE)), abs(place(pixel / SIZE)))

    private fun place(step: Int) = (step * 2 + 1f) / SIZE - 1f

    /** How much the picture changes from each pixel to the one [step] further. */
    private fun changes(tip: FloatArray, step: Int) = (0 until tip.size - step).sumOf { abs(tip[it + step] - tip[it]).toDouble() }

    private companion object {
        const val SIZE = 256
        const val DIRT = "alpha_dirt_03"
        const val SCRATCHES = "alpha_scratches_01"
    }
}
