package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.exchange.hdf5.Hdf5File
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The kernel has to paint strokes as the painter does that takes its place in the browser. */
class SppKernelTest : SppProjectTest() {
    private val lines = arrayOf(stroke(0.2f to 0.3f, 0.7f to 0.6f), stroke(0.3f to 0.7f, 0.6f to 0.2f, mirrored = true))
    private val side = 512

    /** Paints the same [times] times, and shows the last one. */
    private suspend fun painted(kernel: SppKernel?, surface: SppSurface, vararg steps: Thing, times: Int = 1): Map<SppChannel, SppCanvas> {
        val file = Hdf5File.open(ByteArraySource(project(document(set("Body", id, emptyList())), mapOf(pictureFile()))))
        val place = SppWorkplace(
            file,
            surface,
            SppTexture(0, side, side),
            finished = emptyMap(),
            SppAnchors(emptyList(), null),
            kernel = kernel,
        )
        val channels = listOf(base to Standard.BaseColor, height to Standard.Height, roughness to Standard.Roughness)
            .map { (bit, target) -> SppChannel(bit, target) }
        // Each time from other objects, as in the copy of a layer.
        val renderings = List(times) {
            SppRendering(listOf(checkNotNull(SppObjectReader.read(ObjectWriter().file(painting(*steps))).root)), channels)
        }
        return renderings.map { SppPainter(place, it, channels).paint() }.last().mapKeys { checkNotNull(it.key) }
    }

    private suspend fun assertSame(vararg steps: Thing, times: Int = 1, model: SppScene = SppSceneReader.read(scene("Body slot" to id))) {
        val surface = SppSurface(SppTriangles(model))
        val kernel = assertNotNull(SppKernel.of(surface))
        val (ours, kernels) = kernel.use { listOf(null, it).map { by -> painted(by, surface, *steps, times = times) } }
        assertFalse(kernel.isOpen)
        for ((channel, canvas) in ours) {
            val other = kernels.entries.single { it.key.bit == channel.bit }.value
            assertTrue(canvas.coverage.max() > 0.4f, "$channel")
            for (pixel in canvas.coverage.indices) {
                val covered = canvas.coverage[pixel]
                assertEquals(covered, other.coverage[pixel], CLOSE, "Coverage of ${channel.target} at $pixel")
                for (at in pixel * canvas.components until (pixel + 1) * canvas.components) {
                    assertTrue(abs(canvas.values[at] - other.values[at]) * covered < CLOSE, "${channel.target} at $pixel")
                }
            }
        }
    }

    @Test
    fun plainPaintIsTheSame() = test {
        assertSame(
            strokes("DataActionPaint", uniform(-1, 0.8f, 0.4f, 0.2f, opacity = 0.7f), 0.3f, 0.6f, *lines),
            strokes("DataActionEraser", null, 0.2f, 0.5f, lines[1]),
            strokes("DataActionPaint", uniform(-1, 0.1f, 0.3f, 0.9f), 0.1f, 1f, lines[0]),
        )
    }

    @Test
    fun stampedPicturesAreTheSame() = test {
        val square = uniform(0, 0f, 0f, 0f)
        assertSame(
            strokes("DataActionPaint", picture(-1), 0.5f, 0.8f, *lines, tip = square),
            strokes("DataActionPaint", picture(-1), 0.4f, 1f, stroke(0.5f to 0.5f)),
        )
    }

    @Test
    fun smudgedPaintIsTheSame() = test {
        val paint = strokes("DataActionPaint", uniform(-1, 0.8f, 0.4f, 0.2f), 0.3f, 0.9f, *lines)
        assertSame(
            paint,
            strokes("DataActionSmudge", null, 0.2f, 1f, stroke(0.2f to 0.3f, 0.6f to 0.7f)),
            strokes("DataActionSmudge", null, 0.1f, 0.6f, *lines),
        )
    }

    /** The path zigzags over the ball and off its side, so its corners and the turns of the tip count. */
    @Test
    fun aTipThatFollowsItsPathOverABallIsTheSame() = test {
        val way = List(30) { 0.4f + it * 0.025f to if (it % 2 == 0) 0.5f else 0.52f }
        val brush = thing(
            "DataBrush",
            "brushSize" to float(0.3f),
            "flow" to float(1f),
            "alignment" to choice(3),
            "stampsEmitter" to one(thing("DataEmitterStroke", "spacing" to float(0.6f), "followPath" to flag(true))),
        )
        val paint = strokes("DataActionPaint", picture(-1), 0.3f, 1f, stroke(*way.toTypedArray()), tip = uniform(0, 0f, 0f, 0f))
        assertSame(paint.with("brush" to one(brush)), model = ball(rows = 96))
    }

    @Test
    fun paintThatIsRememberedIsTheSame() = test {
        assertSame(
            strokes("DataActionPaint", uniform(-1, 0.8f, 0.4f, 0.2f, opacity = 0.7f), 0.3f, 0.6f, *lines),
            strokes("DataActionPaint", picture(-1), 0.4f, 1f, stroke(0.5f to 0.5f)),
            strokes("DataActionEraser", null, 0.2f, 0.5f, lines[1]),
            times = 2,
        )
    }

    private companion object {
        const val CLOSE = 0.002f
    }
}
