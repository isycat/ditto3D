package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val PAINT_ROW = Offset(1400f, 647f)
private val ON_MODEL = Offset(800f, 500f)
private val ROW = Offset(0f, 33f)

/** The list of paint layers with the keyboard, in the whole workspace, whose shortcuts have the same keys. */
class ListKeysTest {
    @Test
    fun aLayerThatWasClickedLeavesTheArrowsToTheList() = ArtistScene.paint({ it.primitives.sphere() }) {
        WorkspaceDriver(doc).use { workspace ->
            val (paint, fill) = doc.materialLayers.map { it.id }.reversed()
            assertEquals(paint, doc.activePaintLayerId)
            workspace.click(PAINT_ROW + ROW)
            assertEquals(fill, doc.activePaintLayerId)
            workspace.press(Key.DirectionUp)
            assertEquals(paint, doc.activePaintLayerId)
            workspace.press(Key.DirectionDown)
            assertEquals(fill, doc.activePaintLayerId)
            workspace.click(ON_MODEL)
            assertNull(doc.listKeys, "The view has the keyboard again")
        }
    }
}
