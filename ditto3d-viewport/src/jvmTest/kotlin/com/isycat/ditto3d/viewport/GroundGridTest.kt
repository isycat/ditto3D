package com.isycat.ditto3d.viewport

import com.isycat.compose.ditto.GridLook
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.lookingAt
import com.isycat.ditto3d.core.orbitAbout
import com.isycat.ditto3d.core.zoomToward
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GroundGridTest {
    private val start = OrbitCamera(target = Vec3(0f, 1f, 0f), pitchRad = 1.2f, distance = 6.2f)

    private fun grid(camera: OrbitCamera) = GroundGrid(camera, 1280, 800).let { it.minorStep to it.reach }

    @Test
    fun turningNeverChangesTheGrid() {
        val pivot = Vec3(0.4f, 1.5f, -0.3f)
        for (projection in ProjectionMode.entries) {
            var camera = start.copy(projection = projection)
            val before = grid(camera)
            repeat(150) { step ->
                camera = camera.orbitAbout(pivot, 0.03f, -0.016f)
                assertEquals(before, grid(camera), "$projection, step $step")
            }
            assertTrue(camera.pitchRad < -1f, "the camera went from above to below")
        }
    }

    @Test
    fun lettingGoOfATurnKeepsTheGrid() {
        val camera = start.copy(projection = ProjectionMode.Perspective)
        val after = camera.lookingAt(camera.eye + camera.forward() * 60f)
        assertEquals(60f, after.distance, 0.01f)
        assertEquals(grid(camera), grid(after))
    }

    @Test
    fun zoomingMakesItFinerAndCoarser() {
        val (step, _) = grid(start)
        assertTrue(grid(start.zoom(0.1f)).first < step)
        assertTrue(grid(start.zoom(10f)).first > step)
        assertTrue(grid(start.zoomToward(10f, 0.5f, 0.5f, 1.6f)).first > step)
        assertNotEquals(grid(start).second, grid(start.zoom(1.05f)).second)
    }

    @Test
    fun linesStandAsFarApartOnAFinerScreen() {
        fun step(scale: Int) = GroundGrid(start, 1280 * scale, 800 * scale, scale.toFloat()).minorStep
        assertEquals(step(1), step(2))
        assertEquals(step(1), step(3))
    }

    @Test
    fun itLooksAsInEveryApp() {
        val first = gridStyle(GridLook.OPACITY, 1f)
        val written = ViewportPalette.grid
        for ((shared, own) in listOf(first.line to written.line, first.axisX to written.axisX, first.axisZ to written.axisZ)) {
            assertEquals(shared.copy(alpha = 1f), own.copy(alpha = 1f))
            assertEquals(shared.alpha, own.alpha, 0.005f)
        }
        assertEquals(0f, gridStyle(0f, 1f).line.alpha, "Nothing is drawn at 0%")
        assertEquals(1f, gridStyle(1f, 1f).axisX.alpha, "Solid at 100%")
    }
}
