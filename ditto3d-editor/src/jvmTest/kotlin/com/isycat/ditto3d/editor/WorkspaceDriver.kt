package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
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
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.viewport.Ditto3dTheme
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.jetbrains.skiko.MainUIDispatcher
import toolkit.ui.LocalTextFocus
import toolkit.ui.TextFocus
import javax.swing.JPanel
import java.awt.event.KeyEvent as AwtKeyEvent

private const val FRAMES = 20
private val DIGITS = mapOf(Key.Zero to '0'.code, Key.Five to '5'.code)
private const val FRAME_NANOS = 16_000_000L

/** The whole workspace of [doc], 1600 by 1000 less what is [above] it, with a mouse and a keyboard. For [onWindowThread]. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
internal class WorkspaceDriver(val doc: Ditto3dDocument, above: Dp = 0.dp) : AutoCloseable {
    private val typing = TextFocus()
    private val scene = ImageComposeScene(1600, 1000, Density(1f), MainUIDispatcher) {
        CompositionLocalProvider(LocalTextFocus provides typing) {
            Ditto3dTheme { Ditto3dWorkspace(doc, Modifier.padding(top = above).fillMaxSize()) }
        }
    }
    private var frame = 0

    init {
        sceneLayout.reset()
        TextFocus.keysIn(typing)
        draw()
    }

    fun draw() = repeat(FRAMES) { render() }

    private fun render(): Image = scene.render(++frame * FRAME_NANOS)

    fun press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        keyDown(key, ctrl, shift)
        keyUp(key, ctrl, shift)
        draw()
    }

    fun keyDown(key: Key, ctrl: Boolean = false, shift: Boolean = false) = key(key, KeyEventType.KeyDown, ctrl, shift)

    fun keyUp(key: Key, ctrl: Boolean = false, shift: Boolean = false) = key(key, KeyEventType.KeyUp, ctrl, shift)

    private fun key(key: Key, type: KeyEventType, ctrl: Boolean, shift: Boolean) {
        scene.sendKeyEvent(KeyEvent(key, type, DIGITS[key] ?: 0, isCtrlPressed = ctrl, isShiftPressed = shift))
    }

    /** Types [text] into the field that has the keyboard, as the window sends it once its keys are down. */
    fun type(text: String) {
        for (letter in text) {
            val typed = AwtKeyEvent(JPanel(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, letter)
            scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = letter.code, nativeEvent = typed))
        }
        draw()
    }

    fun click(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Move, at)
        draw()
        scene.sendPointerEvent(
            PointerEventType.Press,
            at,
            buttons = PointerButtons(isPrimaryPressed = true),
            button = PointerButton.Primary,
        )
        draw()
        scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Primary)
        draw()
    }

    fun move(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Move, at)
        render()
    }

    /** Presses at the first of [points], goes through the others, one for each frame, each followed by [then], and lets go. */
    inline fun drag(points: List<Offset>, then: () -> Unit = {}) {
        button(PointerEventType.Press, points.first(), held = true)
        for (point in points.drop(1)) {
            button(PointerEventType.Move, point, held = true)
            then()
        }
        button(PointerEventType.Release, points.last(), held = false)
        draw()
    }

    fun button(type: PointerEventType, at: Offset, held: Boolean) {
        val pressed = PointerButton.Primary.takeIf { type != PointerEventType.Move }
        scene.sendPointerEvent(type, at, buttons = PointerButtons(isPrimaryPressed = held), button = pressed)
        render()
    }

    /** What the fingers on the screen do, which are at [at] now. The one that is [lifted] is its place in there. */
    fun fingers(type: PointerEventType, at: List<Offset>, lifted: Int = -1) {
        val pointers = at.mapIndexed { i, place -> ComposeScenePointer(PointerId(i.toLong()), place, i != lifted, PointerType.Touch) }
        scene.sendPointerEvent(type, pointers, timeMillis = frame * FRAME_NANOS / 1_000_000)
        render()
    }

    /** Turns the wheel [away] from the hand. */
    fun wheel(at: Offset, away: Int) {
        repeat(away) { scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, -1f)) }
        draw()
    }

    /** What is drawn at [at], as ARGB. */
    fun picture(): Bitmap = Bitmap.makeFromImage(render())

    fun pixel(at: IntOffset): Int = picture().getColor(at.x, at.y)

    override fun close() {
        TextFocus.keysIn(TextFocus())
        scene.close()
    }
}
