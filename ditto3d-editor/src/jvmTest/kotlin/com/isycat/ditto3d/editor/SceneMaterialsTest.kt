package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.SavedMaterial
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatGeneratorKind
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RED = 16
private const val GREEN = 8
private const val BYTE = 0xFF
private const val TOLERANCE = 8
private const val FINE = 1024

/** Texels along UV seams are blended with their neighbours across the seam. */
private const val SEAM_SHARE = 16
private const val STROKE_MS = 1500L

class SceneMaterialsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = DittoMatRegistry.library.toList()

    @AfterTest
    fun restoreLibrary() {
        scope.cancel()
        DittoMatRegistry.library.clear()
        DittoMatRegistry.library.addAll(library)
    }

    @Test
    fun aReopenedSceneEditsItsMaterialWithoutTheLibrary() = runBlocking {
        val red = groupMaterial("Shared", 0.8f, 0.1f)
        DittoMatRegistry.register(red)
        val writer = documentWithCube(scope)
        val fill = writer.addMaterial(red)
        val archive = writer.projectBytes()
        writer.close()
        DittoMatRegistry.library.clear()

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        val config = reader.paint.fillConfigFor(fill)
        val restored = assertNotNull(reader.paint.materials.find(assertNotNull(config.materialLink)))
        assertEquals(red, restored)
        assertEquals(red.layers.single().children, restored.layers.single().children)
        assertFalse(reader.dirty)

        reader.paint.applyMaterialEdit(groupMaterial("Shared", 0.1f, 0.8f).copy(id = red.id, name = "Renamed"))
        reader.awaitColor(0.1f, 0.8f)
        assertEquals("Renamed", reader.paint.fillConfigFor(fill).materialPresetName)
        assertTrue(reader.dirty, "An edited scene material must be offered for saving")
        assertTrue(DittoMatRegistry.library.isEmpty(), "Opening a scene must not change the library")
        reader.close()
    }

    @Test
    fun materialsWithTheSameNameStaySeparate() = runBlocking {
        val first = groupMaterial("Paint", 0.8f, 0.1f)
        val second = groupMaterial("Paint", 0.1f, 0.8f)
        DittoMatRegistry.register(first)
        DittoMatRegistry.register(second)
        val doc = documentWithCube(scope)
        val lower = doc.addMaterial(first)
        val upper = doc.addMaterial(second)
        doc.paint.applyMaterialEdit(first.copy(name = "Undercoat"))
        assertEquals("Undercoat", doc.paint.fillConfigFor(lower).materialPresetName)
        assertEquals("Paint", doc.paint.fillConfigFor(upper).materialPresetName)
        assertNull(groupMaterial("Paint", 0f, 0f).let { DittoMatRegistry.findByName(it.name) }, "An ambiguous name must not pick one")
        doc.close()
    }

    @Test
    fun anIndependentCopyLeavesTheOriginalAndUndoes() = runBlocking {
        val source = groupMaterial("Steel", 0.8f, 0.1f)
        DittoMatRegistry.register(source)
        val doc = documentWithCube(scope)
        val lower = doc.addMaterial(source)
        val upper = doc.addMaterial(source)
        doc.paint.makeFillMaterialIndependent(upper)
        await { doc.paint.fillConfigFor(upper).materialId != source.id }
        val copyId = assertNotNull(doc.paint.fillConfigFor(upper).materialId)
        doc.paint.applyMaterialEdit(groupMaterial("Moss", 0.1f, 0.8f).copy(id = copyId))
        doc.awaitColor(0.1f, 0.8f)
        assertEquals(source.id, doc.paint.fillConfigFor(lower).materialId)
        assertEquals(source, doc.paint.materials.find(source.link()))

        doc.undo.undo()
        await { doc.paint.fillConfigFor(upper).materialId == source.id }
        doc.awaitColor(0.8f, 0.1f)
        doc.undo.redo()
        await { doc.paint.fillConfigFor(upper).materialId == copyId }
        doc.awaitColor(0.1f, 0.8f)
        doc.close()
    }

    @Test
    fun aMissingMaterialKeepsItsLookAndIsNeverReplaced() = runBlocking {
        val red = groupMaterial("Lost", 0.8f, 0.1f)
        DittoMatRegistry.register(red)
        val writer = documentWithCube(scope)
        val fill = writer.addMaterial(red)
        val meshId = assertNotNull(writer.state.activeObjectId)
        writer.paint.fillConfigs[PaintSet(meshId) to fill] = FillLayerConfig(materialPresetName = "Lost")
        val archive = writer.projectBytes()
        writer.close()
        DittoMatRegistry.library.remove(red)

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        val link = assertNotNull(reader.paint.fillConfigFor(fill).materialLink)
        assertNull(reader.paint.materials.find(link))
        reader.awaitColor(0.8f, 0.1f)
        reader.paint.updateFillLayer(fill, refreshMaterial = true) { it.copy(tiling = 2f) }
        await { reader.paint.fillConfigFor(fill).tiling == 2f }
        reader.awaitColor(0.8f, 0.1f)
        reader.close()
    }

    @Test
    fun olderScenesLinkByNameToTheLibrary() = runBlocking {
        val red = groupMaterial("Old", 0.8f, 0.1f)
        DittoMatRegistry.register(red)
        val writer = documentWithCube(scope)
        val fill = writer.addMaterial(red)
        val meshId = assertNotNull(writer.state.activeObjectId)
        writer.paint.fillConfigs[PaintSet(meshId) to fill] = FillLayerConfig(materialPresetName = "Old")
        val archive = writer.projectBytes()
        writer.close()

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertEquals(red.id, reader.paint.fillConfigFor(fill).materialId)
        assertTrue(red.id in reader.paint.materials)
        reader.close()
    }

    @Test
    fun unreadableAndConflictingSourcesSurviveRestore() {
        val materials = SceneMaterials()
        val mine = groupMaterial("Mine", 0.8f, 0.1f)
        materials.put(mine)
        val theirs = groupMaterial("Theirs", 0.1f, 0.8f).copy(id = mine.id)
        val future = SavedMaterial("future", "Tomorrow", mine.toJson().replace("\"version\": 2", "\"version\": 99"))
        val ids = materials.restore(listOf(SavedMaterial(theirs.id, theirs.name, theirs.toJson()), future))

        assertEquals(mine, materials.find(mine.link()))
        val moved = assertNotNull(ids[mine.id])
        assertNotEquals(mine.id, moved)
        assertEquals("Theirs", materials.save(setOf(moved)).single().name)
        assertEquals(listOf(future), materials.save(setOf("future")))
        assertFalse(materials.available.any { it.name == "Tomorrow" })
    }

    @Test
    fun aFillGetsTheDetailOfItsTextureAfterItsPreview() = runBlocking {
        val pattern = DittoMatData(
            name = "unused",
            layers = listOf(
                MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = 0.2f, baseG = 0.2f, baseB = 0.2f),
                MatLayer(
                    id = "cells",
                    name = "Cells",
                    kind = MatLayerKind.Generator,
                    generator = MatGeneratorKind.Voronoi,
                    scale = 40f,
                    baseR = 0.9f,
                    baseG = 0.6f,
                    baseB = 0.1f,
                ),
            ),
        ).asSmartGroupMaterial("Cells")
        DittoMatRegistry.register(pattern)
        val doc = documentWithCube(scope, FINE)
        val meshId = assertNotNull(doc.state.activeObjectId)
        doc.paint.beginPaintStroke(PaintSet(meshId))
        val fill = doc.addMaterial(pattern)
        val place = FillMapPlace(PaintSet(meshId), fill)
        assertEquals(FillMapDetail(ScenePaintLayers.MAT_MAP_SIZE, FINE), doc.paint.fillMapDetail(place))
        delay(STROKE_MS)
        assertEquals(ScenePaintLayers.MAT_MAP_SIZE, doc.paint.fillMapDetail(place)?.edge, "An open stroke must not be interrupted")
        doc.paint.endPaintStroke(PaintSet(meshId))
        doc.paint.fillDetail.finish()

        assertEquals(FillMapDetail(FINE, FINE), doc.paint.fillMapDetail(place))
        val shown = assertNotNull(doc.paint.readStack(PaintSet(meshId)).second.baseColor).pixels
        val direct = assertNotNull(DittoMatEvaluator.evaluate(pattern, FINE).baseColor).pixels
        val wrong = shown.indices.count { i ->
            listOf(RED, GREEN, 0).any { abs(((shown[i] ushr it) and BYTE) - ((direct[i] ushr it) and BYTE)) > TOLERANCE }
        }
        assertTrue(wrong <= shown.size / SEAM_SHARE, "$wrong texels differ from the material at full size")

        doc.paint.updateFillLayer(fill) { it.copy(tiling = 2f) }
        await { doc.paint.fillMapDetail(place)?.wanted == FINE / 2 }
        await { doc.paint.fillMapDetail(place)?.edge == FINE / 2 }
        doc.close()
    }

    private suspend fun Ditto3dDocument.addMaterial(material: DittoMatData): Int {
        val before = paint.fillConfigs.keys.toSet()
        paint.addMaterialLayer(material)
        await { (paint.fillConfigs.keys - before).isNotEmpty() }
        return (paint.fillConfigs.keys - before).single().second
    }

    private suspend fun Ditto3dDocument.awaitColor(r: Float, g: Float) {
        val meshId = assertNotNull(state.activeObjectId)
        var pixel = 0
        repeat(WAIT_STEPS) {
            pixel = assertNotNull(paint.readStack(PaintSet(meshId)).second.baseColor).pixels[0]
            if (near(pixel ushr RED, r) && near(pixel ushr GREEN, g)) return
            delay(WAIT_MS)
        }
        assertEquals("$r $g", pixel.toUInt().toString(RED), "The fill does not show its material")
    }

    private fun near(channel: Int, value: Float): Boolean = abs((channel and BYTE) - (value * BYTE).toInt()) <= TOLERANCE

    private fun groupMaterial(name: String, r: Float, g: Float): DittoMatData = DittoMatData(
        name = "unused",
        layers = listOf(MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = r, baseG = g, baseB = 0.1f)),
    ).asSmartGroupMaterial(name)
}
