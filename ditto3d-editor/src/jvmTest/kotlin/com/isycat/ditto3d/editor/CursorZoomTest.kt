package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshOnRay
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val NOTCH = 0.88f
private const val SAME = 1e-3f

/** The wheel over a ball of radius 1 at the origin, with a kernel that answers when the test lets it. */
class CursorZoomTest {
    @Test
    fun theViewComesNearerToTheSurfaceAndNeverThroughIt() = withBall {
        val away = height()
        repeat(6) {
            zoom(NOTCH)
            settle()
        }
        assertEquals(away * 0.4644f, height(), 0.02f)
        repeat(60) {
            zoom(NOTCH)
            settle()
        }
        assertTrue(camera.eye.length() > 1f, "eye at ${camera.eye}")
    }

    @Test
    fun zoomsThatComeWhileItLooksGoTogether() = withBall {
        val still = camera
        kernelIsBusy()
        repeat(6) { zoom(NOTCH) }
        settle()
        assertEquals(still, camera)
        assertEquals(1, looks)
        answer.complete(Unit)
        settle()
        assertEquals(still.distance * 0.4644f, camera.distance, 0.01f)
    }

    @Test
    fun aPointerThatRestsWaitsOnlyOnce() = withBall {
        zoom(NOTCH)
        settle()
        kernelIsBusy()
        repeat(6) {
            val before = camera.distance
            zoom(NOTCH)
            assertEquals(before * NOTCH, camera.distance, SAME)
        }
        settle()
        assertTrue(camera.eye.length() > 1f)
        assertEquals(2, looks, "One look at a time")
    }

    @Test
    fun aBusyKernelHoldsNoZoomUpForLong() = withBall {
        val still = camera
        kernelIsBusy()
        zoom(NOTCH)
        delay(300)
        assertEquals(still.distance * NOTCH, camera.distance, SAME)
        repeat(40) { zoom(NOTCH) }
        assertTrue(camera.eye.length() > 1f)
    }

    @Test
    fun aLookThatFailsStopsNoLaterZoom() = withBall {
        val still = camera
        fails = true
        zoom(NOTCH)
        settle()
        fails = false
        zoom(NOTCH)
        settle()
        assertEquals(still.distance * NOTCH, camera.distance, SAME, "The failed one is dropped")
    }

    @Test
    fun aLookThatIsCancelledStopsNoLaterZoom() = withBall {
        val still = camera
        kernelIsBusy()
        zoom(NOTCH)
        yield()
        checkNotNull(cameraScope.coroutineContext[Job]).cancelChildren()
        settle()
        answer.complete(Unit)
        zoom(NOTCH)
        settle()
        assertEquals(still.distance * NOTCH, camera.distance, SAME)
    }

    @Test
    fun besideTheModelItGoesForTheGround() = withBall {
        val still = camera
        val ray = still.screenRay(0.1f, 0.9f, viewportAspect())
        val ground = checkNotNull(groundAlongY0(ray))
        zoom(0.5f, 0.1f, 0.9f)
        settle()
        assertNotEquals(still, camera)
        assertEquals((ground - still.eye).length() * 0.5f, (ground - camera.eye).length(), SAME)
    }

    @Test
    fun zoomingBackGivesTheSameView() = withBall {
        val still = camera
        zoom(0.5f)
        settle()
        zoom(2f)
        settle()
        assertEquals(still.distance, camera.distance, SAME)
        assertTrue((still.eye - camera.eye).length() < SAME)
    }

    @Test
    fun panningFollowsTheModelUnderThePointerBeforeTheKernelAnswers() = withBall {
        val controller = Ditto3dCameraController(this)
        kernelIsBusy()
        controller.beginPan(0.5f, 0.5f)
        val before = camera
        controller.continuePanPixels(100f, 0f, 1000)
        val guessed = (camera.eye - before.eye).length()
        camera = before
        answer.complete(Unit)
        settle()
        controller.continuePanPixels(100f, 0f, 1000)
        val found = (camera.eye - before.eye).length()
        // The front of a ball's bounds is at most the corner's way nearer than the ball.
        assertTrue(guessed in found * 0.6f..found + SAME, "$guessed, then $found")
    }

    private fun withBall(test: suspend BallView.() -> Unit) = runBlocking {
        val quiet = CoroutineExceptionHandler { _, _ -> }
        val job = SupervisorJob()
        BallView(CoroutineScope(coroutineContext + job + quiet)).test()
        job.cancel()
    }

    private class BallView(override val cameraScope: CoroutineScope) :
        CameraDocument,
        SceneRaycaster {
        private val ball = SceneObjectInfo(id = 1L, name = "Ball", bounds = BoundingBox(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f)))
        override val state = SceneDocumentState().withAddedObject(ball)
        override var camera = OrbitCamera(target = Vec3.ZERO, distance = 5f)
        override val raycaster get() = this
        private val zooming = CursorZoom(this)
        var answer = CompletableDeferred(Unit)
        var fails = false
        var looks = 0

        override fun viewportWidthPx() = 1600
        override fun viewportHeightPx() = 1000
        override fun viewportAspect() = 1.6f
        override fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
            camera = transform(camera)
        }

        fun kernelIsBusy() {
            answer = CompletableDeferred()
        }

        fun zoom(factor: Float, normX: Float = 0.5f, normY: Float = 0.5f) = zooming.zoom(factor, normX, normY)

        fun height() = camera.eye.length() - 1f

        suspend fun settle() = repeat(10) { yield() }

        override suspend fun raycastAll(ray: RayQuery): List<MeshOnRay> = emptyList()

        override suspend fun raycastScene(ray: RayQuery): SceneRayHit? {
            looks++
            answer.await()
            check(!fails)
            val from = Vec3(ray.ox, ray.oy, ray.oz)
            val way = Vec3(ray.dx, ray.dy, ray.dz)
            val along = -from.dot(way)
            val inside = along * along - (from.dot(from) - 1f)
            val t = along - sqrt(inside.coerceAtLeast(0f))
            if (inside < 0f || t < 0f) return null
            val at = from + way * t
            return SceneRayHit(1L, RayHit(t, 0, 0, at.x, at.y, at.z, at.x, at.y, at.z))
        }
    }
}
