package com.isycat.ditto3d.editor

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BarPlace
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.ViewportHudInsets
import org.jetbrains.skiko.MainUIDispatcher
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SculptBarTest {
    private val pinned get() = Ditto3dPreferencesPages.pinnedSculptBrushes

    @BeforeTest
    @AfterTest
    fun firstBrushes() = Ditto3dPreferencesPages.resetPinnedSculptBrushes()

    @Test
    fun aBrushLandsBetweenTheOnesItIsLetGoBetween() {
        val first = pinned
        placeSculptBrush(first[3], 6)
        assertEquals(first.take(3) + first.subList(4, 7) + first[3] + first.drop(7), pinned)
        placeSculptBrush(BrushKind.SnakeHook, 0)
        assertEquals(BrushKind.SnakeHook, pinned.first())
    }

    @Test
    fun aBrushIsDraggedAlongTheBarAndOntoMoreAndPressedToChooseIt() = onBar { doc, scene ->
        val first = pinned
        scene.drag(middleOf(0), middleOf(2) + Offset(6f, 0f))
        assertEquals(listOf(first[1], first[2], first[0]) + first.drop(3), pinned)
        assertEquals(BrushKind.Draw, doc.activeBrush, "Dragging a brush does not choose it")

        scene.drag(middleOf(1), middleOf(first.size))
        assertEquals(first - first[2], pinned.sortedBy(first::indexOf), "Let go on More, it leaves the bar")

        scene.drag(middleOf(0), middleOf(0))
        assertEquals(first[1], doc.activeBrush)
    }

    @Test
    fun theBarStandsUprightAtTheSideAndBrushesAreDraggedAlongIt() {
        val place = BarPlace("Left")
        onBar(place) { _, scene ->
            val first = pinned
            // More, the two menus and what stands between them are as many buttons as fit under the brushes.
            val top = (BAR_HEIGHT - (GRIP + (BUTTON + BUTTON_GAP) * (first.size + 3) + RULE)) / 2
            fun slot(button: Int) = Offset(BAR_MIDDLE, top + GRIP + BUTTON / 2 + button * (BUTTON + BUTTON_GAP))
            scene.drag(slot(0), slot(2) + Offset(0f, 6f))
            assertEquals(listOf(first[1], first[2], first[0]) + first.drop(3), pinned)
            assertTrue(place.at == BarPlace.At.Left, "Carrying a brush leaves the bar where it is")
        }
    }

    private fun onBar(place: BarPlace = BarPlace("Free|0|0"), check: (Ditto3dDocument, ImageComposeScene) -> Unit) = onWindowThread {
        val doc = emptyDocument(this)
        doc.activeBrush = BrushKind.Draw
        try {
            val scene = ImageComposeScene(BAR_WIDTH, BAR_HEIGHT, Density(1f), MainUIDispatcher) {
                Ditto3dTheme { SculptActionBar(doc, place, NO_PANELS) }
            }
            try {
                scene.render(0L)
                check(doc, scene)
            } finally {
                scene.close()
            }
        } finally {
            doc.awaitIdle()
        }
    }

    private var now = 0L

    private fun ImageComposeScene.drag(from: Offset, to: Offset) {
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, from)
        sendPointerEvent(PointerEventType.Press, from, buttons = held, button = PointerButton.Primary)
        for (step in 1..STEPS) {
            sendPointerEvent(PointerEventType.Move, from + (to - from) * (step / STEPS.toFloat()), buttons = held)
            render(++now * FRAME_NS)
        }
        sendPointerEvent(PointerEventType.Release, to, buttons = PointerButtons(), button = PointerButton.Primary)
        render(++now * FRAME_NS)
    }

    private fun middleOf(button: Int) = Offset(GRIP + BUTTON / 2 + button * (BUTTON + BUTTON_GAP), BAR_MIDDLE)

    private companion object {
        val NO_PANELS = ViewportHudInsets(headsUpTop = 0.dp, start = 0.dp, end = 0.dp)
        const val BAR_WIDTH = 700
        const val BAR_HEIGHT = 700
        const val GRIP = 24f
        const val RULE = 11f
        const val BUTTON = 36f
        const val BUTTON_GAP = 2f
        const val BAR_MIDDLE = 23f
        const val STEPS = 6
        const val FRAME_NS = 16_000_000L
    }
}
