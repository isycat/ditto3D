package com.isycat.ditto3d.viewport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Every drag that moves UVs ends, however it is interrupted, as the edit behind it stays open until then. */
class UvDragEndTest {
    private var tool by mutableStateOf(UvToolKind.Move)
    private var shown by mutableStateOf(true)
    private var open = false
    private var ends = 0
    private var at = Offset(300f, 200f)

    private val interactions = UvCanvasInteractions(
        onClickSelect = { _, _, _ -> },
        onBoxSelect = { _, _, _, _, _ -> },
        onTransformStep = { _, _, _, _, _, _ -> open = true },
        onTransformFinish = {
            open = false
            ends++
        },
    )

    @Test fun lifted() = dragged { release(PointerButton.Primary) }

    @Test fun pannedWithTheMiddleButton() = dragged {
        press(PointerButton.Tertiary, middle = true)
        move(middle = true)
        release(PointerButton.Tertiary, primary = true)
        release(PointerButton.Primary)
    }

    @Test fun switchedToAnotherTool() = dragged {
        tool = UvToolKind.Select
        render()
        assertFalse(open)
        move()
        release(PointerButton.Primary)
    }

    @Test fun leftTheWorkspace() = dragged {
        shown = false
        render()
    }

    private fun dragged(end: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width = 600, height = 400, density = Density(1f)) {
            Ditto3dTheme {
                if (shown) UvEditorCanvas(null, null, UvBackdropMode.Checker, tool, 1, interactions)
            }
        }
        try {
            scene.render(0L)
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.press(PointerButton.Primary)
            repeat(2) { scene.move() }
            assertTrue(open, "The drag moves the UVs")
            scene.end()
            assertFalse(open)
            assertEquals(1, ends)
        } finally {
            scene.close()
        }
    }

    private var nanos = 0L

    private fun ImageComposeScene.render() {
        nanos += FRAME_NANOS
        render(nanos)
    }

    private fun buttons(primary: Boolean, middle: Boolean) = PointerButtons(isPrimaryPressed = primary, isTertiaryPressed = middle)

    private fun ImageComposeScene.press(button: PointerButton, middle: Boolean = false) =
        sendPointerEvent(PointerEventType.Press, at, buttons = buttons(true, middle), button = button)

    private fun ImageComposeScene.move(middle: Boolean = false) {
        at += Offset(20f, 10f)
        sendPointerEvent(PointerEventType.Move, at, buttons = buttons(true, middle))
        render()
    }

    private fun ImageComposeScene.release(button: PointerButton, primary: Boolean = false) =
        sendPointerEvent(PointerEventType.Release, at, buttons = buttons(primary, false), button = button)

    private companion object {
        const val FRAME_NANOS = 16_666_667L
    }
}
