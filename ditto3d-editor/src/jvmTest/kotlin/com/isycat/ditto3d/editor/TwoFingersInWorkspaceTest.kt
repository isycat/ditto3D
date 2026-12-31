package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projector
import kotlinx.coroutines.cancel
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val ON_BALL = Offset(760f, 480f)
private const val WIDTH = 1600
private const val HEIGHT = 1000

/** Two fingers over a ball of radius 1, with the real kernel. */
class TwoFingersInWorkspaceTest {
    @Test
    fun theBallStaysBetweenTheFingers() = onBall(ModelToolMode.MeshEdit) { workspace ->
        val held = assertNotNull(raycaster.raycastScene(rayAt(ON_BALL))).hit.let { Vec3(it.posX, it.posY, it.posZ) }
        val away = camera.eye.length() - 1f
        workspace.fingers(PointerEventType.Press, listOf(ON_BALL - Offset(60f, 0f)))
        workspace.fingers(PointerEventType.Press, listOf(ON_BALL - Offset(60f, 0f), ON_BALL + Offset(60f, 0f)))
        val steps = 20
        for (step in 1..steps) {
            val middle = ON_BALL + Offset(4f, 3f) * step.toFloat()
            val apart = Offset(60f + 3f * step, 0f)
            workspace.fingers(PointerEventType.Move, listOf(middle - apart, middle + apart))
            awaitIdle()
        }
        val end = ON_BALL + Offset(4f, 3f) * steps.toFloat()
        val near = camera.eye.length() - 1f
        assertTrue(near < away * 0.75f, "From $away to $near")
        assertTrue(camera.eye.length() > 1f, "eye at ${camera.eye}")
        val shown = assertNotNull(camera.projector(WIDTH, HEIGHT)).project(held)
        assertTrue(hypot(shown.x - end.x, shown.y - end.y) < 12f, "What was held is at ${shown.x}, ${shown.y}, not at $end")
        workspace.lift(end - Offset(120f, 0f), end + Offset(120f, 0f))
    }

    @Test
    fun aSculptStrokeIsTakenBack() = onBall(ModelToolMode.Sculpt) { workspace ->
        val id = checkNotNull(state.activeObjectId)
        suspend fun shape() = SHAPE_RAYS.map { assertNotNull(input.raycastMesh(id, rayAt(ON_BALL + it))).t }
        val before = shape()
        val steps = history.history.size
        strokeThenSecondFinger(workspace) { assertFalse(before == shape(), "The first finger sculpts") }
        assertEquals(before, shape())
        assertEquals(steps, history.history.size)
    }

    @Test
    fun aPaintStrokeIsTakenBack() = onBall(ModelToolMode.Paint) { workspace ->
        val set = paintSet(checkNotNull(state.activeObjectId))
        suspend fun shown() = assertNotNull(paint.readStack(set).second.baseColor).pixels.copyOf()
        val before = shown()
        strokeThenSecondFinger(workspace) { assertFalse(before.contentEquals(shown()), "The first finger paints") }
        val steps = history.history.size
        assertContentEquals(before, shown())
        workspace.button(PointerEventType.Move, ON_BALL, held = false)
        workspace.drag(listOf(ON_BALL, ON_BALL + Offset(20f, 0f), ON_BALL + Offset(40f, 0f)))
        awaitIdle()
        assertFalse(before.contentEquals(shown()), "The next stroke paints")
        assertEquals(steps + 1, history.history.size)
    }

    @Test
    fun aStrokeInTheTextureViewIsTakenBack() = onBall(ModelToolMode.Paint) { _ ->
        val set = paintSet(checkNotNull(state.activeObjectId))
        suspend fun shown() = assertNotNull(paint.readStack(set).second.baseColor).pixels.copyOf()
        val before = shown()
        val layer = activePaintLayerId
        val dabs = LayerEdit.Dabs2d(listOf(0.5f to 0.5f), 0.1f, state.paintBrush, layer, PaintPen(1f, false, false))
        paint.stroke2d.begin(set)
        paint.stroke2d.queueDabs(set, listOf(dabs))
        awaitIdle()
        assertFalse(before.contentEquals(shown()), "The dab paints")
        paint.stroke2d.cancel(set, "")
        awaitIdle()
        assertContentEquals(before, shown())
        assertFalse(history.inGesture)
    }

    @Test
    fun aMoveOfUvsIsTakenBack() = onBall(ModelToolMode.MeshEdit) { _ ->
        val id = checkNotNull(state.activeObjectId)
        suspend fun uvs() = platform.readUvOverlay(id).edgePairs
        view.setEditContext(EditContext.Face)
        awaitIdle()
        selectUvBox(-9f, -9f, 9f, 9f, additive = false)
        awaitIdle()
        val before = uvs()
        val steps = history.history.size
        transformSelectedUvs(UvTransformStep(0.1f, 0f, 0f, 1f, 1f, true))
        awaitIdle()
        assertFalse(before.contentEquals(uvs()), "The drag moves UVs")
        cancelUvTransform()
        awaitIdle()
        assertContentEquals(before, uvs())
        assertEquals(steps, history.history.size)
    }

    private suspend fun Ditto3dDocument.strokeThenSecondFinger(workspace: WorkspaceDriver, stroked: suspend () -> Unit) {
        val far = ON_BALL + Offset(200f, 0f)
        workspace.fingers(PointerEventType.Press, listOf(ON_BALL))
        awaitIdle()
        for (step in 1..5) {
            workspace.fingers(PointerEventType.Move, listOf(ON_BALL + Offset(8f * step, 0f)))
            awaitIdle()
        }
        stroked()
        val eye = camera.eye
        val at = ON_BALL + Offset(40f, 0f)
        workspace.fingers(PointerEventType.Press, listOf(at, far))
        awaitIdle()
        workspace.lift(at, far)
        awaitIdle()
        assertEquals(eye, camera.eye, "The view stands as the fingers did")
    }

    private fun WorkspaceDriver.lift(first: Offset, second: Offset) {
        fingers(PointerEventType.Release, listOf(first, second), lifted = 1)
        fingers(PointerEventType.Release, listOf(first), lifted = 0)
        draw()
    }

    private fun Ditto3dDocument.rayAt(at: Offset) = camera.screenRay(at.x / WIDTH, at.y / HEIGHT, viewportAspect()).query()

    private fun onBall(mode: ModelToolMode, test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = emptyDocument(scope)
        try {
            val id = doc.primitives.sphere(1f)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Ball"))
            doc.selectObject(id)
            doc.studio.setToolMode(mode)
            doc.awaitIdle()
            WorkspaceDriver(doc).use { doc.test(it) }
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        val SHAPE_RAYS = (-4..12).map { Offset(8f * it, 0f) }
    }
}
