package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaterialLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinkedFillUpdatesTest {
    private val copper = FillLayerConfig(materialPresetName = "Copper", materialId = "copper", tiling = 3f)
    private val oak = FillLayerConfig(materialPresetName = "Oak", materialId = "oak")
    private val copperLink = MaterialLink("copper", "Copper")

    @Test
    fun matchingLayerIdsAcrossMeshesUseOneEditPerSet() {
        val fills = mapOf((PaintSet(11L) to 1) to copper, (PaintSet(11L) to 2) to copper, (PaintSet(22L) to 1) to copper)
        val expected = mapOf(
            PaintSet(11L) to LayerEdit.RefreshFillMaps(mapOf(1 to copperLink, 2 to copperLink)),
            PaintSet(22L) to LayerEdit.RefreshFillMaps(mapOf(1 to copperLink)),
        )
        assertEquals(expected, refreshesBySet(fills))
    }

    @Test
    fun aWaitingEditKeepsItsOtherFills() {
        val renamed = MaterialLink("copper", "Bronze")
        val first = LayerEdit.RefreshFillMaps(mapOf(1 to copperLink, 2 to copperLink))
        assertEquals(mapOf(1 to copperLink, 2 to renamed), LayerEdit.RefreshFillMaps(mapOf(2 to renamed)).after(first).links)
    }

    @Test
    fun removalOrReassignmentWhileWaitingCancelsStaleWork() {
        val edit = LayerEdit.RefreshFillMaps(mapOf(1 to copperLink, 2 to copperLink))
        val onlySecond = edit.stillLinked(PaintSet(1L), mapOf((PaintSet(1L) to 2) to copper, (PaintSet(2L) to 1) to copper))
        assertEquals(LayerEdit.RefreshFillMaps(mapOf(2 to copperLink)), onlySecond)
        assertNull(edit.stillLinked(PaintSet(1L), mapOf((PaintSet(1L) to 2) to oak, (PaintSet(2L) to 1) to copper)))
    }
}
