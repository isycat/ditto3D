package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import kotlin.test.Test
import kotlin.test.assertEquals

class FloatingPanelPointerTest {
    @Test
    fun blankPanelSpaceKeepsDragsFromTheViewport() {
        var pressesBeneath = 0
        val scene = ImageComposeScene(width = 600, height = 400, density = Density(1f)) {
            Ditto3dTheme {
                Box(
                    Modifier.fillMaxSize().viewportPointerSteps(
                        onStep = {},
                        onPrimaryClick = { _, _, _, _ -> },
                        onPrimaryPress = { pressesBeneath++ },
                    ),
                )
                val places = remember { PanelPlaces(left = listOf(PANEL), right = emptyList()) }
                val panel = PanelSpec(PANEL, "Panel") { Box(Modifier.height(300.dp)) }
                PanelArea(places, listOf(panel), Modifier.fillMaxSize())
            }
        }
        try {
            scene.render(0L)
            scene.drag(BLANK_PANEL)
            assertEquals(0, pressesBeneath, "A press on blank panel space reached the viewport")
            scene.drag(BESIDE_PANEL)
            assertEquals(1, pressesBeneath, "A press beside the panel did not reach the viewport")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.drag(from: Offset) {
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, from)
        sendPointerEvent(PointerEventType.Press, from, buttons = held, button = PointerButton.Primary)
        sendPointerEvent(PointerEventType.Move, from + DRAG, buttons = held)
        sendPointerEvent(PointerEventType.Release, from + DRAG, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    private companion object {
        const val PANEL = "panel"
        val BLANK_PANEL = Offset(100f, 250f)
        val BESIDE_PANEL = Offset(400f, 250f)
        val DRAG = Offset(30f, 30f)
    }
}
