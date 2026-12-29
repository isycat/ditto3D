package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/** A tip that points where the stroke goes can't be laid before the pen has moved. */
class FirstDabTest {
    @Test
    fun theFirstDabWaitsForTheWayOfTheStroke() = painting(followsPath = true) { doc, shown ->
        val blank = shown()
        doc.press()
        assertContentEquals(blank, shown(), "Nothing points anywhere yet")
        doc.dragOn()
        assertFalse(blank.contentEquals(shown()), "The stroke has a direction")
        doc.interaction.onPrimaryRelease(wasDrag = true)
        doc.awaitIdle()
    }

    @Test
    fun aClickStillLaysItsDab() = painting(followsPath = true) { doc, shown ->
        val blank = shown()
        doc.press()
        doc.interaction.onPrimaryRelease(wasDrag = false)
        doc.awaitIdle()
        assertFalse(blank.contentEquals(shown()))
    }

    @Test
    fun aCancelledClickLaysNone() = painting(followsPath = true) { doc, shown ->
        val blank = shown()
        doc.press()
        doc.interaction.cancelActiveDrag()
        doc.awaitIdle()
        assertContentEquals(blank, shown())
    }

    @Test
    fun otherTipsPaintAtOnce() = painting(followsPath = false) { doc, shown ->
        val blank = shown()
        doc.press()
        assertFalse(blank.contentEquals(shown()))
        doc.interaction.onPrimaryRelease(wasDrag = false)
        doc.awaitIdle()
    }

    private fun painting(followsPath: Boolean, check: suspend (Ditto3dDocument, suspend () -> IntArray) -> Unit) = runBlocking {
        val doc = documentWithCube(this)
        val set = PaintSet(assertNotNull(doc.state.activeObjectId))
        doc.studio.setToolMode(ModelToolMode.Paint)
        doc.paint.updateBrush {
            it.copy(
                alphaPreset = PaintAlphaPreset.Arrow,
                followsPath = followsPath,
                radius = 0.2f,
                spacing = 1f,
                strength = 1f,
                baseR = 1f,
                baseG = 0f,
            )
        }
        doc.awaitIdle()
        check(doc) { doc.paint.readStack(set).second.baseColor?.pixels?.copyOf() ?: IntArray(0) }
        doc.close()
    }

    private suspend fun Ditto3dDocument.press() {
        interaction.onPrimaryPress(ViewportPressEvent(normX = 0.45f, normY = 0.5f))
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.dragOn() {
        for (step in 1..4) {
            interaction.onPrimaryDrag(ViewportDragEvent(0.45f + step * 0.03f, 0.5f, 12f, 0f, shift = false, ctrl = false))
            awaitIdle()
        }
    }
}
