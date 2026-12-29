package com.isycat.ditto3d.viewport

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.NumberField
import toolkit.ui.LocalTextFocus
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TypingWatchTest {
    @Test
    fun aSharedFieldCountsAsTypingUntilItIsLeft() {
        val elsewhere = FocusRequester()
        val focus = TextFocus()
        val focused = FocusedPlace()
        val scene = ImageComposeScene(width = 300, height = 200, density = Density(1f)) {
            CompositionLocalProvider(LocalTextFocus provides focus) {
                Ditto3dTheme {
                    TypingWatch {
                        Column(Modifier.holdsFocused(focused)) {
                            NumberField(1.0, {}, "Radius", Modifier.fillMaxWidth())
                            Box(Modifier.fillMaxWidth().height(40.dp).focusRequester(elsewhere).focusable())
                        }
                    }
                }
            }
        }
        try {
            scene.settle()
            assertFalse(focus.typing)
            scene.press(IN_FIELD)
            scene.settle()
            assertTrue(focus.typing, "The app's keys would act while a shared field is typed in")
            assertTrue(focused.contains(IN_FIELD.x, IN_FIELD.y), "A press in the field would count as beside it")
            assertFalse(focused.contains(IN_FIELD.x, BELOW_FIELD), "A press beside the field would leave it open")
            elsewhere.requestFocus()
            scene.settle()
            assertFalse(focus.typing, "The app's keys would stay silent after the field is left")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.settle() = repeat(FRAMES) { render(it * FRAME_NANOS) }

    private fun ImageComposeScene.press(at: Offset) {
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, at)
        sendPointerEvent(PointerEventType.Press, at, buttons = held, button = PointerButton.Primary)
        sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    private companion object {
        const val FRAMES = 5
        const val FRAME_NANOS = 16_000_000L
        const val BELOW_FIELD = 60f
        val IN_FIELD = Offset(150f, 12f)
    }
}
