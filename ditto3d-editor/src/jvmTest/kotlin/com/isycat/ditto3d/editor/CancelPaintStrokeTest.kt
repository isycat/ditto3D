package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

class CancelPaintStrokeTest {
    @Test
    fun aCancelledStrokeIsGoneAndLeavesRedoAlone() = runBlocking {
        val doc = documentWithCube(this)
        val meshId = assertNotNull(doc.state.activeObjectId)
        suspend fun shown() = assertNotNull(doc.paint.readStack(PaintSet(meshId)).second.baseColor).pixels.copyOf()
        suspend fun stroke(x: Float) {
            doc.paint.beginPaintStroke(PaintSet(meshId))
            doc.paint.paintRibbon(PaintSet(meshId), listOf(Vec3(x, 1f, 0f)), triIndex = -1, recordUndo = false)
        }
        val blank = shown()
        val start = doc.paint.paintPosition(PaintSet(meshId))
        stroke(MIDDLE)
        doc.paint.endPaintStroke(PaintSet(meshId))
        val first = shown()
        val painted = doc.paint.paintPosition(PaintSet(meshId))
        assertFalse(blank.contentEquals(first), "The first stroke paints")
        doc.paint.runEdit(PaintSet(meshId), LayerEdit.Seek(start))
        assertContentEquals(blank, shown())

        stroke(RIGHT)
        assertFalse(blank.contentEquals(shown()), "The second stroke paints")
        doc.paint.runEdit(PaintSet(meshId), LayerEdit.CancelStroke)
        assertContentEquals(blank, shown())
        assertFalse(doc.paint.strokeOpen)

        doc.paint.runEdit(PaintSet(meshId), LayerEdit.Seek(painted))
        assertContentEquals(first, shown())
        assertEquals(1, doc.paint.endPaintStroke(PaintSet(meshId)).second, "Only the first stroke is on record")
        doc.close()
    }

    private companion object {

        const val MIDDLE = 0f
        const val RIGHT = 0.5f
    }
}
