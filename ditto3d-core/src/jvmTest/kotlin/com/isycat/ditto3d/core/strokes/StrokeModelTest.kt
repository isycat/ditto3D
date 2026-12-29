package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StrokeModelTest {
    /** A square whose texture lies flat on it. */
    private val square = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 0f, 1f, 1f, 0f, 1f).let { uvs ->
        val positions = uvs.toList().chunked(2).flatMap { (u, v) -> listOf(u, v, 0f) }.toFloatArray()
        StrokeTriangles(positions, FloatArray(positions.size) { if (it % 3 == 2) 1f else 0f }, uvs, intArrayOf(0, 1))
    }
    private val brush = StrokeBrush(BrushTip.Round(1f), 0.2f, SizeSpace.Texture, TipLaying.Texture)

    /** Shows just the square, from half its width away. */
    private val front = StrokeView(
        view = Matrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, -0.5f, -0.5f, -0.5f, 1f)),
        projection = Matrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, -1.02f, -1f, 0f, 0f, -0.202f, 0f)),
    )

    private fun line(y: Float) = BrushStroke(listOf(PenPoint(0.2f, y, 0f), PenPoint(0.8f, y, 1f)))
    private fun paint(opacity: Float) = StrokePaint(null, PaintSource.Color(1f), opacity)
    private fun StrokeAmounts.at(x: Int, y: Int): Float = texels.indexOf(y * SIDE + x).let { if (it < 0) 0f else amounts[it] }

    private fun <T> onSquare(use: suspend (StrokeModel) -> T): T = assertNotNull(strokeModelOf(square)).use { runBlocking { use(it) } }

    @Test
    fun strokesOfARunAreMixedWithTheirOpacity() = onSquare { model ->
        val twice = StrokeRun(brush, listOf(paint(0.5f), paint(1f), paint(0.5f)), listOf(line(0.75f), line(0.75f)))
        val once = StrokeRun(brush, listOf(paint(1f)), listOf(line(0.25f)))
        val (first, second) = model.paint(listOf(twice, once), null, SIDE, SIDE)
        assertEquals(0.75f, first[0].at(32, 16), 1e-4f)
        assertEquals(1f, first[1].at(32, 16), 1e-4f)
        assertSame(first[0], first[2])
        assertEquals(0f, first[0].at(32, 48))
        assertEquals(1f, second[0].at(32, 48), 1e-4f)
    }

    @Test
    fun onlyTheFacesOfTheSlotArePainted() = onSquare { model ->
        val wrapped = brush.copy(sizeSpace = SizeSpace.Model, laying = TipLaying.Wrapped)
        val run = StrokeRun(wrapped, listOf(paint(1f)), listOf(line(0.5f).copy(view = front)))
        val lower = model.paint(listOf(run), 0, SIDE, SIDE)[0][0]
        assertTrue(lower.at(44, 34) > 0f && lower.at(20, 30) == 0f)
    }

    @Test
    fun aStampedPictureGivesColors() = onSquare { model ->
        val red = PaintingPixels(1, 1, 3, PictureDepth.Bits8, byteArrayOf(-1, 0, 51))
        val paint = StrokePaint(PaintingChannel.Standard.BaseColor, PaintSource.Picture(StepPicture.New(red)))
        val run = StrokeRun(brush, listOf(paint), listOf(line(0.5f)))
        // The model remembers the picture.
        val painted = List(2) { model.paint(listOf(run), null, SIDE, SIDE)[0][0] }.last()
        assertEquals(3, painted.components)
        val middle = painted.texels.indexOf(32 * SIDE + 32)
        listOf(1f, 0f, 0.2f).forEachIndexed { at, part -> assertEquals(part, painted.colors[middle * 3 + at], 1e-6f) }
    }

    @Test
    fun strokesDragWhatIsPainted() = onSquare { model ->
        val sources = IntArray(SIDE * SIDE) { it }
        val gray = StrokeCanvas(1, FloatArray(SIDE * SIDE) { 0.5f }, FloatArray(SIDE * SIDE) { if (it % SIDE < 20) 1f else 0f })
        val color = StrokeCanvas(3, FloatArray(SIDE * SIDE * 3) { (it % 3) / 4f }, gray.coverage.copyOf())
        val stroke = BrushStroke(listOf(PenPoint(0.25f, 0.5f, 0f), PenPoint(0.5f, 0.5f, 1f)))
        val runs = listOf(StrokeRun(brush.copy(spacing = 0.1f), emptyList(), listOf(stroke)))
        model.smudge(runs, null, SmudgedCanvases(SIDE, SIDE, sources, ByteArray(SIDE * SIDE), listOf(gray, color)))
        val middle = 32 * SIDE + 28
        assertTrue(gray.coverage[middle] > 0.3f)
        assertContentEquals(gray.coverage, color.coverage)
        assertEquals(0.5f, gray.values[middle], 1e-5f)
        assertEquals(0.25f, color.values[middle * 3 + 1], 1e-5f)
        // Beside its way, all stays.
        assertEquals(0f, gray.coverage[10 * SIDE + 28])
    }

    @Test
    fun aModelWithoutTrianglesTakesNoStrokes() {
        val nothing = FloatArray(0)
        assertNull(strokeModelOf(StrokeTriangles(nothing, nothing, nothing, IntArray(0))))
    }

    private companion object {
        const val SIDE = 64
    }
}
