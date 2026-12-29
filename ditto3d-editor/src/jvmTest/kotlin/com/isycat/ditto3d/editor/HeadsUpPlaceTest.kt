package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.viewport.ViewportHudInsets
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READOUT = 140

class HeadsUpPlaceTest {
    @Test
    fun itStandsInTheMiddleOfTheWindowWhateverThePanelsTake() {
        assertEquals(Rect(730f, 58f, 870f, 98f), place(window = 1600, start = 281, end = 333))
        assertEquals(Rect(730f, 58f, 870f, 98f), place(window = 1600, start = 16, end = 333))
    }

    @Test
    fun itMovesBesideAPanelThatWouldCoverIt() {
        assertEquals(700f - 333f, place(window = 700, start = 16, end = 333).right)
        assertEquals(281f, place(window = 640, start = 281, end = 16).left)
    }

    @Test
    fun itFitsBetweenPanelsThatLeaveLittleRoom() {
        val place = place(window = 700, start = 281, end = 333)
        assertEquals(281f to 700f - 333f, place.left to place.right)
        assertEquals(0f, place(window = 500, start = 281, end = 333).width)
    }

    private fun place(window: Int, start: Int, end: Int): Rect {
        var place = Rect.Zero
        val insets = ViewportHudInsets(headsUpTop = 58.dp, start = start.dp, end = end.dp)
        SwingUtilities.invokeAndWait {
            val scene = ImageComposeScene(window, 400, Density(1f)) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.underModes(insets).onGloballyPositioned { place = it.boundsInRoot() }.size(READOUT.dp, 40.dp))
                }
            }
            try {
                scene.render(0L)
            } finally {
                scene.close()
            }
        }
        return place
    }
}
