package com.isycat.ditto3d.viewport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class TwoViewsTest {
    private val views = TwoViews("test")

    @Test
    fun theEntryIsForTheSmallView() {
        assertEquals("Model", views.entry("Graph", "Model").name)
        views.swapped = true
        assertEquals("Graph", views.entry("Graph", "Model").name)
        views.entry("Graph", "Model").onToggle()
        assertEquals(false, views.smallShown)
        views.reset()
        assertEquals(true, views.smallShown && !views.swapped)
    }

    @Test
    fun islandsAreEdgesThatTouch() {
        fun layout(vararg edges: Float) = UvOverlaySnapshot(edges, ByteArray(edges.size / 4), edges.size / 4)
        val triangle = floatArrayOf(0f, 0f, 1f, 0f, 1f, 0f, 1f, 1f, 1f, 1f, -0f, 0f)
        val apart = triangle.map { it + 2f }.toFloatArray()
        assertEquals(0, layout().islandCount())
        assertEquals(1, layout(*triangle).islandCount())
        assertEquals(2, layout(*triangle, *apart).islandCount())
        assertEquals(1, layout(*triangle, *apart, 1f, 1f, 2f, 2f).islandCount())
    }

    @Test
    fun onlyQuickPressesOnTheSameThingOpenIt() {
        val clock = TestTimeSource()
        val presses = QuickPresses(300.milliseconds, clock)
        fun press(on: Any?, after: Int): Boolean {
            clock += after.milliseconds
            return presses.isSecond(on)
        }
        assertEquals(listOf(false, true, false), listOf(press(1, 0), press(1, 200), press(1, 200)), "A third press starts over")
        assertEquals(listOf(false, false), listOf(press(2, 50), press(2, 400)), "Too slow")
        assertEquals(listOf(false, false, false), listOf(press(1, 50), press(null, 50), press(1, 50)), "Something else between")
    }
}
