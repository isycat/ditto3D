package com.isycat.ditto3d.viewport

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.OrbitCamera
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FRAME = 16_000_000L
private const val STEPS = 4

/** What each drag over the 3D view does. A redesign that loses one of them fails here. */
@OptIn(ExperimentalComposeUiApi::class)
class ViewportDragsTest {
    private val ctrl = PointerKeyboardModifiers(isCtrlPressed = true)
    private val alt = PointerKeyboardModifiers(isAltPressed = true)
    private val shift = PointerKeyboardModifiers(isShiftPressed = true)
    private val ctrlAlt = PointerKeyboardModifiers(isCtrlPressed = true, isAltPressed = true)

    @Test fun theLeftButtonTurnsAnObject() = assertEquals("orbit", drag(LeftDragMode.Orbit, PointerButton.Primary))

    @Test fun altAndTheLeftButtonTurnInEveryMode() =
        LeftDragMode.entries.forEach { assertEquals("orbit", drag(it, PointerButton.Primary, alt), it.name) }

    @Test fun theMiddleButtonTurnsTheViewInEveryModeAndMovesItWithShift() = LeftDragMode.entries.forEach {
        assertEquals("orbit", drag(it, PointerButton.Tertiary), it.name)
        assertEquals("pan", drag(it, PointerButton.Tertiary, shift), it.name)
    }

    @Test fun theRightButtonMovesTheViewAndTurnsItWhereTheLeftOneSelects() {
        assertEquals("pan", drag(LeftDragMode.Orbit, PointerButton.Secondary))
        assertEquals("pan", drag(LeftDragMode.SculptOrOrbit, PointerButton.Secondary))
        for (mode in SELECTING) {
            assertEquals("orbit", drag(mode, PointerButton.Secondary), mode.name)
            assertEquals("pan", drag(mode, PointerButton.Secondary, shift), mode.name)
        }
    }

    @Test fun theLeftButtonSelectsWithTheToolInHand() =
        assertEquals(listOf("box", "circle", "lasso"), SELECTING.map { drag(it, PointerButton.Primary) })

    @Test fun aBrushOnTheMeshHasTheLeftButton() = assertEquals(
        "tool",
        drag(LeftDragMode.SculptOrOrbit, PointerButton.Primary, onMesh = true),
    )

    @Test fun ctrlAltAdjustsTheBrushAlsoOnTheMesh() {
        assertEquals("brush", drag(LeftDragMode.SculptOrOrbit, PointerButton.Primary, ctrlAlt, onMesh = true))
        assertEquals("orbit", drag(LeftDragMode.SculptOrOrbit, PointerButton.Primary, ctrl))
    }

    @Test fun theWheelZooms() {
        val done = mutableSetOf<String>()
        view(LeftDragMode.Orbit, onMesh = false, done) { scene ->
            scene.sendPointerEvent(PointerEventType.Scroll, FROM, scrollDelta = Offset(0f, 1f))
            scene.render(FRAME)
            scene.render(2 * FRAME)
        }
        assertEquals(setOf("zoom"), done)
    }

    private fun drag(
        mode: LeftDragMode,
        button: PointerButton,
        keys: PointerKeyboardModifiers = PointerKeyboardModifiers(),
        onMesh: Boolean = false,
    ): String {
        val done = mutableSetOf<String>()
        val held = PointerButtons(
            isPrimaryPressed = button == PointerButton.Primary,
            isSecondaryPressed = button == PointerButton.Secondary,
            isTertiaryPressed = button == PointerButton.Tertiary,
        )
        view(mode, onMesh, done) { scene ->
            scene.sendPointerEvent(PointerEventType.Press, FROM, buttons = held, keyboardModifiers = keys, button = button)
            var at = FROM
            for (step in 1..STEPS) {
                at += if (step % 2 == 0) Offset(20f, 0f) else Offset(0f, 20f)
                scene.sendPointerEvent(PointerEventType.Move, at, buttons = held, keyboardModifiers = keys)
                scene.render(step * FRAME)
            }
            scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), keyboardModifiers = keys, button = button)
            scene.render((STEPS + 1) * FRAME)
        }
        return done.joinToString()
    }

    private fun view(mode: LeftDragMode, onMesh: Boolean, done: MutableSet<String>, use: (ImageComposeScene) -> Unit) {
        val interactions = ViewportInteractions(
            onViewportResize = { _, _ -> },
            onOrbit = { _, _ -> done += "orbit" },
            onPan = { _, _ -> done += "pan" },
            onZoom = { done += "zoom" },
            onTurn = { _, _ -> },
            onPrimaryDrag = { done += "tool" },
            isPrimaryToolDragActive = { onMesh },
            onBoxSelect = { _, _, _, _, _, _ -> done += "box" },
            onCircleSelect = { _, _, _, _, _ -> done += "circle" },
            onLassoSelect = { _, _, _ -> done += "lasso" },
            matchesBrushGesture = { _, _, ctrl, alt, _ -> ctrl && alt },
            onBrushAdjust = { _, _ -> done += "brush" },
        )
        val scene = ImageComposeScene(width = 600, height = 400, density = Density(1f)) {
            Ditto3dTheme { Ditto3dViewport(null, { OrbitCamera() }, interactions, leftDragMode = mode, small = true) }
        }
        try {
            scene.render(0L)
            scene.sendPointerEvent(PointerEventType.Move, FROM)
            use(scene)
        } finally {
            scene.close()
        }
    }

    private companion object {
        val FROM = Offset(200f, 200f)
        val SELECTING = listOf(LeftDragMode.BoxSelect, LeftDragMode.CircleSelect, LeftDragMode.LassoSelect)
    }
}
