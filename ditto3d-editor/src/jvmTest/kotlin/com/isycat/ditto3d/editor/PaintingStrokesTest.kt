package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.painting.ChannelBlend
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedMask
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingModel
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.Matrix
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.SizeSpace
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.core.strokes.StepPixels
import com.isycat.ditto3d.core.strokes.StrokeBrush
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.core.strokes.StrokeView
import com.isycat.ditto3d.core.strokes.TipLaying
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Layers and masks that come with the strokes that they were painted with. */
class PaintingStrokesTest {
    @Test
    fun aLayerKeepsItsStrokesAbovePixels() {
        val picture = StepPicture.New(PaintingPixels(1, 2, components = 1, PictureDepth.Bits8, byteArrayOf(-1, 0)))
        val pixels = LayerStep(StepContent.Pixels(listOf(StepPixels(Standard.Roughness, picture))))
        val line = strokes(run(StrokePaint(Standard.Roughness, PaintSource.Color(0.4f)), HIGH))
        importedStrokes(layer(LayerSteps(listOf(pixels, line)), Standard.Roughness)) { shown, doc ->
            assertEquals(listOf(255, 102, 0), listOf(0.95f, HIGH, 0.05f).map { shown.roughness(PAINTING_SIZE / 2, row(it)) })
            val set = doc.activePaintSet!!
            val held = assertNotNull(doc.paint.readSteps(set, doc.paint.readLayers(set).single().id, ofMask = false))
            assertIs<StepContent.Strokes>(held.steps.last().content)
        }
    }

    @Test
    fun aMaskKeepsItsStrokes() {
        val mask = ImportedMask(MaskContent.Steps(LayerSteps(listOf(strokes(run(StrokePaint(null, PaintSource.Color(1f)), HIGH))))))
        importedStrokes(fill(roughness = 0f), fill(roughness = 1f, mask = mask)) { shown, _ ->
            assertEquals(listOf(0, 255), listOf(LOW, HIGH).map { shown.roughness(PAINTING_SIZE / 2, row(it)) })
        }
    }

    @Test
    fun strokesOfNormalsBesideThoseOfTheHeightGetALayer() {
        val height = run(StrokePaint(Standard.Height, PaintSource.Color(1f)), HIGH)
        val normal = run(StrokePaint(Standard.Normal, PaintSource.Color(1f, 0.5f, 0.5f)), LOW)
        val steps = LayerSteps(listOf(strokes(height), strokes(normal)))
        importedStrokes(layer(steps, Standard.Height, Standard.Normal)) { _, doc ->
            val set = doc.activePaintSet!!
            val layers = doc.paint.readLayers(set)
            assertEquals(listOf(1 shl 3, 1 shl 4), layers.map { it.channelMask }.sorted())
            for (layer in layers) assertEquals(1, doc.paint.readSteps(set, layer.id, ofMask = false)?.steps?.size)
        }
    }

    @Test
    fun strokesInCustomChannelsUseTheNamesOfTheProject() {
        val taken = PaintingChannel.Custom("Roughness")
        val line = strokes(run(StrokePaint(taken, PaintSource.Color(1f)), HIGH))
        importedStrokes(layer(LayerSteps(listOf(line)), taken)) { _, doc ->
            val name = doc.state.projectSettings.customChannels().single().name
            val pixels = doc.paint.customChannelPreview(doc.activePaintSet!!, name)!!.pixels
            assertEquals(listOf(0, 0xFF), listOf(LOW, HIGH).map { pixels[row(it) * PAINTING_SIZE + PAINTING_SIZE / 2] and 0xFF })
        }
    }

    /** The model stands far from the origin, so the stroke misses it if its vertices were moved. */
    @Test
    fun strokesInAViewLandWhereTheModelIs() {
        val stroke = BrushStroke(listOf(PenPoint(0.25f, 0.75f, 0f)), view = StrokeView(moved(-10.5f, -5.5f, -5f), scaled(2f, 2f, -0.1f)))
        val brush = StrokeBrush(BrushTip.Round(1f), size = 0.2f, SizeSpace.Model, TipLaying.Tangent)
        val dab = StrokeRun(brush, listOf(StrokePaint(Standard.Roughness, PaintSource.Color(1f))), listOf(stroke))
        val layers = arrayOf(fill(roughness = 0f), layer(LayerSteps(listOf(strokes(dab))), Standard.Roughness))
        importedStrokes(*layers, model = FAR_PLANE) { shown, _ ->
            assertEquals(255, shown.roughness(PAINTING_SIZE / 4, row(HIGH)))
            assertEquals(0, shown.roughness(PAINTING_SIZE / 2, PAINTING_SIZE / 2))
        }
    }
}

private const val HIGH = 0.75f
private const val LOW = 0.25f

/** The row of texels at [v]. The first one is at the top. */
private fun row(v: Float) = ((1 - v) * PAINTING_SIZE).toInt()

private val FAR_PLANE = PaintingModel(
    "obj",
    """
    v 10 5 0
    v 11 5 0
    v 11 6 0
    v 10 6 0
    vt 0 0
    vt 1 0
    vt 1 1
    vt 0 1
    f 1/1 2/2 3/3 4/4
    """.trimIndent().encodeToByteArray(),
)

private fun importedStrokes(
    vararg layers: ImportedLayer,
    model: PaintingModel = PLANE,
    check: suspend (PbrTextureSet, Ditto3dDocument) -> Unit,
) = withDocument { doc ->
    doc.addPainting(
        "Made up",
        ImportedPainting(model, listOf(ImportedTextureSet("Skin", PAINTING_SIZE, PAINTING_SIZE, layers = layers.toList()))),
    )
    check(doc.texturesByMesh.getValue(doc.state.objectsById.values.first { it.isMesh }.id).single(), doc)
}

private fun layer(steps: LayerSteps, vararg channels: PaintingChannel) =
    ImportedLayer("Strokes", LayerContent.Steps(steps), channels = channels.associateWith { ChannelBlend() })

private fun strokes(vararg runs: StrokeRun) = LayerStep(StepContent.Strokes(runs.toList()))

/** A line across the flat texture at [v]. */
private fun run(paint: StrokePaint, v: Float) = StrokeRun(
    StrokeBrush(BrushTip.Round(0.9f), size = 0.2f, SizeSpace.Texture, TipLaying.Texture),
    listOf(paint),
    listOf(BrushStroke(listOf(PenPoint(0.1f, v, 0f), PenPoint(0.9f, v, 1f)))),
)

private fun moved(x: Float, y: Float, z: Float) = Matrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, y, z, 1f))
private fun scaled(x: Float, y: Float, z: Float) = Matrix(floatArrayOf(x, 0f, 0f, 0f, 0f, y, 0f, 0f, 0f, 0f, z, 0f, 0f, 0f, 0f, 1f))
