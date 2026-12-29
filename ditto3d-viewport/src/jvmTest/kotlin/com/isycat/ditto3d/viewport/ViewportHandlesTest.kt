package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Seen from the front, X goes right, Y goes up and Z points at the eye. */
class ViewportHandlesTest {
    private val front = OrbitCamera(yawRad = ViewPreset.Front.yawRad, pitchRad = ViewPreset.Front.pitchRad)

    @Test
    fun anArrowIs85PixelsLongAtAnyZoomAndHeldWithin9() {
        for (projection in listOf(ProjectionMode.Perspective, ProjectionMode.Orthographic)) {
            for (distance in listOf(0.5f, 5f, 400f)) {
                val camera = front.copy(distance = distance, projection = projection)
                assertEquals(GizmoPartId.AxisX, at(85f + 8f, 0f, camera))
                assertNull(at(85f + 10f, 0f, camera))
                assertEquals(GizmoPartId.AxisY, at(0f, 85f + 8f, camera))
            }
        }
    }

    @Test
    fun aDenserScreenHasLargerHandles() {
        assertEquals(GizmoPartId.AxisX, at(170f + 16f, 0f, density = 2f))
        assertNull(at(170f + 20f, 0f, density = 2f))
    }

    @Test
    fun theSquaresLieBetweenTheArrowsAndTheCubeGoesBeforeAll() {
        assertEquals(GizmoPartId.PlaneXY, at(30f, 30f))
        assertNull(at(60f, 60f))
        assertEquals(GizmoPartId.Center, at(0f, 0f))
        assertNull(at(30f, 30f, mode = GizmoMode.Scale))
    }

    @Test
    fun aRingHasARadiusOf51Pixels() {
        val across = 0.7071f
        for (radius in listOf(43f, 51f, 59f)) {
            assertEquals(GizmoPartId.AxisZ, at(radius * across, radius * across, mode = GizmoMode.Rotate))
        }
        assertNull(at(61f * across, 61f * across, mode = GizmoMode.Rotate))
    }

    @Test
    fun anArrowSeenEndOnCannotBeHeld() {
        val side = front.copy(yawRad = ViewPreset.Right.yawRad)
        assertEquals(GizmoPartId.Center, at(5f, 0f, side))
        assertNull(at(20f, -5f, side.copy(pitchRad = 0f), mode = GizmoMode.Scale).takeIf { it == GizmoPartId.AxisX })
    }

    @Test
    fun theBallAmongTheRingsTurnsAboutTheView() {
        val aside = OrbitCamera(yawRad = 0.7f, pitchRad = 0.5f)
        assertEquals(GizmoPartId.Center, at(0f, 0f, aside, mode = GizmoMode.Rotate))
    }

    @Test
    fun aNumberStandsAtAnArrowsEndOrRightOfAnythingElse() {
        fun beside(mode: GizmoMode, part: GizmoPartId): Offset {
            val query = GizmoHitQuery(mode, Vec3.ZERO, front, WIDTH, HEIGHT, Offset.Zero, density = 2f)
            return checkNotNull(ViewportHandles.beside(query, part)) - Offset(WIDTH / 2f, HEIGHT / 2f)
        }
        assertNear(Offset(0f, -170f), beside(GizmoMode.Move, GizmoPartId.AxisY))
        assertNear(Offset(102f, 0f), beside(GizmoMode.Rotate, GizmoPartId.AxisZ))
        assertNear(Offset(12f, 0f), beside(GizmoMode.Scale, GizmoPartId.Center))
        assertEquals(76.5f, beside(GizmoMode.Move, GizmoPartId.PlaneXY).x, 1f)
    }

    private fun assertNear(expected: Offset, got: Offset) = assertEquals(0f, (expected - got).getDistance(), 1f, "$got, not $expected")

    /** What is held [right] and [up] of the handle's middle. */
    private fun at(right: Float, up: Float, camera: OrbitCamera = front, density: Float = 1f, mode: GizmoMode = GizmoMode.Move) =
        ViewportHandles.hitTest(
            GizmoHitQuery(mode, Vec3.ZERO, camera, WIDTH, HEIGHT, Offset(WIDTH / 2f + right, HEIGHT / 2f - up), density),
        )

    private companion object {
        const val WIDTH = 1200
        const val HEIGHT = 800
    }
}
