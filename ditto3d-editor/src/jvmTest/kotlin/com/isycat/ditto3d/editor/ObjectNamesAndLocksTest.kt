package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.PanelArea
import com.isycat.ditto3d.viewport.Ditto3dTheme
import org.jetbrains.skiko.MainUIDispatcher
import javax.swing.JPanel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.awt.event.KeyEvent as AwtKeyEvent

/** The hierarchy and the panel of the active object, as they are pressed and typed in. */
@OptIn(InternalComposeUiApi::class)
class ObjectNamesAndLocksTest {
    private var clock = 100_000L

    private fun ImageComposeScene.frames(count: Int = 20) = repeat(count) {
        clock += FRAME_MILLIS
        render(clock * NANOS_PER_MILLI)
    }

    private fun ImageComposeScene.press(at: Offset, secondary: Boolean = false) {
        val button = if (secondary) PointerButton.Secondary else PointerButton.Primary
        val held = PointerButtons(isPrimaryPressed = !secondary, isSecondaryPressed = secondary)
        sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        // A row's buttons are made whole once the pointer is on the row, which is a frame before any press.
        frames(2)
        sendPointerEvent(PointerEventType.Press, at, timeMillis = clock, buttons = held, button = button)
        frames(2)
        sendPointerEvent(PointerEventType.Release, at, timeMillis = clock, buttons = PointerButtons(), button = button)
        frames()
    }

    /** Puts [letter] in the field that has the keys, as the window sends it once its key is down. */
    private fun ImageComposeScene.type(letter: Char) {
        val typed = AwtKeyEvent(JPanel(), AwtKeyEvent.KEY_TYPED, clock, 0, AwtKeyEvent.VK_UNDEFINED, letter)
        sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = letter.code, nativeEvent = typed))
        frames(4)
    }

    private fun ImageComposeScene.key(key: Key) {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) sendKeyEvent(KeyEvent(key, type))
        frames(4)
    }

    /** Two spheres, the first of which is active. */
    private fun shown(work: suspend ArtistScene.(ImageComposeScene, first: Long, second: Long) -> Unit) =
        ArtistScene.paint({ it.primitives.sphere() }) {
            val second = doc.primitives.sphere()
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(second, "Second"), select = false)
            doc.renameObject(meshId, "First")
            doc.selectInHierarchy(setOf(meshId))
            settle()
            val places = firstPanelPlaces()
            val scene = ImageComposeScene(WIDTH, HEIGHT, Density(1f), MainUIDispatcher) {
                Ditto3dTheme {
                    val active = checkNotNull(doc.state.activeObject())
                    PanelArea(places, listOf(hierarchyPanel(doc), transformPanel(doc, active)), Modifier.fillMaxSize())
                }
            }
            try {
                scene.frames()
                work(scene, meshId, second)
            } finally {
                scene.close()
            }
        }

    @Test
    fun renameInTheHeadingsMenuRenamesThatObjectAlone() = shown { scene, first, second ->
        fun names() = listOf(first, second).map { doc.state.objectById(it)!!.name }
        scene.press(HEADING, secondary = true)
        scene.press(RENAME)
        scene.type('a')
        scene.key(Key.Enter)
        settle()
        assertEquals(listOf("a", "Second"), names())

        scene.press(HEADING, secondary = true)
        scene.press(RENAME)
        scene.type('b')
        scene.press(SECOND_ROW)
        settle()
        assertEquals(second, doc.state.activeObjectId)
        assertEquals(listOf("b", "Second"), names(), "Another object was chosen while the name was typed")
    }

    @Test
    fun aRowsLockLeavesTheChoiceAndOnePressOnTheRowStillChooses() = shown { scene, first, second ->
        scene.press(SECOND_LOCK)
        settle()
        assertTrue(doc.state.objectById(second)!!.locked)
        assertEquals(first, doc.state.activeObjectId)
        scene.press(SECOND_ROW)
        assertEquals(second, doc.state.activeObjectId)
        scene.press(SECOND_LOCK)
        settle()
        assertFalse(doc.state.objectById(second)!!.locked)
        scene.press(HEADING_LOCK)
        settle()
        assertTrue(doc.state.objectById(second)!!.locked)
    }

    private companion object {
        const val WIDTH = 1000
        const val HEIGHT = 600
        const val FRAME_MILLIS = 16L
        const val NANOS_PER_MILLI = 1_000_000L
        val HEADING = Offset(712f, 34f)
        val RENAME = HEADING + Offset(30f, 22f)
        val HEADING_LOCK = Offset(940f, 34f)
        val SECOND_ROW = Offset(90f, 141f)
        val SECOND_LOCK = Offset(228f, 141f)
    }
}
