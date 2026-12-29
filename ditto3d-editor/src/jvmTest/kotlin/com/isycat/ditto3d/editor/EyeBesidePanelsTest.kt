package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.PanelArea
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.eyeEnd
import org.jetbrains.skiko.MainUIDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDTH = 1200
private const val FRAMES = 20
private const val FRAME_NANOS = 16_000_000L

/** The eye of the view menu, the panels at the right and the tool bar share the foot of the window. */
class EyeBesidePanelsTest {
    @Test
    fun thePanelsOfPaintTakeTheEyesRoomOnlyWhereTheyNeedIt() = ArtistScene.paint({ it.primitives.sphere() }) {
        for ((height, beside) in listOf(700 to true, 2400 to false)) {
            val places = firstPanelPlaces()
            val scene = ImageComposeScene(WIDTH, height, Density(1f), MainUIDispatcher) {
                Ditto3dTheme {
                    val panels = listOf(paintBrushPanel(doc), paintLayersPanel(doc))
                    PanelArea(places, panels, Modifier.fillMaxSize(), PANEL_MARGINS)
                }
            }
            try {
                for (frame in 1..FRAMES) scene.render(frame * FRAME_NANOS)
                assertEquals(beside, places.eyeBeside, "$height high")
                assertEquals(if (beside) 359.dp else 16.dp, places.eyeEnd(340.dp))
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun theBarStandsInTheMiddleWhereItFits() {
        assertEquals(PaddingValues(403.dp, 58.dp, 403.dp, 16.dp), barMargins(1600.dp, besidePanels, atFoot = true))
        assertEquals(PaddingValues(340.dp, 58.dp, 340.dp, 16.dp), barMargins(1600.dp, inCorner, atFoot = true))
    }

    @Test
    fun theBarOfANarrowWindowKeepsClearOfTheEye() {
        assertEquals(PaddingValues(177.dp, 58.dp, 403.dp, 16.dp), barMargins(1100.dp, besidePanels, atFoot = true))
        assertEquals(PaddingValues(16.dp, 58.dp, 403.dp, 16.dp), barMargins(700.dp, besidePanels, atFoot = true))
    }

    private companion object {
        val inCorner = ViewportHudInsets(headsUpTop = 58.dp, start = 288.dp, end = 340.dp)
        val besidePanels = inCorner.copy(eyeEnd = 359.dp)
    }
}
