package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class TwoFingersTest {
    private val heard = ArrayList<String>()
    private val pinches = ArrayList<PinchStep>()
    private var time = 0L

    @Test
    fun theSecondFingerTakesTheViewOver() = on({ Listener() }) {
        fingers(PointerEventType.Press, listOf(LEFT))
        fingers(PointerEventType.Move, listOf(LEFT + Offset(20f, 0f)))
        assertEquals(listOf("press", "step"), heard)
        val moved = LEFT + Offset(20f, 0f)
        fingers(PointerEventType.Press, listOf(moved, RIGHT))
        assertEquals(listOf("press", "step", "give up", "begin"), heard)
        heard.clear()
        fingers(PointerEventType.Move, listOf(moved + Offset(-30f, 40f), RIGHT + Offset(30f, 40f)))
        fingers(PointerEventType.Release, listOf(moved + Offset(-30f, 40f), RIGHT + Offset(30f, 40f)), lifted = 1)
        fingers(PointerEventType.Move, listOf(moved + Offset(50f, 90f)))
        fingers(PointerEventType.Release, listOf(moved + Offset(50f, 90f)), lifted = 0)
        assertEquals(listOf("pinch", "end"), heard)
        val pinch = pinches.single()
        assertEquals(Offset(0f, 40f), pinch.moved)
        assertTrue(pinch.zoom > 1.1f, "Zoomed by ${pinch.zoom}")
        heard.clear()
        fingers(PointerEventType.Press, listOf(LEFT))
        fingers(PointerEventType.Release, listOf(LEFT), lifted = 0)
        assertEquals(listOf("press", "release", "click"), heard, "The next finger has its press and click")
    }

    @Test
    fun aFrameHasOnePinch() = on({ Listener() }) {
        fingers(PointerEventType.Press, listOf(LEFT))
        fingers(PointerEventType.Press, listOf(LEFT, RIGHT))
        for (step in 1..10) {
            val apart = Offset(5f * step, 0f)
            fingers(PointerEventType.Move, listOf(LEFT - apart, RIGHT + apart + Offset(2f * step, 0f)), draws = step == 10)
        }
        val pinch = pinches.single()
        assertEquals(10f, pinch.moved.x, 0.01f)
        assertEquals(320f / 200f, pinch.zoom, 0.01f)
    }

    @Test
    fun aMoveOfUvsIsTakenBack() {
        val interactions = UvCanvasInteractions(
            onClickSelect = { _, _, _ -> heard += "click" },
            onBoxSelect = { _, _, _, _, _ -> heard += "box" },
            onTransformStep = { _, _, _, _, _, _ -> heard += "move" },
            onTransformFinish = { heard += "finish" },
            onTransformCancel = { heard += "cancel" },
        )
        on({ UvEditorCanvas(null, null, UvBackdropMode.Checker, UvToolKind.Move, 1, interactions) }) {
            fingers(PointerEventType.Press, listOf(LEFT))
            fingers(PointerEventType.Move, listOf(LEFT + Offset(20f, 0f)))
            fingers(PointerEventType.Press, listOf(LEFT + Offset(20f, 0f), RIGHT))
            fingers(PointerEventType.Move, listOf(LEFT, RIGHT + Offset(20f, 0f)))
            fingers(PointerEventType.Release, listOf(LEFT, RIGHT), lifted = 1)
            fingers(PointerEventType.Release, listOf(LEFT), lifted = 0)
        }
        assertEquals(listOf("move", "cancel"), heard)
    }

    @Composable
    private fun Listener() = Box(
        Modifier.fillMaxSize().viewportPointerSteps(
            onStep = { heard += "step" },
            onPrimaryClick = { _, _, _, _ -> heard += "click" },
            onPrimaryPress = { heard += "press" },
            onPrimaryRelease = { _, _, _, _ -> heard += "release" },
            onGiveUp = { heard += "give up" },
            onPinchStart = { heard += "begin" },
            onPinch = {
                heard += "pinch"
                pinches += it
            },
            onPinchEnd = { heard += "end" },
        ),
    )

    private fun on(content: @Composable () -> Unit, test: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width = 600, height = 400, density = Density(1f)) { Ditto3dTheme { content() } }
        try {
            scene.render(0L)
            scene.test()
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.fingers(type: PointerEventType, at: List<Offset>, lifted: Int = -1, draws: Boolean = true) {
        time += 16
        val pointers = at.mapIndexed { i, place -> ComposeScenePointer(PointerId(i.toLong()), place, i != lifted, PointerType.Touch) }
        sendPointerEvent(type, pointers, timeMillis = time)
        if (draws) render(time * 1_000_000)
    }

    private companion object {
        val LEFT = Offset(200f, 200f)
        val RIGHT = Offset(400f, 200f)
    }
}
