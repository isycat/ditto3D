package com.isycat.ditto3d.viewport

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvToolKind
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** The flat view shows every line of a layout at every zoom, and a drag selects the box that it was drawn over. */
class UvWireTest {
    @Test
    fun everyLineIsDrawnAtEveryZoom() = runBlocking {
        val random = Random(3)
        val pairs = FloatArray(LINES * 4)
        for (line in 0 until LINES) {
            val u = random.nextFloat()
            val v = random.nextFloat()
            val length = if (line % 50 == 0) 0.6f else 0.01f
            pairs[line * 4] = u
            pairs[line * 4 + 1] = v
            pairs[line * 4 + 2] = u + (random.nextFloat() - 0.5f) * length
            pairs[line * 4 + 3] = v + (random.nextFloat() - 0.5f) * length
        }
        val wire = UvWire.of(UvOverlaySnapshot(pairs, ByteArray(LINES), LINES), kinds = 1) { 0 }
        for (scale in listOf(90f, 700f, 5000f, 32000f)) {
            val view = UvWireView(SIZE / 2 - scale * 0.4f, SIZE / 2 - scale * 0.6f, scale, SIZE, SIZE)
            val pixels = wire.draw(view, listOf(UvLineStyle(WHITE, 1f)))
            for (line in 0 until LINES) assertDrawn(pairs, line, view, pixels)
        }
    }

    /** Looks at the pixels under points along the line, two for each pixel of its length. */
    private fun assertDrawn(pairs: FloatArray, line: Int, view: UvWireView, pixels: ByteArray) {
        val x0 = view.originX + pairs[line * 4] * view.scale
        val y0 = view.originY + (1f - pairs[line * 4 + 1]) * view.scale
        val x1 = view.originX + pairs[line * 4 + 2] * view.scale
        val y1 = view.originY + (1f - pairs[line * 4 + 3]) * view.scale
        val steps = ceil(hypot(x1 - x0, y1 - y0) * 2f).toInt().coerceIn(1, 4000)
        for (step in 0..steps) {
            val x = x0 + (x1 - x0) * step / steps
            val y = y0 + (y1 - y0) * step / steps
            if (min(x, y) < 1f || max(x, y) >= SIZE - 1f) continue
            val around = listOf(0 to 0, 1 to 0, -1 to 0, 0 to 1, 0 to -1).maxOf { (dx, dy) ->
                alphaAt(pixels, x.toInt() + dx, y.toInt() + dy)
            }
            assertTrue(around > 0, "Line $line is missing at $x, $y at a scale of ${view.scale}")
        }
    }

    @Test
    fun linesThatCloseUpShadeTheViewEvenly() = runBlocking {
        val wire = UvWire.of(grid(400), kinds = 1) { 0 }
        val scale = 300f
        val pixels = wire.draw(UvWireView(100f, 100f, scale, 500, 500), listOf(UvLineStyle(WHITE, 1f, fades = true)))
        val inside = (110 until 390).flatMap { y -> (110 until 390).map { x -> pixels[(y * 500 + x) * 4 + 3].toInt() and 0xFF } }
        assertTrue(inside.max() - inside.min() <= 2, "${inside.min()}..${inside.max()}")
        assertTrue(inside.max() < 160, "What lies behind the lines still shows")
    }

    @Test
    fun aDenseLayoutLooksLikeTheSameLayoutDrawnAsPaths() {
        val light = grid(60)
        // The same lines and far away as many more as it takes to be dense.
        val many = UvWire.DENSE_EDGES + 1
        val pairs = light.edgePairs.copyOf(many * 4)
        for (at in light.edgePairs.size until pairs.size) pairs[at] = 90f + light.edgePairs[at % light.edgePairs.size]
        val dense = UvOverlaySnapshot(pairs, light.edgeFlags.copyOf(many), many)
        val images = listOf(light, dense).map { layout ->
            canvas(layout) { settle() }
        }
        for (top in 0 until HEIGHT step BLOCK) {
            for (left in 0 until WIDTH step BLOCK) {
                val (path, wire) = images.map { image -> blockBrightness(image, left, top) }
                assertTrue(abs(path - wire) < 30.0, "At $left, $top: $path as paths and $wire as a dense layout")
            }
        }
    }

    @Test
    fun aDragSelectsTheBoxItWasDrawnOverAfterZoomingAndPanning() {
        val boxes = ArrayList<List<Float>>()
        canvas(grid(200), onBox = { boxes += it }) {
            settle()
            val pointer = Offset(200f, 150f)
            sendPointerEvent(PointerEventType.Move, pointer)
            repeat(3) {
                sendPointerEvent(PointerEventType.Scroll, pointer, scrollDelta = Offset(0f, -3f))
                frame()
            }
            drag(PointerButton.Tertiary, pointer, Offset(260f, 170f))
            val zoomed = settle()
            val from = Offset(150f, 100f)
            val to = Offset(330f, 260f)
            drag(PointerButton.Primary, from, to)
            val box = boxes.single()
            // The lines of the grid lie 1/200 apart. Those between the corners of the drag, counted in the picture, fit the box.
            val row = 181
            val lines = (from.x.toInt() until to.x.toInt()).map { brightness(zoomed[row * WIDTH + it]) }
            val spacing = (to.x - from.x) / ((box[2] - box[0]) * 200)
            val peaks = lines.indices.filter {
                it in 2..lines.size - 3 && lines[it] == lines.subList(it - 2, it + 3).max() &&
                    lines[it] > lines[it - 2] + 8
            }
            assertTrue(peaks.size >= 3, "The picture shows lines: $lines")
            for (peak in peaks) {
                val u = box[0] + (peak + 0.5f) / (to.x - from.x) * (box[2] - box[0])
                val away = abs(u * 200 - Math.round(u * 200)) * spacing
                assertTrue(away < 1.5f, "The line at $peak is $away pixels from where the box has it")
            }
        }
    }

    @Test
    fun aMillionTrianglesDoNotHoldUpTheView() {
        canvas(grid(700)) {
            settle()
            val pointer = Offset(200f, 150f)
            sendPointerEvent(PointerEventType.Move, pointer)
            val took = ArrayList<Double>()
            repeat(40) { step ->
                val start = System.nanoTime()
                if (step % 2 == 0) {
                    sendPointerEvent(PointerEventType.Scroll, pointer, scrollDelta = Offset(0f, -1f))
                } else {
                    sendPointerEvent(PointerEventType.Move, pointer + Offset(step.toFloat(), 3f))
                }
                frame()
                took += (System.nanoTime() - start) / 1e6
            }
            assertTrue(took.sorted()[20] < 50.0, "$took")
        }
    }

    private fun ImageComposeScene.drag(button: PointerButton, from: Offset, to: Offset) {
        val held = PointerButtons(isPrimaryPressed = button == PointerButton.Primary, isTertiaryPressed = button == PointerButton.Tertiary)
        sendPointerEvent(PointerEventType.Move, from)
        sendPointerEvent(PointerEventType.Press, from, buttons = held, button = button)
        for (step in 1..4) {
            sendPointerEvent(PointerEventType.Move, from + (to - from) * (step / 4f), buttons = held)
            frame()
        }
        sendPointerEvent(PointerEventType.Release, to, buttons = PointerButtons(), button = button)
        frame()
    }

    private var nanos = 0L

    private fun ImageComposeScene.frame(): Image {
        nanos += 16_666_667L
        return render(nanos)
    }

    /** The picture once the background work is done: when it stays the same for a while. */
    private fun ImageComposeScene.settle(): IntArray {
        var last = IntArray(0)
        var same = 0
        repeat(200) {
            val now = pixelsOf(frame())
            same = if (now.contentEquals(last)) same + 1 else 0
            last = now
            if (same >= 12) return now
            Thread.sleep(25)
        }
        return last
    }

    private fun pixelsOf(image: Image): IntArray {
        val bitmap = image.toComposeImageBitmap()
        return IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
    }

    private fun <T> canvas(layout: UvOverlaySnapshot, onBox: (List<Float>) -> Unit = {}, use: ImageComposeScene.() -> T): T {
        val interactions = UvCanvasInteractions(
            onClickSelect = { _, _, _ -> },
            onBoxSelect = { minU, minV, maxU, maxV, _ -> onBox(listOf(minU, minV, maxU, maxV)) },
            onTransformStep = { _, _, _, _, _, _ -> },
            onTransformFinish = {},
        )
        val scene = ImageComposeScene(width = WIDTH, height = HEIGHT, density = Density(1f)) {
            Ditto3dTheme { UvEditorCanvas(layout, null, UvBackdropMode.None, UvToolKind.Select, 1, interactions) }
        }
        return try {
            scene.frame()
            scene.use()
        } finally {
            scene.close()
        }
    }

    private fun brightness(argb: Int) = (argb shr 16 and 0xFF) + (argb shr 8 and 0xFF) + (argb and 0xFF)

    private fun blockBrightness(image: IntArray, left: Int, top: Int): Double =
        (0 until BLOCK * BLOCK).map { brightness(image[(top + it / BLOCK) * WIDTH + left + it % BLOCK]) }.average()

    private fun alphaAt(pixels: ByteArray, x: Int, y: Int) = pixels[(y * SIZE + x) * 4 + 3].toInt() and 0xFF

    /** A sheet of [n] by [n] quads, each cut into two triangles, that fills the tile. */
    private fun grid(n: Int): UvOverlaySnapshot {
        val pairs = ArrayList<Float>()
        fun line(x0: Int, y0: Int, x1: Int, y1: Int) = listOf(x0, y0, x1, y1).forEach { pairs += it / n.toFloat() }
        for (y in 0..n) {
            for (x in 0..n) {
                if (x < n) line(x, y, x + 1, y)
                if (y < n) line(x, y, x, y + 1)
                if (x < n && y < n) line(x, y, x + 1, y + 1)
            }
        }
        return UvOverlaySnapshot(pairs.toFloatArray(), ByteArray(pairs.size / 4), pairs.size / 4)
    }

    private companion object {
        const val LINES = 30_000
        const val SIZE = 400
        const val WIDTH = 600
        const val HEIGHT = 400
        const val BLOCK = 20
        const val WHITE = -1
    }
}
