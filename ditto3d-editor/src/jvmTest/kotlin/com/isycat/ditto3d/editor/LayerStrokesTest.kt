package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.SizeSpace
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StepPixels
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.core.strokes.TipLaying
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayerStrokesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cancelWork() = scope.cancel()

    /** A line across the flat texture. */
    private fun line(channel: PaintingChannel?, value: Float) = LayerStep(
        StepContent.Strokes(
            listOf(
                StrokeRun(
                    StrokeBrush(BrushTip.Round(0.9f), size = 0.2f, SizeSpace.Texture, TipLaying.Texture),
                    listOf(StrokePaint(channel, PaintSource.Color(value))),
                    listOf(BrushStroke(listOf(PenPoint(0.1f, 0.5f, 0f), PenPoint(0.9f, 0.5f, 1f)))),
                ),
            ),
        ),
        "Line",
    )

    @Test
    fun strokesAndPixelsStandInOneLayer() = runBlocking {
        val doc = documentWithCube(scope)
        val set = assertNotNull(doc.activePaintSet)
        val layer = assertNotNull(doc.paint.executeEdit(set, LayerEdit.Paint).id)
        assertNull(doc.paint.readSteps(set, layer, ofMask = false))
        val picture = StepPicture.New(PaintingPixels(1, 1, 1, PictureDepth.Bits8, byteArrayOf(0)))
        val pixels = LayerStep(StepContent.Pixels(listOf(StepPixels(PaintingChannel.Standard.Roughness, picture))))
        val edit = LayerEdit.Steps(layer, ofMask = false) { LayerSteps(listOf(pixels, line(PaintingChannel.Standard.Roughness, 1f))) }
        val painted = assertNotNull(doc.paint.executeEdit(set, edit).textures.aorm).pixels.copyOf()
        val held = assertNotNull(doc.paint.readSteps(set, layer, ofMask = false))
        assertIs<StepContent.Known>(held.steps[0].content)
        assertIs<StepContent.Strokes>(held.steps[1].content)

        val hidden = LayerEdit.Steps(layer, ofMask = false) { now ->
            now.copy(steps = now.steps.map { if (it.content is StepContent.Strokes) it.copy(visible = false) else it })
        }
        val without = assertNotNull(doc.paint.executeEdit(set, hidden).textures.aorm).pixels
        assertEquals(1, without.distinctBy { it shr 8 and 0xFF }.size)
        assertTrue(painted.any { it shr 8 and 0xFF == 0xFF } && painted.any { it shr 8 and 0xFF == 0 })
        doc.close()
    }

    @Test
    fun aMaskKeepsItsStrokes() = runBlocking {
        val doc = documentWithCube(scope)
        val set = assertNotNull(doc.activePaintSet)
        val layer = assertNotNull(doc.paint.executeEdit(set, LayerEdit.Paint).id)
        val result = doc.paint.executeEdit(set, LayerEdit.Steps(layer, ofMask = true) { LayerSteps(listOf(line(null, 1f)), start = 0.25f) })
        assertTrue(result.layers.first { it.id == layer }.hasMask)
        val held = assertNotNull(doc.paint.readSteps(set, layer, ofMask = true))
        assertEquals(0.25f, held.start)
        assertEquals("Line", held.steps.single().name)
        doc.close()
    }

    @Test
    fun aDragOfTheSizeIsOneUndoStep() = runBlocking {
        val doc = documentWithCube(scope)
        val owner = doc.addLine()
        val before = doc.painted(owner)
        doc.recorded { for (step in 1..5) doc.paint.changeStep(owner, 0, drag = 0) { it.resized(0.2f + step * 0.05f) } }
        doc.paint.finishSettingDrag()
        assertEquals(0.45f, assertNotNull(doc.paint.readSteps(owner.set, owner.layerId, ofMask = false)).size())
        val wide = doc.painted(owner)
        assertTrue(wide > before * 2, "$before, $wide")
        doc.undo.undo()
        await { doc.painted(owner) == before }
        doc.paint.shownSteps.read(owner)
        assertEquals(0.2f, assertNotNull(doc.paint.shownSteps.of(owner)).size())
        doc.close()
    }

    @Test
    fun removedStrokesLeaveAnEmptyLayer() = runBlocking {
        val doc = documentWithCube(scope)
        val owner = doc.addLine()
        doc.recorded { doc.paint.removeStep(owner, 0) }
        assertEquals(0, doc.painted(owner))
        doc.undo.undo()
        await { doc.painted(owner) > 0 }
        doc.close()
    }

    private suspend fun Ditto3dDocument.addLine(): StepsOwner {
        val set = assertNotNull(activePaintSet)
        val layer = assertNotNull(paint.executeEdit(set, LayerEdit.Paint).id)
        val owner = StepsOwner(set, layer, ofMask = false)
        recorded { paint.changeSteps(owner, "Line") { LayerSteps(listOf(line(PaintingChannel.Standard.Roughness, 1f))) } }
        paint.shownSteps.read(owner)
        return owner
    }

    /** How many texels are fully rough. */
    private suspend fun Ditto3dDocument.painted(owner: StepsOwner): Int =
        assertNotNull(paint.readStack(owner.set).second.aorm).pixels.count { it shr 8 and 0xFF == 0xFF }

    private fun LayerStep.resized(size: Float) = withRuns(null) { it.copy(brush = it.brush.copy(size = size)) }

    private fun LayerSteps.size() = assertIs<StepContent.Strokes>(steps.single().content).runs.single().brush.size
}
