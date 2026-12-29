package com.isycat.ditto3d.viewport

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PenPathTest {
    private val start = PenPoint(0f, 0f)

    private fun pathOf(points: List<PenPoint>, to: PenPoint) = PenPath().run {
        points.forEach(::add)
        take(start, to)
    }

    @Test
    fun straightDragNeedsNoPoints() {
        assertEquals(emptyList(), pathOf(List(16) { PenPoint(it * 5f, it * 2f) }, PenPoint(80f, 32f)))
    }

    @Test
    fun bendAndPressureChangeAreKept() {
        val corner = PenPoint(50f, 0f)
        assertEquals(listOf(corner), pathOf(listOf(PenPoint(25f, 0f), corner, PenPoint(50f, 25f)), PenPoint(50f, 50f)))
        val firm = PenPoint(50f, 0f, 0.2f)
        assertEquals(listOf(firm), pathOf(listOf(firm), PenPoint(100f, 0f)))
    }

    @Test
    fun fastPenStaysWithinCapacityAndKeepsTheCurve() {
        val turn = List(1000) { i ->
            val angle = 2 * PI * i / 1000
            PenPoint(100f - 100f * cos(angle).toFloat(), 100f * sin(angle).toFloat())
        }
        val kept = pathOf(turn, start)
        assertTrue(kept.size in 8..PenPath.CAPACITY, "${kept.size} points")
        assertTrue(kept.all { hypot(it.x - 100f, it.y) in 99f..101f })
        assertTrue(kept.any { it.x > 190f }, "The far side of the circle was lost")
    }

    @Test
    fun takingEmptiesThePath() {
        val path = PenPath()
        path.add(PenPoint(10f, 50f))
        assertEquals(1, path.take(start, PenPoint(20f, 0f)).size)
        assertEquals(emptyList(), path.take(start, PenPoint(20f, 0f)))
    }
}
