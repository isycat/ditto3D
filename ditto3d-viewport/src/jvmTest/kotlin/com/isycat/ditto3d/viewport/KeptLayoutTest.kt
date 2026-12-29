package com.isycat.ditto3d.viewport

import androidx.compose.runtime.snapshots.Snapshot
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.PanelPlaces
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val WAIT_MS = 5_000L

/** The next run of the program finds its window as it was left. */
class KeptLayoutTest {
    @Test fun whatIsChangedIsThereInTheNextRun() {
        val kept = mutableMapOf<String, String>()
        layout().apply {
            keepIn(kept::get) { key, text -> synchronized(kept) { kept[key] = text } }
            Thread.sleep(200)
            saved = "Left|0.0|0.0\nDynamics\tStroke"
            Snapshot.sendApplyNotifications()
        }
        val end = System.currentTimeMillis() + WAIT_MS
        while (synchronized(kept) { kept.isEmpty() } && System.currentTimeMillis() < end) Thread.sleep(20)

        val next = layout().apply { keepIn(kept::get) { _, _ -> } }
        assertEquals(BarPlace.At.Left, next.bar.at)
        assertEquals(setOf("Dynamics", "Stroke"), next.folds.folded)
        next.reset()
        assertEquals(layout().saved, next.saved)
    }

    @Test fun theViewCubeStandsWhereItWasLeft() {
        val kept = mutableMapOf<String, String>()
        layout().apply {
            keepIn(kept::get) { key, text -> synchronized(kept) { kept[key] = text } }
            Thread.sleep(200)
            cube = CubePlace.BottomLeft
            Snapshot.sendApplyNotifications()
        }
        val end = System.currentTimeMillis() + WAIT_MS
        while (synchronized(kept) { kept.isEmpty() } && System.currentTimeMillis() < end) Thread.sleep(20)

        val next = layout().apply { keepIn(kept::get) { _, _ -> } }
        assertEquals(CubePlace.BottomLeft, next.cube)
        next.reset()
        assertEquals(CubePlace.TopRight, next.cube)
        assertEquals(CubePlace.TopRight, layout().apply { keepIn({ "Nowhere" }) { _, _ -> } }.cube)
    }

    /** The panels were kept here before the host kept them. The host's text only holds while the first places stay the same. */
    @Test fun panelsKeptByAnOlderVersionStayUntilTheyArePutBack() {
        val older = "Bottom|0.0|0.0\n\nwidth|Right|400.0\nRight|||true||B|B\nLeft|||false||A|A"
        val next = layout().apply { saved = older }
        assertTrue("width|Right|400.0" in next.places.saved && "Right|||true||B|B" in next.places.saved)
        assertEquals(older, next.saved)
        next.reset()
        assertEquals(layout().places.saved, next.places.saved)
        assertEquals("Bottom|0.0|0.0\nDynamics", next.saved)
    }

    private fun layout() = KeptLayout("test", setOf("Dynamics")) { PanelPlaces(listOf("A"), listOf("B"), emptySet(), saved = it) }
}
