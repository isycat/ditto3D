package com.isycat.ditto3d.viewport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class EdgeTallyTest {
    @Test
    fun theOutlineOfADenseGridIsFoundInNoTime() {
        val side = 700
        val outline = HashSet<Pair<Int, Int>>()
        val time = measureTime {
            val tally = EdgeTally()
            for (y in 0 until side) {
                for (x in 0 until side) {
                    val corner = y * (side + 1) + x
                    val above = corner + side + 1
                    tally.add(corner, corner + 1, above + 1)
                    tally.add(corner, above + 1, above)
                }
            }
            tally.forEachOnce { a, b -> outline += a to b }
        }
        assertEquals(side * 4, outline.size)
        assertTrue((0 to 1) in outline)
        assertTrue((0 to side + 1) in outline)
        // The HashMap from before needs hours for these 980,000 triangles.
        assertTrue(time < 10.seconds, "$time")
    }

    @Test
    fun anEdgeIsTheSameWhicheverWayRoundItIsUsed() {
        val tally = EdgeTally()
        tally.add(0, 1, 2)
        tally.add(2, 1, 3)
        val outline = buildList { tally.forEachOnce { a, b -> add(a to b) } }
        assertEquals(setOf(0 to 1, 0 to 2, 1 to 3, 2 to 3), outline.toSet())
    }
}
