package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LayerStepBytesTest {
    private val known = StepPicture.Known(3, 8, 4, 1, PictureDepth.Bits16, srgb = false)
    private val matrix = Matrix(FloatArray(Matrix.SIZE) { it / 7f })

    private fun run(picture: StepPicture) = StrokeRun(
        StrokeBrush(
            BrushTip.Picture(picture, 0.2f, 0.7f),
            0.4f, SizeSpace.View, TipLaying.Tangent, 0.5f, 0.3f, 1.2f, true, 1.5f,
            BrushPressure(0.1f, 0.2f), BrushJitter(0.4f, 0.5f, 0.6f, 0.7f, nearby = true, alongPath = true), 0.3f,
        ),
        listOf(
            StrokePaint(PaintingChannel.Custom("Nässe"), PaintSource.Color(0.1f, 0.2f, 0.3f), 0.9f),
            StrokePaint(PaintingChannel.Standard.Opacity, PaintSource.Picture(picture, 0.8f, 0.1f)),
        ),
        listOf(
            BrushStroke(listOf(PenPoint(0.1f, 0.2f, 0f), PenPoint(0.3f, 0.4f, 1f)), listOf(PenPressure(0f, 0.5f)), seed = -5),
            BrushStroke(emptyList(), view = StrokeView(matrix, matrix)),
            BrushStroke(emptyList(), view = StrokeView(matrix, matrix, matrix)),
        ),
        0.6f,
        erases = true,
    )

    private val painted = PaintedStroke(
        onMask = true, erases = false, hasMaterial = true, channels = 5, radius = 0.1f, strength = 0.2f, hardness = 0.3f,
        color = listOf(0.4f, 0.5f, 0.6f, 0.7f), metallic = 0.8f, roughness = 0.9f, height = 0.11f, glow = listOf(1f, 2f, 3f),
        maskValue = 0.12f, dabs = 14,
    )

    private fun steps(picture: StepPicture): LayerSteps {
        val runs = listOf(
            run(picture),
            StrokeRun(StrokeBrush(BrushTip.Round(0.8f), 0.1f), emptyList(), emptyList()),
            StrokeRun(StrokeBrush(BrushTip.Square, 0.1f), listOf(StrokePaint(null, PaintSource.Color(1f))), emptyList()),
        )
        val pixels = listOf(StepPixels(PaintingChannel.Standard.Roughness, picture, picture), StepPixels(null, picture))
        return LayerSteps(
            listOf(
                LayerStep(StepContent.Strokes(runs, keep = false), "Étoile", visible = false, StepBlend.SignedAdd, 0.7f, source = 2),
                LayerStep(StepContent.Pixels(pixels)),
                LayerStep(StepContent.Known(isPatch = true), source = 1),
                LayerStep(StepContent.Painted(painted)),
            ),
            start = 0.25f,
        )
    }

    @Test
    fun stepsComeBackAsTheyWere() {
        val steps = steps(known)
        val encoded = LayerStepBytes.encode(steps)
        assertEquals(steps, LayerStepBytes.decode(encoded.bytes))
        assertEquals(emptyList(), encoded.pictures)
    }

    @Test
    fun newPicturesAreHandedOverOnce() {
        val new = StepPicture.New(PaintingPixels(1, 1, 1, PictureDepth.Bits8, ByteArray(1)))
        assertSame(new, LayerStepBytes.encode(steps(new)).pictures.single())
    }
}
