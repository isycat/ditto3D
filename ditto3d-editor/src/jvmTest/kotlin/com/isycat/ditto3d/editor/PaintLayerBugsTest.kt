package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.bakeFromHighPoly
import com.isycat.ditto3d.kernel.bakedMap
import com.isycat.ditto3d.viewport.PenPoint
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val CENTER = 500f
private const val MAP_SIZE = 64
private const val OWN_MAPS = 8
private const val COVERED = 0.9f

/** Paint layers through grouping, copying, other sizes and UVs, and work on several objects. */
class PaintLayerBugsTest {
    private suspend fun ArtistScene.edit(edit: LayerEdit): Int {
        val before = doc.materialLayers.map { it.id }
        doc.paint.editActive(edit, "Edit")
        settle()
        return doc.materialLayers.firstOrNull { it.id !in before }?.id ?: 0
    }

    private suspend fun ArtistScene.fill(red: Float) = edit(LayerEdit.Fill(FillLayerConfig(baseR = red)))

    private fun ArtistScene.order() = doc.materialLayers.map { it.id to it.parentGroupId }

    private suspend fun ArtistScene.dab() = stroke(listOf(PenPoint(CENTER, CENTER), PenPoint(CENTER + 60f, CENTER)))

    private suspend fun ArtistScene.addMesh(): Long {
        val id = doc.primitives.sphere()
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Other"), select = false)
        doc.paint.readStack(PaintSet(id))
        settle()
        return id
    }

    @Test
    fun layersOfAnotherMeshNeverStayInThePanel() = ArtistScene.paint({ it.primitives.sphere() }) {
        val other = addMesh()
        fill(red = 1f)
        assertEquals(3, doc.materialLayers.size)

        doc.selectObjectWithModifiers(other, shift = true, ctrl = false)
        // The two layers of the other mesh can be there already.
        assertTrue(doc.materialLayers.size != 3, "Layers of the first mesh are still there")
        settle()
        assertEquals(2, doc.materialLayers.size)

        doc.selectObjectWithModifiers(other, shift = false, ctrl = true)
        settle()
        assertEquals(meshId, doc.state.activeObjectId)
        assertEquals(3, doc.materialLayers.size)

        doc.navigation.back()
        settle()
        assertEquals(other, doc.state.activeObjectId)
        assertEquals(2, doc.materialLayers.size)
    }

    @Test
    fun paintingASelectedMeshThatIsNotActiveUsesItsOwnLayers() = ArtistScene.paint({ it.primitives.sphere() }) {
        val other = addMesh()
        doc.selectObjectWithModifiers(other, shift = false, ctrl = true)
        settle()
        edit(LayerEdit.Paint)
        val chosen = doc.activePaintLayerId
        doc.primitives.setVisible(other, false)
        dab()
        assertTrue(redAt(CENTER + 30f, CENTER) > COVERED, "The stroke is lost")
        assertEquals(chosen, doc.activePaintLayerId)
        brush { it.copy(tool = PaintToolKind.MaskPaint, maskPaintWhite = false) }
        dab()
        assertTrue(redAt(CENTER + 30f, CENTER) < 1f - COVERED, "The mask stroke is lost")
    }

    @Test
    fun aCopiedGroupKeepsTheSettingsOfItsFills() = ArtistScene.paint({ it.primitives.sphere() }) {
        val fills = listOf(fill(red = 0.1f), fill(red = 0.2f))
        doc.selectedPaintLayerIds = fills.toSet()
        doc.paint.groupSelectedLayers()
        settle()
        val group = doc.materialLayers.single { it.kind == "Group" }.id
        doc.paint.duplicateActiveLayer(group)
        settle()
        val copy = doc.materialLayers.single { it.kind == "Group" && it.id != group }.id
        val reds = doc.materialLayers.filter { it.parentGroupId == copy }.map { doc.paint.fillConfigFor(it.id).baseR }
        assertEquals(listOf(0.1f, 0.2f), reds)
    }

    @Test
    fun groupingAndUngroupingLeaveLayersInTheirPlace() = ArtistScene.paint({ it.primitives.sphere() }) {
        val (base, paint) = doc.materialLayers.map { it.id }
        val low = fill(red = 0.1f)
        val high = fill(red = 0.2f)
        val top = fill(red = 0.3f)
        val flat = order()
        // Chosen from the top down.
        doc.selectedPaintLayerIds = linkedSetOf(high, low)
        doc.paint.groupSelectedLayers()
        settle()
        val group = doc.materialLayers.single { it.kind == "Group" }.id
        assertEquals(listOf(base to 0, paint to 0, group to 0, low to group, high to group, top to 0), order())

        suspend fun drop(vararg moved: Int, at: Int, where: Drop.Where) {
            doc.paint.placeLayers(moved.toList(), Drop(at, where))
            settle()
        }
        val grouped = order()
        drop(paint, at = group, where = Drop.Where.Before)
        assertEquals(listOf(base to 0, group to 0, low to group, high to group, paint to 0, top to 0), order())
        drop(paint, at = group, where = Drop.Where.After)
        assertEquals(grouped, order())
        drop(top, at = low, where = Drop.Where.After)
        assertEquals(listOf(base to 0, paint to 0, group to 0, top to group, low to group, high to group), order())
        doc.undo.undo()
        settle()

        // Several at once stay in their order, stay chosen and are one undo step.
        drop(top, paint, at = high, where = Drop.Where.Before)
        assertEquals(listOf(base to 0, group to 0, low to group, high to group, paint to group, top to group), order())
        assertEquals(setOf(top, paint), doc.selectedPaintLayerIds)
        doc.undo.undo()
        settle()
        assertEquals(grouped, order())
        drop(top, paint, at = low, where = Drop.Where.After)
        assertEquals(listOf(base to 0, group to 0, paint to group, top to group, low to group, high to group), order())
        doc.undo.undo()
        settle()
        drop(top, paint, at = group, where = Drop.Where.Into)
        assertEquals(listOf(base to 0, group to 0, low to group, high to group, paint to group, top to group), order())
        doc.undo.undo()
        settle()
        // What is in a chosen group comes with it, and a group never goes into itself.
        drop(group, high, at = top, where = Drop.Where.Before)
        assertEquals(listOf(base to 0, paint to 0, top to 0, group to 0, low to group, high to group), order())
        drop(group, at = low, where = Drop.Where.Before)
        assertEquals(listOf(base to 0, paint to 0, top to 0, group to 0, low to group, high to group), order())
        doc.undo.undo()
        settle()
        assertEquals(grouped, order())

        doc.paint.ungroupLayer(group)
        settle()
        assertEquals(flat, order())
    }

    @Test
    fun aHighPolyBakeStaysUntilTheNextOne() = ArtistScene.paint({ it.primitives.sphere() }) {
        val detailed = doc.primitives.cube(1.2f)
        val maps = suspend {
            doc.actor.runOnKernel {
                val stack = doc.paint.stacks.getValue(PaintSet(meshId))
                List(OWN_MAPS) { map -> stack.bakedMap(map, MAP_SIZE)?.rgba?.toList() }
            }
        }
        doc.actor.runOnKernel {
            doc.paint.stacks.getValue(PaintSet(meshId)).bakeFromHighPoly(BakeHighPolyParams(lowMeshId = meshId, highMeshId = detailed))
        }
        val baked = maps()
        assertTrue(baked.any { it != null })
        val kept = suspend { name: String ->
            maps().forEachIndexed { kind, map -> if (baked[kind] != null) assertEquals(baked[kind], map, "Map $kind after $name") }
        }
        doc.paint.applySmartMaterial(SmartMaterialPreset.WeatheredRust)
        settle()
        kept("a smart material")
        doc.paint.maskPaintLayerToGroup(doc.materialLayers.first().id, group = 1, featherPx = 0f)
        settle()
        kept("a face group mask")
        doc.paint.reprojectActiveResolution(512)
        settle()
        assertTrue(maps().indices.none { baked[it] != null && maps()[it] == null }, "Maps are gone at another size")
    }

    @Test
    fun anotherSizeKeepsTheNumberOfTiles() = ArtistScene.paint({ doc ->
        doc.primitives.cube(2f).also { doc.primitives.uv.projectBox(it, scale = 4f) }
    }) {
        val stack = doc.paint.stacks.getValue(PaintSet(meshId))
        assertEquals(1, stack.udimCols)
        doc.paint.reprojectActiveResolution(512)
        settle()
        assertEquals(listOf(1, 1, 512, 512), listOf(stack.udimCols, stack.udimRows, stack.width, stack.height))

        doc.paint.setUdimGrid(2, 2)
        settle()
        doc.paint.reprojectActiveResolution(256)
        settle()
        assertEquals(listOf(2, 2, 512, 512), listOf(stack.udimCols, stack.udimRows, stack.width, stack.height))
        doc.undo.undo()
        settle()
        assertEquals(listOf(2, 2, 1024, 1024), listOf(stack.udimCols, stack.udimRows, stack.width, stack.height))
        doc.undo.undo()
        settle()
        assertEquals(listOf(1, 1, 512, 512), listOf(stack.udimCols, stack.udimRows, stack.width, stack.height))
    }

    @Test
    fun paintThatIsNoStrokeMovesToOtherUvs() = ArtistScene.paint({ it.primitives.sphere() }) {
        dab()
        val place = assertNotNull(surfaceAt(CENTER + 30f, CENTER))
        // Without its record, a stroke is texels and nothing else, as in an old project.
        val bytes = doc.projectBytes()
        assertTrue(doc.loadProjectBytes(bytes))
        settle()
        val mesh = assertNotNull(doc.state.activeObjectId ?: doc.state.order.firstOrNull())
        doc.selectObject(mesh)
        settle()
        val before = doc.paint.readStack(PaintSet(mesh)).second.baseColor?.pixels?.copyOf()
        assertTrue(colorAt(place, mesh).x > COVERED)
        doc.updateUvPrefs { it.copy(islandMargin = 0.05f, angleLimitDeg = 40f) }
        doc.runUvAction("smart")
        settle()
        val after = doc.paint.readStack(PaintSet(mesh)).second.baseColor?.pixels?.copyOf()
        assertNotEquals(before?.toList(), after?.toList())
        assertTrue(colorAt(place, mesh).x > COVERED, "The paint is gone")
        doc.undo.undo()
        settle()
        assertContentEquals(before, doc.paint.readStack(PaintSet(mesh)).second.baseColor?.pixels)
    }
}
