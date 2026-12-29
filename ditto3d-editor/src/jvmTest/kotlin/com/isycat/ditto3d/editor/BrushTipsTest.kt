package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.brushes.drawTip
import com.isycat.ditto3d.core.defaultBrushPresets
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrushTipsTest {
    @Test
    fun everyTipHasAShapeOfItsOwnThatStaysInsideTheDab() {
        assertNull(drawTip(PaintAlphaPreset.None, SIZE))
        val tips = (PaintAlphaPreset.entries - PaintAlphaPreset.None).associateWith { assertNotNull(drawTip(it, SIZE)) }
        for ((preset, tip) in tips) {
            assertTrue(tip.all { it in 0f..1f }, "$preset stays between nothing and all")
            assertTrue(tip.max() > 0.6f, "$preset paints")
            assertTrue(tip.count { it < 0.1f } > tip.size / 10, "$preset leaves something out")
            for (i in 0 until SIZE) {
                assertEquals(0f, tip[i] + tip[i * SIZE] + tip[tip.size - 1 - i] + tip[i * SIZE + SIZE - 1], 0.1f, "The border of $preset")
            }
            assertContentEquals(tip, drawTip(preset, SIZE), "$preset is the same every time")
        }
        val pairs = tips.entries.flatMap { one -> tips.entries.filter { it.key > one.key }.map { one to it } }
        for ((one, other) in pairs) {
            val apart = one.value.indices.sumOf { abs(one.value[it] - other.value[it]).toDouble() } / one.value.size
            // Tips that leave most of the dab empty can't be far apart, so compare with how much they paint.
            val painted = one.value.average() + other.value.average()
            assertTrue(apart > 0.05 || apart > painted / 2, "${one.key} and ${other.key} look alike: $apart")
        }
    }

    @Test
    fun theBuiltInBrushesFindTheirMaterials() {
        val brushes = defaultBrushPresets()
        assertEquals(brushes.size, brushes.map { it.name }.toSet().size, "Each brush has its own name")
        val linked = brushes.filter { it.materialRef != null }
        assertEquals(setOf("Dirt", "Fine Dirt", "Bark"), linked.map { it.name }.toSet())
        for (brush in linked) {
            val material = assertNotNull(SceneMaterials().find(MaterialLink(brush.materialId, brush.materialRef.orEmpty())), brush.name)
            assertEquals(brush.materialRef, material.name)
        }
        for (name in listOf("Tree Bark", "Loose Dirt", "Grunge")) {
            val maps = DittoMatEvaluator.evaluate(assertNotNull(DittoMatRegistry.findByName(name)), size = SIZE)
            assertTrue(assertNotNull(maps.baseColor).pixels.toSet().size > 100, "$name has a pattern")
            assertTrue(assertNotNull(maps.normal).pixels.toSet().size > 100, "$name has relief")
        }
    }

    @Test
    fun angleJitterTurnsEachDabAndLeavesTheBrushAsItWas() = runBlocking {
        val straight = painted(angleJitter = 0f)
        val turned = painted(angleJitter = 180f)
        assertFalse(straight.first.contentEquals(turned.first), "A turned tip paints something else")
        assertContentEquals(turned.first, painted(angleJitter = 180f).first, "The same stroke turns the same way")
        assertContentEquals(straight.second, turned.second, "After the stroke the tip is back at its own angle")
    }

    @Test
    fun onlyATipThatTurnsIsLaidDabByDab() = runBlocking {
        val doc = documentWithCube(this)
        val set = PaintSet(assertNotNull(doc.state.activeObjectId))
        val spec = doc.paint.ribbonSpec(set, PATH, -1, 1, recordUndo = false)
        val brush = PaintBrushState(angleDeg = 90f, angleJitter = 20f)
        assertEquals(listOf(PATH), brush.copy(angleJitter = 0f).dabs(spec, hasTip = true).map { it.points })
        assertEquals(listOf(PATH), brush.dabs(spec, hasTip = false).map { it.points })
        val turns = brush.dabs(spec, hasTip = true).map { Math.toDegrees(assertNotNull(it.turn).toDouble()) }
        assertEquals(PATH.size, turns.toSet().size, "Every dab has its own angle, however close: $turns")
        assertTrue(turns.all { it in 69.9..110.1 }, "$turns")
        doc.close()
    }

    @Test
    fun aTipThatFollowsThePathKnowsWhereEachDabGoes() = runBlocking {
        val doc = documentWithCube(this)
        val set = PaintSet(assertNotNull(doc.state.activeObjectId))
        val points = listOf(Vec3(0f, 1f, 0f), Vec3(0.1f, 1f, 0f), Vec3(0.1f, 1f, 0.2f))
        val brush = PaintBrushState(followsPath = true, angleDeg = 90f)
        val begun = brush.dabs(doc.paint.ribbonSpec(set, points, -1, 1, recordUndo = false), hasTip = true)
        assertEquals(listOf(Vec3(0.1f, 0f, 0f), Vec3(0.1f, 0f, 0f), Vec3(0f, 0f, 0.2f)), begun.map { it.ahead })
        assertTrue(begun.all { abs(Math.toDegrees(assertNotNull(it.turn).toDouble()) - 90) < 0.01 })
        val goesOn = doc.paint.ribbonSpec(set, points.take(1), -1, 1, recordUndo = false, from = Vec3(0f, 1f, -0.3f))
        assertEquals(Vec3(0f, 0f, 0.3f), brush.dabs(goesOn, hasTip = true).single().ahead)
        val alone = doc.paint.ribbonSpec(set, points.take(1), -1, 1, recordUndo = false)
        assertNull(brush.dabs(alone, hasTip = true).single().ahead, "A dab on its own keeps the brush's angle")
        val lands = doc.paint.ribbonSpec(set, points, -1, 1, recordUndo = false).copy(landings = mapOf(1 to Vec3(0f, 0f, 1f)))
        assertEquals(Vec3(0f, 0f, 1f), brush.dabs(lands, hasTip = true)[1].ahead, "Not from the dab before a jump")
        doc.close()
    }

    @Test
    fun aTipThatFollowsThePathPaintsAlongIt() = runBlocking {
        val doc = documentWithCube(this)
        val set = PaintSet(assertNotNull(doc.state.activeObjectId))
        suspend fun painted(follows: Boolean, end: Vec3): Int {
            doc.paint.updateBrush {
                it.copy(
                    alphaPreset = PaintAlphaPreset.Stitch,
                    followsPath = follows,
                    radius = 0.3f,
                    strength = 1f,
                    baseR = 1f,
                    baseG = 0f,
                )
            }
            doc.paint.sendBrushAlpha(set)
            val start = doc.paint.paintPosition(set)
            val before = assertNotNull(doc.paint.readStack(set).second.baseColor).pixels.copyOf()
            doc.paint.beginPaintStroke(set)
            doc.paint.paintRibbon(set, List(12) { end * (it / 11f - 0.5f) + Vec3(0f, 1f, 0f) }, triIndex = -1, recordUndo = false)
            doc.paint.endPaintStroke(set)
            val after = assertNotNull(doc.paint.readStack(set).second.baseColor).pixels
            val changed = after.indices.count { after[it] != before[it] }
            doc.paint.runEdit(set, LayerEdit.Seek(start))
            return changed
        }
        val ways = listOf(Vec3(0.8f, 0f, 0f), Vec3(0f, 0f, 0.8f), Vec3(0.6f, 0f, 0.6f))
        val along = ways.map { painted(follows = true, it) }
        val fixed = ways.map { painted(follows = false, it) }
        assertTrue(along.max() < along.min() * 1.2, "Lines along the stroke stay thin whichever way it goes: $along")
        assertTrue(fixed.max() > along.max() * 1.2, "Lines across it leave a wide band: $fixed")
        doc.close()
    }

    /** What a stroke with jitter leaves, and what a single dab without it leaves on a clean layer afterwards. */
    private suspend fun painted(angleJitter: Float): Pair<IntArray, IntArray> = kotlinx.coroutines.coroutineScope {
        val doc = documentWithCube(this)
        val set = PaintSet(assertNotNull(doc.state.activeObjectId))
        fun brush(jitter: Float) = doc.paint.updateBrush {
            it.copy(alphaPreset = PaintAlphaPreset.Bark, angleJitter = jitter, radius = 0.4f, baseR = 1f, baseG = 0f)
        }
        suspend fun stroke(points: List<Vec3>): IntArray {
            doc.paint.beginPaintStroke(set)
            doc.paint.paintRibbon(set, points, triIndex = -1, recordUndo = false)
            doc.paint.endPaintStroke(set)
            return assertNotNull(doc.paint.readStack(set).second.baseColor).pixels.copyOf()
        }
        brush(angleJitter)
        doc.paint.sendBrushAlpha(set)
        val start = doc.paint.paintPosition(set)
        val first = stroke(listOf(Vec3(-0.4f, 1f, 0f), Vec3(0f, 1f, 0f), Vec3(0.4f, 1f, 0f)))
        doc.paint.runEdit(set, LayerEdit.Seek(start))
        brush(0f)
        val second = stroke(listOf(Vec3(0.1f, 1f, 0.2f)))
        doc.close()
        first to second
    }

    private companion object {
        const val SIZE = 64
        val PATH = List(5) { Vec3(0.0001f * it, 1f, 0f) }
    }
}
