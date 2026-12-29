package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.StepContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ditto3D's own pictures in place of those that a project only names. */
class SppStockTest : SppProjectTest() {
    private fun named(name: String, vararg inputs: Thing) = thing(
        "DataSourceProcedural",
        "channelTypes" to id(-1),
        "opacity" to float(1f),
        "procedural" to one(thing("DataProcedural", "urlToSbsRes" to text("resource://shelf/$name/$name?version="))),
        "sourcesInputs" to many(inputs.toList()),
    )

    private val line = stroke(0.3f to 0.5f, 0.7f to 0.5f)

    @Test
    fun barkInStrokesHasItsOwnColorAndHeight() = test {
        val painted = strokes("DataActionPaint", named("stylized_wood_bark"), 0.5f, 1f, line)
        val painting = read(project(document(set("Body", id, listOf(layer("Trunk", painting(painted)))))))
        val content = assertIs<LayerContent.Steps>(painting.sets.single().layers.single().content)
        assertTrue(content.redrawn)
        val run = assertIs<StepContent.Strokes>(content.steps.steps.single().content).runs.single()
        val paints = run.paints.associateBy { it.channel }
        val color = load(assertIs<PaintSource.Picture>(paints.getValue(Standard.BaseColor).source).picture)
        val shades = List(color.width) { color.value(it, color.height / 2) }
        assertTrue(shades.max() - shades.min() > 0.1f)
        val height = assertIs<PaintSource.Picture>(paints.getValue(Standard.Height).source)
        val heights = load(height.picture).let { picture ->
            List(picture.width) { picture.value(it, picture.height / 2) * height.gain + height.bias }
        }
        assertTrue(heights.all { it in 0f..1f })
        assertEquals(0.5f, heights.average().toFloat(), 0.25f)
        assertEquals(listOf(PaintingIssue.Similar), painting.notes.map { it.issue }.distinct())
    }

    @Test
    fun planksFillLayersWithTheirGrain() = test {
        val painting = read(project(document(set("Body", id, listOf(layer("Door", fill(named("stylized_wood_plain"))))))))
        val maps = assertIs<LayerContent.Pixels>(painting.sets.single().layers.single().content).maps
        for (channel in listOf(Standard.BaseColor, Standard.Roughness)) {
            val shown = maps.getValue(channel).load()
            val values = List(size * size) { shown.value(it % size, it / size) }
            assertTrue(values.max() - values.min() > 0.02f, "$channel")
        }
        assertEquals(listOf(PaintingIssue.Similar), painting.notes.map { it.issue })
    }

    @Test
    fun concreteFillsMasksWithItsPattern() = test {
        val masked = layer("Muck", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(fill(named("grunge_concrete_burnt"))), white = true)
        val painting = read(project(document(set("Body", id, listOf(masked)))))
        val mask = assertIs<MaskContent.Pixels>(assertNotNull(painting.sets.single().layers.single().mask).content).picture.load()
        val strengths = List(size * size) { mask.value(it % size, it / size) }
        assertTrue(strengths.max() - strengths.min() > 0.3f)
        assertTrue(strengths.average() in 0.2..0.8)
        assertEquals(listOf(PaintingIssue.Similar), painting.notes.map { it.issue })
    }

    @Test
    fun aTipWithoutItsPictureGetsOneThatIsAlike() = test {
        val url = "resource://shelf/Kyle%20Brush%20Presets%20alpha%2050/Kyle%20Brush%20Presets%20alpha%2050?version="
        val picture = thing("DataSourceBitmap", "bitmap" to one(thing("DataBitmap", "urlToBitmapRes" to text(url))))
        val painted = strokes(
            "DataActionPaint",
            uniform(-1, 1f, 1f, 1f),
            0.5f,
            1f,
            line,
            tip = named("brush_maker_photoshop", picture),
        )
        val layer = readLayer(layer("Sponge", painting(painted)))
        val run = assertIs<StepContent.Strokes>(assertIs<LayerContent.Steps>(layer.content).steps.steps.single().content).runs.single()
        assertIs<BrushTip.Picture>(run.brush.tip)
    }
}
