package com.isycat.ditto3d.core.brushes

import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StockPatternsTest {
    @Test
    fun spongeBlotsAndDropsAreAsDenseAsMeasured() {
        val sponge = assertNotNull(stockPicture("Kyle Brush Presets alpha 41", SIZE))
        assertEquals(0.08, sponge.average(), 0.01)
        assertEquals(0.79, share(sponge) { it < 0.02f }, 0.06)
        val drops = assertNotNull(stockPicture("Kyle Brush Presets alpha 50", SIZE))
        assertEquals(0.02, drops.average(), 0.006)
        assertEquals(0.97, share(drops) { it < 0.02f }, 0.02)
    }

    @Test
    fun barkHasLongPiecesOfManyShades() {
        val bark = assertNotNull(stockSurface("stylized_wood_bark", SIZE))
        val average = bark.color.average()
        val shades = bark.color.sorted()
        listOf(0.05 to 0.31, 0.25 to 0.58, 0.5 to 0.91, 0.75 to 1.32, 0.95 to 2.04).forEach { (place, expected) ->
            assertEquals(expected, shades[(place * shades.size).toInt()] / average, 0.1, "Shade at $place")
        }
        val heights = bark.height.sorted()
        assertEquals(0.38f, heights[heights.size / 20], 0.04f)
        assertEquals(0.5f, heights[heights.size / 2], 0.02f)
        assertEquals(0.74f, heights[heights.size * 19 / 20], 0.04f)
        assertTrue(changes(bark.color, 1) > changes(bark.color, SIZE) * 2, "The plates stand upright")
        assertRepeats(bark.color)
    }

    @Test
    fun theSettingsOfAScrapedPatternChangeIt() {
        val usual = scraped()
        assertRepeats(usual)
        assertTrue(scraped("balance" to 0.7f).average() > usual.average() + 0.1)
        val hard = scraped("contrast" to 1f)
        assertTrue(share(hard) { it in 0.05f..0.95f } < 0.05)
        assertEquals(1 - usual.average(), scraped("invert" to 1f).average(), 0.001)
        assertTrue(!scraped("rotation_variation" to 0f).contentEquals(usual))
    }

    @Test
    fun burntConcreteIsBrightWithHardFlecks() {
        val concrete = scraped("balance" to 0.59f, "contrast" to 0.82f)
        assertEquals(0.31, share(concrete) { it < 0.5f }, 0.04)
        assertTrue(share(concrete) { it >= 1f } > 0.4, "Most of the ground is even")
    }

    @Test
    fun othersAreUnknown() {
        assertNull(stockPicture("nobody", SIZE))
        assertNull(stockSurface("nobody", SIZE))
        assertNull(stockPattern("nobody", emptyMap()))
    }

    private fun scraped(vararg settings: Pair<String, Float>): FloatArray {
        val pattern = assertNotNull(stockPattern("grunge_concrete_burnt", mapOf(*settings)))
        return runBlocking { pattern.draw(SIZE) }
    }

    private fun share(picture: FloatArray, isMeant: (Float) -> Boolean) = picture.count(isMeant) / picture.size.toDouble()

    /** The last column goes on in the first one, and the last row in the first one. */
    private fun assertRepeats(picture: FloatArray) {
        val overSide = (0 until SIZE).map { abs(picture[it * SIZE] - picture[it * SIZE + SIZE - 1]) }.average()
        val overEnd = (0 until SIZE).map { abs(picture[it] - picture[(SIZE - 1) * SIZE + it]) }.average()
        assertTrue(overSide < changes(picture, 1) * 1.6, "Seam at the side: $overSide")
        assertTrue(overEnd < changes(picture, SIZE) * 1.6, "Seam at the end: $overEnd")
    }

    private fun changes(picture: FloatArray, step: Int) =
        (0 until SIZE * (SIZE - 1)).filter { step != 1 || it % SIZE < SIZE - 1 }.map { abs(picture[it + step] - picture[it]) }.average()

    private companion object {
        const val SIZE = 512
    }
}
