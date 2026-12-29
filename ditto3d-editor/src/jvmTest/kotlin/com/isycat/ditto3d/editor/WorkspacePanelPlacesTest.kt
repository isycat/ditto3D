package com.isycat.ditto3d.editor

import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.clearOf
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspacePanelPlacesTest {
    private val brush = setOf(PanelKey.SculptBrush.name)

    @Test
    fun everyPanelStandsAtItsSideAtFirstAndTheSeldomUsedOnesAreFolded() {
        val slots = firstPanelPlaces().saved.lines().map { it.split('|') }.filter { it[0] != "width" }
        assertEquals(PanelKey.entries.map { it.name }.toSet(), slots.map { it.last() }.toSet())
        for (key in PanelKey.entries) {
            val slot = slots.single { it.last() == key.name }
            assertEquals(key.side.name, slot[0], "side of $key")
            assertEquals(key.foldedAtFirst.toString(), slot[3], "fold of $key")
        }
    }

    @Test
    fun aPanelThatIsShownUnfolds() {
        val places = firstPanelPlaces()
        places.show(PanelKey.TextureSet.name)
        val slot = places.saved.lines().map { it.split('|') }.single { it.last() == PanelKey.TextureSet.name }
        assertEquals("false", slot[3])
    }

    @Test
    fun theViewKeepsClearOfWhatIsDockedAlone() {
        val places = firstPanelPlaces()
        assertEquals(FLOATING_PANEL_GAP + 316.dp + 8.dp, places.clearOf(Edge.Right, brush))
        assertEquals(FLOATING_PANEL_GAP, places.clearOf(Edge.Left, brush))
        assertEquals(FLOATING_PANEL_GAP, places.clearOf(Edge.Right, emptySet()))
        assertEquals(FLOATING_PANEL_GAP + 316.dp + 8.dp, places.clearOf(Edge.Right, emptySet(), oneOffOpen = true))
        places.hidden = true
        assertEquals(FLOATING_PANEL_GAP, places.clearOf(Edge.Right, brush))
    }

    @Test
    fun theRightColumnIsNarrowerInANarrowWindowUntilItIsSizedByHand() {
        val columns = ColumnWidths()
        val places = firstPanelPlaces(columns = columns)
        for ((window, width) in listOf(1099.dp to 240.dp, 1100.dp to 316.dp)) {
            columns.fitTo(window)
            assertEquals(width, places.width(Edge.Right), "In a window $window wide")
        }
        columns.fitTo(960.dp)
        assertEquals(400.dp, firstPanelPlaces("width|Right|400", columns).width(Edge.Right))
    }
}
