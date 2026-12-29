package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LayerEditUploadTest {
    @Test
    fun anOpacityChangeOnAColourLayerUploadsOnlyTheTexturesItChanged() = runBlocking {
        val doc = documentWithCube(this)
        val meshId = assertNotNull(doc.state.activeObjectId)
        doc.paint.beginPaintStroke(PaintSet(meshId))
        doc.paint.paintRibbon(PaintSet(meshId), listOf(Vec3(0f, 1f, 0f)), triIndex = -1, recordUndo = false)
        doc.paint.endPaintStroke(PaintSet(meshId))
        val (layers, before) = doc.paint.readStack(PaintSet(meshId))
        val painted = layers.last()
        val shown = assertNotNull(before.baseColor).pixels.copyOf()
        val revisions = before.revisions()

        doc.paint.runEdit(PaintSet(meshId), LayerEdit.Props(painted.copy(opacity = HALF)))
        val after = doc.paint.readStack(PaintSet(meshId)).second

        assertTrue(!shown.contentEquals(assertNotNull(after.baseColor).pixels), "The colour changes with the layer's opacity")
        val changed = after.revisions().zip(revisions).map { (now, then) -> now != then }
        assertEquals(listOf(true, false, false), changed, "Only base colour is sent again, not normal or emissive")
        doc.close()
    }

    @Test
    fun anOpacityChangeOnAFillOverTheWholeTextureLeavesUntouchedTexturesAlone() = runBlocking {
        val doc = documentWithCube(this)
        val meshId = assertNotNull(doc.state.activeObjectId)
        doc.paint.runEdit(PaintSet(meshId), LayerEdit.Fill(FillLayerConfig()))
        val (layers, before) = doc.paint.readStack(PaintSet(meshId))
        val fill = layers.last()
        val revisions = before.revisions()

        doc.paint.runEdit(PaintSet(meshId), LayerEdit.Props(fill.copy(opacity = HALF)))

        val changed = doc.paint.readStack(PaintSet(meshId)).second.revisions().zip(revisions).map { (now, then) -> now != then }
        assertEquals(listOf(true, false, false), changed, "The whole base colour is sent again, normal and emissive are not")
        doc.close()
    }

    private fun PbrTextureSet.revisions(): List<Long> = listOf(baseColor, normal, emissive).map { assertNotNull(it).revision }

    private companion object {
        const val HALF = 0.5f
    }
}
