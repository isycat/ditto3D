package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.UvTransformStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val STEPS = 20
private const val NOISE = 1e-4f

class UvDragTest {
    private fun step(du: Float = 0f, turn: Float = 0f, scale: Float = 1f, first: Boolean = false) =
        UvTransformStep(du, 0f, turn, scale, scale, first)

    @Test
    fun stepsOfOneKindBecomeOne() {
        assertEquals(step(du = 0.75f, first = true), step(du = 0.5f, first = true).joinedWith(step(du = 0.25f)))
        assertEquals(step(turn = 0.75f), step(turn = 0.5f).joinedWith(step(turn = 0.25f)))
        assertEquals(step(scale = 3f), step(scale = 2f).joinedWith(step(scale = 1.5f)))
        assertNull(step(du = 0.5f).joinedWith(step(turn = 0.5f)))
        assertNull(step(turn = 0.5f).joinedWith(step(scale = 2f)))
    }

    /** All steps come at once, so most of them wait. */
    @Test
    fun waitingStepsStayInTheOrderInWhichTheyCame(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        try {
            val doc = documentWithCube(scope)
            doc.runUvAction("smart")
            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.view.setEditContext(EditContext.Face)
            doc.awaitIdle()
            val before = doc.uvs()
            val undoSteps = doc.history.history.size

            doc.selectUvBox(-9f, -9f, 9f, 9f, additive = false)
            doc.drag(0.01f)
            doc.drag(0.02f)
            doc.selectUvBox(8f, 8f, 9f, 9f, additive = false)
            doc.drag(0.04f)
            doc.awaitIdle()

            assertMoved(before, doc.uvs(), STEPS * 0.03f)
            assertEquals(undoSteps + 2, doc.history.history.size)
            doc.history.undo()
            doc.awaitIdle()
            assertMoved(before, doc.uvs(), STEPS * 0.01f)
        } finally {
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.drag(du: Float) {
        repeat(STEPS) { transformSelectedUvs(step(du = du, first = it == 0)) }
        finishUvTransform()
    }

    private suspend fun Ditto3dDocument.uvs(): FloatArray = platform.readUvOverlay(checkNotNull(state.activeObjectId)).edgePairs

    private fun assertMoved(before: FloatArray, after: FloatArray, by: Float) {
        assertEquals(before.size, after.size)
        for (i in before.indices) {
            val wanted = before[i] + if (i % 2 == 0) by else 0f
            assertTrue(abs(wanted - after[i]) < NOISE, "Value $i went from ${before[i]} to ${after[i]}, not $wanted")
        }
    }
}
