package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A pen has no wheel, so what a panel holds scrolls by dragging it up and down. */
class PanelDragScrollTest {
    @Test
    fun draggingUpScrollsThePanel() = assertEquals(-60f, scrolledBy(Offset(0f, -60f)))

    @Test
    fun draggingSidewaysLeavesItWhereItIs() = assertEquals(0f, scrolledBy(Offset(-60f, -10f)))

    @Test
    fun theRightButtonLeavesItWhereItIs() =
        assertEquals(0f, scrolledBy(Offset(0f, -60f), PointerButton.Secondary, PointerButtons(isSecondaryPressed = true)))

    @Test
    fun aNumberDragsSidewaysAndThePanelStays() {
        var number = 50.0
        val stayed = scrolledBy(Offset(60f, -4f)) {
            NumberField(number, { number = it }, name = "Number", onLive = { number = it }, limits = Limits(0.0, 100.0))
        }
        assertEquals(0f, stayed)
        assertTrue(number > 50.0, "The number went to $number")
    }

    private fun scrolledBy(
        drag: Offset,
        button: PointerButton = PointerButton.Primary,
        held: PointerButtons = PointerButtons(isPrimaryPressed = true),
        top: @Composable () -> Unit = { Spacer(Modifier.height(ROW)) },
    ): Float {
        var place = 0f
        val scene = ImageComposeScene(width = 600, height = 400, density = Density(1f)) {
            Ditto3dTheme {
                val places = remember { PanelPlaces(left = listOf(PANEL), right = emptyList()) }
                val panel = PanelSpec(PANEL, "Panel") {
                    DragScrolledRows {
                        Box(Modifier.height(ROW).onGloballyPositioned { place = it.positionInRoot().y }) { top() }
                        Spacer(Modifier.fillMaxWidth().height(1000.dp))
                    }
                }
                PanelArea(places, listOf(panel), Modifier.fillMaxSize())
            }
        }
        try {
            scene.render(0L)
            val before = place
            val start = Offset(100f, before + ROW.value / 2)
            scene.sendPointerEvent(PointerEventType.Move, start)
            scene.sendPointerEvent(PointerEventType.Press, start, buttons = held, button = button)
            for (step in 1..STEPS) {
                scene.sendPointerEvent(PointerEventType.Move, start + drag * (step.toFloat() / STEPS), buttons = held)
                scene.render(step * FRAME)
            }
            scene.sendPointerEvent(PointerEventType.Release, start + drag, buttons = PointerButtons(), button = button)
            scene.render((STEPS + 1) * FRAME)
            return place - before
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val PANEL = "panel"
        const val STEPS = 10
        const val FRAME = 16_000_000L
        val ROW = 28.dp
    }
}
