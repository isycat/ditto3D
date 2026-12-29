package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import com.isycat.ditto3d.core.ModelToolMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private val RADIUS = Offset(1450f, 68f)
private val ON_BALL = Offset(800f, 500f)
private val ON_NOTHING = Offset(400f, 700f)
private val WAY = listOf(Offset.Zero, Offset(10f, 0f), Offset(30f, 0f), Offset(60f, 10f))

/** A brush pressed the moment the pointer gets there. What the kernel says is under it comes only with awaitIdle. */
class BrushPressInWorkspaceTest {
    @Test
    fun theFirstDragOnTheModelIsAStroke() = withBall { workspace ->
        assertStroke(workspace)
    }

    @Test
    fun theFirstDragAfterANumberWasTypedIsAStroke() = withBall { workspace ->
        workspace.click(RADIUS)
        workspace.type("11")
        workspace.press(Key.Enter)
        assertEquals(0.11f, state.brushPrefs.radius)
        assertStroke(workspace)
    }

    @Test
    fun aDragOnNothingTurnsTheViewAllTheWay() = withBall { workspace ->
        val still = camera
        workspace.move(ON_NOTHING)
        awaitIdle()
        workspace.drag(WAY.map { ON_NOTHING + it })
        val turned = camera
        assertNotEquals(still, turned)

        updateCamera { still }
        workspace.move(ON_BALL)
        awaitIdle()
        workspace.move(ON_NOTHING)
        workspace.drag(WAY.map { ON_NOTHING + it }) { awaitIdle() }
        assertEquals(turned.yawRad, camera.yawRad, SAME)
        assertEquals(turned.pitchRad, camera.pitchRad, SAME)
        assertEquals(0, undo.history.size)
    }

    private suspend fun Ditto3dDocument.assertStroke(workspace: WorkspaceDriver) {
        val still = camera
        workspace.move(ON_NOTHING)
        awaitIdle()
        workspace.move(ON_BALL)
        workspace.drag(WAY.map { ON_BALL + it })
        awaitIdle()
        assertEquals(still, camera)
        assertEquals(1, undo.history.size)
    }

    private fun withBall(test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = emptyDocument(scope)
        try {
            val id = doc.primitives.sphere(1f)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Ball"))
            doc.selectObject(id)
            doc.studio.setToolMode(ModelToolMode.Sculpt)
            doc.awaitIdle()
            WorkspaceDriver(doc).use { doc.test(it) }
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val SAME = 1e-4f
    }
}
