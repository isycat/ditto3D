package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.setHistoryBudget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The paint of a mesh forgets its oldest steps to save memory, and the mesh may still know them. */
class UndoOutOfReachTest {
    @Test
    fun aStepThatThePaintForgotIsNotUndoneOnTheMeshEither() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = documentWithCube(scope, TEXTURE)
        suspend fun settle() {
            val job = checkNotNull(scope.coroutineContext[Job])
            while (true) job.children.toList().ifEmpty { return }.forEach { it.join() }
        }
        try {
            val id = assertNotNull(doc.state.activeObjectId)
            suspend fun mesh() = doc.primitives.objectInfo(id, "Cube").bounds
            suspend fun stroke(x: Float) {
                doc.paint.beginPaintStroke(PaintSet(id))
                doc.paint.paintRibbon(PaintSet(id), listOf(Vec3(x, 1f, 0f)), triIndex = -1, recordUndo = false)
                doc.paint.endPaintStroke(PaintSet(id))
            }
            doc.history.run("Both", EditScope.meshAndPaint(id)) {
                doc.primitives.selectAll(id, SelectionDomain.Vertex)
                doc.primitives.translateSelected(id, 1f, 0f, 0f)
                stroke(-STROKE_GAP)
            }
            repeat(LATER_STEPS) { step ->
                doc.history.run("Stroke $step", EditScope.paint(PaintSet(id))) {
                    stroke(step * STROKE_GAP)
                }
            }
            doc.history.markSaved()
            assertEquals(1 + LATER_STEPS, doc.history.history.size)
            val moved = mesh()
            repeat(LATER_STEPS - 1) { doc.history.undo() }
            settle()
            doc.actor.runOnKernel { doc.paint.stacks.getValue(PaintSet(id)).setHistoryBudget(1) }

            doc.history.jumpTo(0)
            settle()
            assertEquals(moved, mesh(), "The mesh stays with its paint")
            assertEquals(List(LATER_STEPS) { "Stroke $it" }, doc.history.future.map { it.name }, "What the paint still knows was undone")
            assertFalse(doc.history.canUndo, "Nothing further back is offered")
            assertTrue(doc.history.isDirty)

            repeat(LATER_STEPS) { doc.history.redo() }
            settle()
            assertEquals(LATER_STEPS to 0, doc.history.history.size to doc.history.future.size)
            assertFalse(doc.history.isDirty, "The scene is again as it was saved")
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val TEXTURE = 128
        const val LATER_STEPS = 3
        const val STROKE_GAP = 0.05f
    }
}
