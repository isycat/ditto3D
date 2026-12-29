package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Strokes that move paint, instead of bringing their own. */
class SppMovedPaintTest : SppProjectTest() {
    @Test
    fun clonedPaintIsACopyFromAsFarAwayAsTheArtistChose() = test {
        val dot = strokes("DataActionPaint", uniform(-1, 1f), 0.2f, 1f, stroke(0.25f to 0.5f))

        fun copy(stroke: Thing) = strokes(
            "DataActionClone",
            null,
            1f,
            1f,
            stroke.with("cloneTranslation" to float(-0.390625f, 0f)),
        )
        // A whole number of pixels away. In the view of the square, and on the flat texture.
        val flat = stroke(0.640625f to 0.5f).with("viewType" to choice(0))
        for (clone in listOf(copy(stroke(0.640625f to 0.5f)), copy(flat))) {
            val mask = maskOf(painting(dot, clone))
            assertEquals(1f, mask.at(0.25f, 0.5f), 0.01f)
            assertEquals(1f, mask.at(0.640625f, 0.5f), 0.01f)
            // The copy is no larger than the dot, although the brush is.
            assertEquals(mask.at(0.29f, 0.5f), mask.at(0.680625f, 0.5f), 0.05f)
            assertEquals(0f, mask.at(0.5f, 0.5f), 0.01f)
            assertEquals(0f, mask.at(0.640625f, 0.7f), 0.01f)
        }
        // Bare places are copied as well.
        val other = strokes("DataActionPaint", uniform(-1, 1f), 0.2f, 1f, stroke(0.640625f to 0.65f))
        val mask = maskOf(painting(dot, other, copy(flat)))
        assertEquals(0f, mask.at(0.640625f, 0.65f), 0.01f)
        assertEquals(1f, mask.at(0.640625f, 0.5f), 0.01f)
    }

    @Test
    fun smudgingDragsPaintAlongWithTheBrush() = test {
        val dot = strokes("DataActionPaint", uniform(-1, 1f), 0.4f, 1f, stroke(0.3f to 0.5f))

        fun smudge(stroke: Thing, opacity: Float = 1f) = strokes("DataActionSmudge", null, 0.2f, opacity, stroke)
        val way = stroke(0.3f to 0.5f, 0.6f to 0.5f)
        val plain = maskOf(painting(dot))
        assertEquals(0f, plain.at(0.5f, 0.5f), 0.01f)
        // On the model, and on the flat texture.
        for (seen in listOf(way, way.with("viewType" to choice(0)))) {
            val mask = maskOf(painting(dot, smudge(seen)))
            val dragged = mask.at(0.5f, 0.5f)
            assertTrue(dragged > 0.2f)
            assertEquals(1f, mask.at(0.3f, 0.5f), 0.01f)
            // Beside its way and beyond its end, everything stays.
            assertEquals(plain.at(0.5f, 0.65f), mask.at(0.5f, 0.65f))
            assertEquals(0f, mask.at(0.7f, 0.5f))
            assertEquals(dragged / 2, maskOf(painting(dot, smudge(seen, opacity = 0.5f))).at(0.5f, 0.5f), 0.01f)
        }
        // The bare surface is dragged in too, and a single stamp has nothing to drag.
        assertTrue(maskOf(painting(dot, smudge(stroke(0.6f to 0.5f, 0.3f to 0.5f)))).at(0.35f, 0.5f) < 0.8f)
        assertEquals(plain.at(0.4f, 0.5f), maskOf(painting(dot, smudge(stroke(0.4f to 0.5f)))).at(0.4f, 0.5f))
    }

    @Test
    fun everyStrokeMovesWhatThoseBeforeLeft() = test {
        val dot = strokes("DataActionPaint", uniform(-1, 1f), 0.4f, 1f, stroke(0.3f to 0.5f))
        val first = stroke(0.3f to 0.5f, 0.5f to 0.5f)
        val second = stroke(0.5f to 0.5f, 0.7f to 0.5f)
        for (opacity in listOf(1f, 0.5f)) {
            fun smudge(vararg strokes: Thing) = strokes("DataActionSmudge", null, 0.2f, opacity, *strokes)
            val together = maskOf(painting(dot, smudge(first, second)))
            val apart = maskOf(painting(dot, smudge(first), smudge(second)))
            assertTrue(together.at(0.6f, 0.5f) > 0.05f)
            for (x in 1..19) assertEquals(apart.at(x / 20f, 0.5f), together.at(x / 20f, 0.5f), 1e-4f)
            assertEquals(0f, maskOf(painting(dot, smudge(second, first))).at(0.65f, 0.5f), 0.01f)
        }
    }

    @Test
    fun aCameraKnowsWhereItsEyeIs() {
        // Two units in front of the model, once with perspective and once without.
        val view = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -2f, 1f)
        val perspective = floatArrayOf(2f, 0f, 0f, 0f, 0f, 2f, 0f, 0f, 0f, 0f, -1.02f, -1f, 0f, 0f, -0.2f, 0f)
        val flat = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, -0.2f, 0f, 0f, 0f, -1f, 1f)
        val place = Vec3(0.5f, -0.25f, 0.1f)
        val towards = assertNotNull(StrokeCamera.of(view, perspective)).towardsEye(place)
        assertEquals(1f, towards.dot((Vec3(0f, 0f, 2f) - place).normalized()), 1e-6f)
        assertEquals(1f, assertNotNull(StrokeCamera.of(view, flat)).towardsEye(place).dot(Vec3.UNIT_Z), 1e-6f)
    }
}
