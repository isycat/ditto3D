package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.MaskContent
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.strokes.BrushTip
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.PenPoint
import com.isycat.ditto3d.core.strokes.PenPressure
import com.isycat.ditto3d.core.strokes.StepBlend
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.TipLaying
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** How strokes of a project are handed over. */
class SppStepsTest : SppProjectTest() {
    @Test
    fun strokesStayStrokesWhereNothingButMixingFollows() = test {
        val line = stroke(0.25f to 0.5f, 0.75f to 0.5f, pressure = listOf(0.5f, 1f))
        val paint = strokes("DataActionPaint", uniform(roughness, 0.2f, 0.2f, 0.2f, opacity = 0.7f), 0.2f, 0.5f, line)
        val gray = fill(uniform(roughness, 0.4f, 0.4f, 0.4f))
        val above = fill(uniform(roughness, 0.5f, 0.5f, 0.5f), blending = listOf(blending(roughness, 4, 0.5f)))
        val content = assertIs<LayerContent.Steps>(readLayer(layer("Dirt", gray, painting(paint), above)).content)
        assertEquals(false, content.redrawn)
        val (below, strokes, multiplied) = content.steps.steps
        val floor = assertIs<StepContent.Pixels>(below.content).channels.single()
        assertEquals(0.4f, load(floor.picture).at(0.5f, 0.5f), 1e-3f)
        assertEquals(StepBlend.Multiply, multiplied.blend)
        val top = assertIs<StepContent.Pixels>(multiplied.content).channels.single()
        assertEquals(0.5f, load(assertNotNull(top.coverage)).at(0.5f, 0.5f), 1e-3f)

        val painted = assertIs<StepContent.Strokes>(strokes.content)
        assertTrue(painted.keep)
        val run = painted.runs.single()
        assertEquals(0.5f, run.opacity)
        assertEquals(listOf(StrokePaint(Standard.Roughness, PaintSource.Color(0.2f), 0.7f)), run.paints)
        assertEquals(BrushTip.Round(1f, SppTip.THIN_RIM, SppTip.ROUND_SIZE), run.brush.tip)
        assertEquals(TipLaying.Wrapped, run.brush.laying)
        assertEquals(0.5f, run.brush.pressure.leastSize)
        val pen = run.strokes.single()
        assertEquals(listOf(PenPoint(0.25f, 0.5f, 0f), PenPoint(0.75f, 0.5f, 1f)), pen.points)
        assertEquals(listOf(PenPressure(0f, 0.5f), PenPressure(1f, 1f)), pen.pressure)
        assertEquals(7, pen.seed)
    }

    @Test
    fun whatCanNotBeRepeatedBecomesPixels() = test {
        val white = uniform(0, 1f, 1f, 1f)
        val exact = strokes("DataActionPaint", white, 0.2f, 1f, stroke(0.25f to 0.5f))
        val dirt = thing(
            "DataSourceProcedural",
            "procedural" to one(
                thing(
                    "DataProcedural",
                    "urlToSbsRes" to text("resource://shelf/alpha_dirt_03/alpha_dirt_03?version=${"0".repeat(40)}.sbsar"),
                    "tweaks" to many(emptyList()),
                ),
            ),
        )
        val similar = strokes("DataActionPaint", white, 0.2f, 1f, stroke(0.75f to 0.5f), tip = dirt)
        val eraser = strokes("DataActionEraser", null, 0.1f, 1f, stroke(0.25f to 0.5f))

        suspend fun keptIn(vararg steps: Thing): List<Boolean> {
            val mask = readLayer(layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(painting(*steps)))).mask
            val content = assertIs<MaskContent.Steps>(assertNotNull(mask).content)
            val kept = content.steps.steps.map { assertIs<StepContent.Strokes>(it.content).keep }
            assertEquals(false in kept, content.redrawn)
            return kept
        }
        assertEquals(listOf(true, false, true), keptIn(exact, similar, exact))
        // An eraser takes away from all strokes of its step, so they can't be parted.
        assertEquals(listOf(false), keptIn(exact, similar, eraser))
        assertEquals(listOf(true), keptIn(exact, eraser))
    }

    @Test
    fun aBrushThatFollowsItsPathNeedsHalfAStepOfIt() = test {
        val lengths = listOf(0f, 0.02f, 0.03f, 0.3f)
        val lines = lengths.mapIndexed { i, length -> stroke(0.25f to 0.2f * (i + 1), 0.25f + length to 0.2f * (i + 1)) }

        val leaving = stroke(0.95f to 0.5f, 1.2f to 0.5f)

        // A step is 0.1 long, and the view is 2 wide.
        fun paint(follows: Boolean) = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.1f, 1f, *lines.toTypedArray(), leaving).with(
            "brush" to one(
                thing(
                    "DataBrush",
                    "brushSize" to float(0.1f),
                    "alignment" to choice(3),
                    "stampsEmitter" to one(thing("DataEmitterStroke", "spacing" to float(1f), "followPath" to flag(follows))),
                ),
            ),
        )
        for ((follows, painted) in listOf(false to lengths, true to lengths.takeLast(2))) {
            val mask = readLayer(layer("Bark", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(painting(paint(follows))))).mask
            val content = assertIs<MaskContent.Steps>(assertNotNull(mask).content)
            val run = assertIs<StepContent.Strokes>(content.steps.steps.single().content).runs.single()
            assertEquals(painted.size + 1, run.strokes.size)
            // The strokes that are painted here come out the same.
            val pixels = maskOf(painting(paint(follows)))
            assertEquals(lengths.map { it in painted }, lengths.indices.map { pixels.at(0.25f, 0.2f * (it + 1)) > 0.5f })
        }
    }

    /** Fills with [value] what is seen between two corners, or at a click if there is only one. */
    private fun filled(value: Float, granularity: Int, vararg corners: Pair<Float, Float>): Thing {
        val places = if (corners.size == 1) {
            listOf("position" to float(corners[0].first, corners[0].second))
        } else {
            corners.mapIndexed { i, (x, y) -> "position$i" to float(x, y) }
        }
        // Back from the view of the strokes in these tests.
        val toModel = FloatArray(16) { if (it % 5 == 0) 1f else 0f }.also {
            it[10] = -10f
            it[14] = 5f
        }
        val more = listOf(
            "color" to float(value, value, value),
            "granularity" to choice(granularity),
            "viewType" to choice(1),
            "projViewInvMatrix" to float(*toModel),
        )
        val hit = thing(if (corners.size == 1) "DataDecalHitPunctual" else "DataDecalHitRect", *(places + more).toTypedArray())
        return thing("DataActionDecal", "enabled" to flag(true), "hits" to many(listOf(hit)))
    }

    @Test
    fun masksFillTrianglesAndWholeParts() = test {
        // The square is cut from its lower left to its upper right.
        fun shownIn(mask: PaintingPixels) = listOf(mask.at(0.2f, 0.7f), mask.at(0.7f, 0.2f))
        assertEquals(listOf(1f, 0f), shownIn(maskOf(painting(filled(1f, 0, 0.1f to 0.8f, 0.3f to 0.6f)))))
        assertEquals(listOf(1f, 1f), shownIn(maskOf(painting(filled(1f, 0, 0.3f to 0.6f, 0.6f to 0.4f)))))
        assertEquals(listOf(1f, 1f), shownIn(maskOf(painting(filled(1f, 2, 0.1f to 0.8f, 0.3f to 0.6f)))))
        assertEquals(listOf(0f, 0f), shownIn(maskOf(painting(filled(1f, 2, 1.1f to 0.8f, 1.3f to 0.6f)))))
        assertEquals(listOf(0f, 1f), shownIn(maskOf(painting(filled(1f, 0, 0.7f to 0.2f)))))
        // A later one takes the place of an earlier one.
        assertEquals(listOf(1f, 0f), shownIn(maskOf(painting(filled(1f, 2, 0f to 0f, 1f to 1f), filled(0f, 0, 0.7f to 0.2f)))))
    }

    @Test
    fun strokesStayStrokesBesideFilledFaces() = test {
        val white = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 1f, stroke(0.25f to 0.5f))
        val mask = listOf(painting(white, filled(0f, 2, 0f to 0f, 1f to 1f), white))
        val content = assertNotNull(readLayer(layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = mask)).mask).content
        val steps = assertIs<MaskContent.Steps>(content).steps.steps.map { it.content }
        assertEquals(listOf(true, false, true), steps.map { it is StepContent.Strokes })
        val faces = assertIs<StepContent.Pixels>(steps[1]).channels.single()
        assertEquals(0f, load(faces.picture).at(0.5f, 0.5f))
        assertEquals(1f, load(assertNotNull(faces.coverage)).at(0.5f, 0.5f))
    }

    @Test
    fun strokesLieOnTheModelInItsOwnPlaceAndSize() = test {
        val center = floatArrayOf(3f, 1f, 2f)
        val scale = 2f
        val moved = scene("Body slot" to id, center = center, radius = scale)
        val dot = strokes("DataActionPaint", uniform(0, 1f, 1f, 1f), 0.2f, 1f, stroke(0.3f to 0.6f, mirrored = true))
        val document = document(set("Body", id, listOf(layer("Moss", fill(uniform(base, 1f, 1f, 1f)), mask = listOf(painting(dot))))))
        val mask = read(project(document, scene = moved)).sets.single().layers.single().mask
        val run = assertIs<StepContent.Strokes>(assertIs<MaskContent.Steps>(mask?.content).steps.steps.single().content).runs.single()
        assertEquals(0.4f, run.brush.size, 1e-6f)
        val seen = assertNotNull(run.strokes.single().view)

        fun square(at: (Vec3) -> Vec3): SppSurface {
            val corners = listOf(Vec3(-1f, -1f, 0f), Vec3(1f, -1f, 0f), Vec3(1f, 1f, 0f), Vec3(-1f, 1f, 0f)).map(at)
            val places = corners.flatMap { listOf(it.x, it.y, it.z) }.toFloatArray()
            val normals = FloatArray(12) { if (it % 3 == 2) 1f else 0f }
            val mesh = SppSceneMesh("Square", 0, places, normals, FloatArray(8), intArrayOf(0, 1, 2, 0, 2, 3))
            return SppSurface(SppTriangles(SppScene(listOf(mesh), listOf(SppSceneMaterial("Square", 0)), center, scale)))
        }

        fun placed(at: Vec3) = at * scale + Vec3(center[0], center[1], center[2])
        val views = listOf(null to null, mirror to assertNotNull(seen.mirror).numbers)
        for ((original, handed) in views) {
            val before = assertNotNull(StrokeCamera.of(view, projection, original))
            val after = assertNotNull(StrokeCamera.of(seen.view.numbers, seen.projection.numbers, handed))
            val expected = placed(assertNotNull(before.hit(square { it }, 0.3f, 0.6f)).position)
            val found = assertNotNull(after.hit(square(::placed), 0.3f, 0.6f)).position
            assertEquals(0f, (found - expected).length(), 1e-4f)
            assertEquals(before.heightAt(Vec3.ZERO) * scale, after.heightAt(placed(Vec3.ZERO)), 1e-4f)
        }
    }
}
