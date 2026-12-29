package com.isycat.ditto3d.viewport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projectToPixel
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** While a brush hides the system's pointer, either its ring or the dot shows where the pointer is. */
class BrushPointerMarkerTest {
    private val camera = OrbitCamera()
    private var ring by mutableStateOf<SculptCursorState?>(null)
    private var mode by mutableStateOf(LeftDragMode.SculptOrOrbit)
    private var frame = 0L

    @Test
    fun theDotShowsWhereTheBrushHasNoRing() = inViewport {
        sendPointerEvent(PointerEventType.Move, BESIDE_MODEL)
        assertTrue(dotAt(BESIDE_MODEL), "Nothing showed the pointer beside the model")

        val onModel = pixelOf(Vec3.ZERO)
        ring = SculptCursorState(Vec3.ZERO, Vec3.UNIT_Y, RADIUS)
        sendPointerEvent(PointerEventType.Move, onModel)
        assertFalse(dotAt(onModel), "The dot showed inside the ring")

        ring = null
        assertTrue(dotAt(onModel), "The dot did not come back when the ring went, with the pointer at rest")
    }

    @Test
    fun theDotFollowsADragThatLeavesTheRingBehind() = inViewport {
        val held = PointerButtons(isPrimaryPressed = true)
        val onModel = pixelOf(Vec3.ZERO)
        ring = SculptCursorState(Vec3.ZERO, Vec3.UNIT_Y, RADIUS, stroking = true)
        sendPointerEvent(PointerEventType.Move, onModel)
        sendPointerEvent(PointerEventType.Press, onModel, buttons = held, button = PointerButton.Primary)
        sendPointerEvent(PointerEventType.Move, BESIDE_MODEL, buttons = held)
        assertTrue(dotAt(BESIDE_MODEL), "Nothing showed the pointer once the stroke had left the model")
        sendPointerEvent(PointerEventType.Release, BESIDE_MODEL, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    @Test
    fun noDotBesideTheSystemsOwnPointer() = inViewport {
        sendPointerEvent(PointerEventType.Move, BESIDE_MODEL)
        assertTrue(dotAt(BESIDE_MODEL))
        mode = LeftDragMode.BoxSelect
        assertFalse(dotAt(BESIDE_MODEL), "The dot stayed with a tool that keeps the system's pointer")
        mode = LeftDragMode.SculptOrOrbit
        sendPointerEvent(PointerEventType.Exit, BESIDE_MODEL)
        assertFalse(dotAt(BESIDE_MODEL), "The dot stayed after the pointer had left")
    }

    private fun pixelOf(point: Vec3): Offset = camera.projectToPixel(point, WIDTH, HEIGHT)!!.let { Offset(it.first, it.second) }

    private fun ImageComposeScene.dotAt(at: Offset): Boolean {
        repeat(SETTLE_FRAMES) { render(frame++ * FRAME_NS) }
        val pixel = render(frame++ * FRAME_NS).toComposeImageBitmap().toPixelMap()[at.x.toInt(), at.y.toInt()]
        return pixel.red > BRIGHT && pixel.green > BRIGHT && pixel.blue > BRIGHT
    }

    private fun inViewport(check: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width = WIDTH, height = HEIGHT, density = Density(1f)) {
            Ditto3dTheme {
                Ditto3dViewport(
                    frameBitmap = null,
                    cameraProvider = { camera },
                    interactions = ViewportInteractions(
                        onViewportResize = { _, _ -> },
                        onOrbit = { _, _ -> },
                        onPan = { _, _ -> },
                        onZoom = {},
                        onTurn = { _, _ -> },
                    ),
                    leftDragMode = mode,
                    brushRing = { ring },
                )
            }
        }
        try {
            scene.render(frame++ * FRAME_NS)
            scene.check()
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val WIDTH = 600
        const val HEIGHT = 400
        const val RADIUS = 0.05f
        const val FRAME_NS = 16_000_000L
        const val SETTLE_FRAMES = 3
        const val BRIGHT = 0.8f
        val BESIDE_MODEL = Offset(100f, 320f)
    }
}
