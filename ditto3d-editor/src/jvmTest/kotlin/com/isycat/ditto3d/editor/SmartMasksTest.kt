package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.core.SmartLibrary
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val ORANGE = 0.9f

class SmartMasksTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = DittoMatRegistry.library.toList()

    @AfterTest
    fun restoreLibrary() {
        scope.cancel()
        DittoMatRegistry.library.clear()
        DittoMatRegistry.library.addAll(library)
    }

    @Test
    fun everyEffectSurvivesItsTripToTheKernelAndBack() {
        val effects = MaskEffectKind.entries.mapIndexed { index, kind ->
            MaskEffect(kind, List(8) { it + 0.5f }, index % 2 == 0, index % 3 == 0, index, PaintBlendMode.Multiply, 0.25f, "Bolt é", index)
        }
        assertEquals(effects, MaskEffectBytes.decode(MaskEffectBytes.encode(effects)))
        val saved = SmartLibrary(masks = listOf(SmartMask("Mine", effects)))
        assertEquals(saved, SmartLibrary.fromJson(saved.toJson()))
    }

    @Test
    fun effectsAreEditedReorderedAndUndoneOneStepAtATime() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        doc.paint.addMaskEffect(fill, MaskEffectKind.Curvature.newEffect())
        doc.paint.addMaskEffect(fill, MaskEffectKind.Noise.newEffect())
        doc.paint.addMaskEffect(fill, MaskEffectKind.Levels.newEffect())
        doc.awaitKinds(fill, MaskEffectKind.Curvature, MaskEffectKind.Noise, MaskEffectKind.Levels)
        assertEquals(PaintBlendMode.Multiply, doc.effects(fill)[1].blend, "A second generator must narrow the first")

        for (step in 1..5) {
            doc.paint.changeMaskEffect(fill, 1, drag = 0) { it.withParam(0, step / 10f) }
        }
        doc.paint.finishSettingDrag()
        await({ doc.effects(fill) }) { doc.effects(fill)[1].param(0) == 0.5f }
        doc.paint.moveMaskEffect(fill, 2, 0)
        doc.awaitKinds(fill, MaskEffectKind.Levels, MaskEffectKind.Curvature, MaskEffectKind.Noise)
        doc.recorded { doc.paint.removeMaskEffect(fill, 1) }
        doc.awaitKinds(fill, MaskEffectKind.Levels, MaskEffectKind.Noise)

        doc.undo.undo()
        doc.awaitKinds(fill, MaskEffectKind.Levels, MaskEffectKind.Curvature, MaskEffectKind.Noise)
        doc.undo.undo()
        doc.awaitKinds(fill, MaskEffectKind.Curvature, MaskEffectKind.Noise, MaskEffectKind.Levels)
        assertEquals(0.5f, doc.effects(fill)[1].param(0))
        doc.undo.undo()
        await({ doc.effects(fill) }) { doc.effects(fill)[1].param(0) == MaskEffectKind.Noise.newEffect().param(0) }
        doc.undo.redo()
        await({ doc.effects(fill) }) { doc.effects(fill)[1].param(0) == 0.5f }
        doc.close()
    }

    @Test
    fun everySmartMaskShowsOnTheMeshAndComesBackWithTheScene() = runBlocking {
        for (preset in SmartMaskPreset.entries) {
            val doc = documentWithCube(scope)
            val fill = doc.addFill()
            await { doc.shown() >= FULL }
            doc.paint.applySmartMask(fill, SmartMask(preset.label, smartMaskEffects(preset)))
            await({ doc.effects(fill) }) { doc.effects(fill).size == smartMaskEffects(preset).size }
            await { doc.shown() < FULL }
            val pixels = doc.pixels()
            val archive = doc.projectBytes()
            val effects = doc.effects(fill)
            doc.close()

            val reader = emptyDocument(scope)
            reader.loadProjectBytes(archive)
            assertEquals(effects, reader.readEffects(fill), preset.label)
            assertContentEquals(pixels, reader.pixels(), preset.label)
            reader.close()
        }
    }

    @Test
    fun aMaskFollowsNewUvs() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        val mask = MaskEffect(MaskEffectKind.Gradient, listOf(0f, 0.5f, 0f, 1f, 0f))
        doc.paint.applySmartMask(fill, SmartMask("Ground", listOf(mask)))
        await { doc.shown() < FULL }
        val before = doc.pixels()
        val meshId = assertNotNull(doc.state.activeObjectId)
        doc.actor.runOnKernel { it.uv.smartProject(meshId, angleLimitRad = 0.4f, margin = 0.08f) }
        assertTrue(doc.syncPaintAfterUvChange(meshId))
        assertFalse(before.contentEquals(doc.pixels()), "The mask must be made again for the new UVs")
        assertEquals(MaskEffectKind.Gradient, doc.effects(fill).single().kind)
        doc.close()
    }

    @Test
    fun everyReadyMadeSmartMaterialIsOneUndoStep() = runBlocking {
        for (preset in SmartMaterialPreset.entries) {
            val doc = documentWithCube(scope)
            val before = doc.materialLayers.map { it.id }
            doc.recorded { doc.paint.applySmartMaterial(preset) }
            val expected = smartMaterialLayers(preset).layers
            await({ "adding $preset ${doc.materialLayers}" }) { doc.materialLayers.size == before.size + expected.size }
            val added = doc.materialLayers.filter { it.id !in before }
            assertEquals(expected.map { it.effects.size }.sorted(), added.map { it.maskEffects.size }.sorted(), preset.label)
            doc.undo.undo()
            await({ "$preset $before ${doc.materialLayers}" }) { doc.materialLayers.map { it.id } == before }
            doc.close()
        }
    }

    @Test
    fun aSavedSmartMaterialBringsItsMaterialsToAnotherScene() = runBlocking {
        val rust = DittoMatData(
            name = "Rust",
            layers = listOf(MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = ORANGE, baseG = 0.3f, baseB = 0.1f)),
        )
        DittoMatRegistry.register(rust)
        val writer = documentWithCube(scope)
        val effects = smartMaskEffects(SmartMaskPreset.CreviceDirt)
        val source = LayerEdit.Smart(
            listOf(
                SmartLayer("Steel", FillLayerConfig(metallic = 1f), anchor = "Metal"),
                SmartLayer("Rust", FillLayerConfig(materialPresetName = rust.name, materialId = rust.id), effects),
            ),
            group = "Old steel",
        )
        writer.paint.materials.keep(rust.link())
        writer.paint.editActive(source, "Old steel")
        await { writer.materialLayers.any { it.kind == "Group" } }
        val group = writer.materialLayers.first { it.kind == "Group" }.id
        val (saved, skipped) = writer.paint.smartMaterialOf(group, "Old steel")
        writer.close()
        assertEquals(0, skipped)
        assertEquals(listOf("Steel", "Rust"), saved.layers.map { it.name })
        assertEquals("Metal", saved.layers.first().anchor)
        assertEquals(effects, saved.layers.last().effects.map { it.copy(params = it.params.take(effects[0].params.size)) })
        DittoMatRegistry.library.clear()

        val stored = SmartLibrary(materials = listOf(saved)).toJson()
        val reader = documentWithCube(scope)
        reader.paint.applySmartMaterial(SmartLibrary.fromJson(stored).materials.single())
        await { reader.materialLayers.any { it.name == "Rust" } }
        val layer = reader.materialLayers.first { it.name == "Rust" }
        assertEquals(reader.materialLayers.first { it.kind == "Group" }.id, layer.parentGroupId)
        assertEquals(effects.map { it.kind }, layer.maskEffects.map { it.kind })
        val link = assertNotNull(reader.paint.fillConfigFor(layer.id).materialLink)
        assertEquals(rust.layers, assertNotNull(reader.paint.materials.find(link)).layers)
        reader.close()
    }

    private fun Ditto3dDocument.effects(layerId: Int) = paint.maskEffects(layerId)

    private suspend fun Ditto3dDocument.readEffects(layerId: Int) =
        paint.readLayers(PaintSet(assertNotNull(state.activeObjectId))).first { it.id == layerId }.maskEffects

    private suspend fun Ditto3dDocument.awaitKinds(layerId: Int, vararg kinds: MaskEffectKind) {
        await({ effects(layerId) }) { readEffects(layerId).map { it.kind } == kinds.toList() }
        await({ effects(layerId) }) { effects(layerId).map { it.kind } == kinds.toList() }
    }

    private companion object {
        const val FULL = 0.999f
    }
}
