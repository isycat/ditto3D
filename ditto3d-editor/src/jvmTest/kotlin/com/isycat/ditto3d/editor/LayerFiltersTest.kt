package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.LayerFilterBytes
import com.isycat.ditto3d.core.LayerFilterKind
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LayerFiltersTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cancelWork() = scope.cancel()

    @Test
    fun everyFilterSurvivesItsTripToTheKernelAndBack() {
        val filters = LayerFilterKind.entries.mapIndexed { index, kind ->
            LayerFilter(kind, List(5) { it + 0.5f }, channels = index + 1, enabled = index % 2 == 0, seed = index, source = index)
        }
        assertEquals(filters, LayerFilterBytes.decode(LayerFilterBytes.encode(filters)))
    }

    @Test
    fun aFilterChangesTheChosenChannelsAlone() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        val before = doc.look()
        doc.recorded { doc.paint.addLayerFilter(fill, LayerFilterKind.Invert) }
        await { doc.look().red() < 128 && before.red() > 200 }
        assertEquals(before.roughness(), doc.look().roughness())

        doc.recorded { doc.paint.changeLayerFilter(fill, 0) { it.copy(channels = ROUGHNESS) } }
        await { doc.look().red() == before.red() }
        assertTrue(abs(255 - before.roughness() - doc.look().roughness()) <= 1)

        doc.undo.undo()
        await({ doc.paint.layerFilters(fill) }) { doc.paint.layerFilters(fill).singleOrNull()?.channels == LayerFilter.BASE_COLOR }
        doc.undo.undo()
        await({ doc.paint.layerFilters(fill) }) { doc.paint.layerFilters(fill).isEmpty() }
        assertEquals(before.red(), doc.look().red())
        doc.close()
    }

    @Test
    fun aDragOfAFilterSettingIsOneUndoStep() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        doc.recorded { doc.paint.addLayerFilter(fill, LayerFilterKind.Hsl) }
        doc.recorded { for (step in 1..5) doc.paint.changeLayerFilter(fill, 0, drag = 0) { it.withParam(0, step / 20f) } }
        doc.paint.finishSettingDrag()
        await { doc.kernelFilters(fill).single().param(0) == 0.25f }
        doc.undo.undo()
        await { doc.kernelFilters(fill).single().param(0) == 0f }
        doc.undo.undo()
        await { doc.kernelFilters(fill).isEmpty() }
        doc.close()
    }

    @Test
    fun thePerceptiveModeKeepsAColorAsBrightAsItWas() = runBlocking {
        val changes = listOf(LayerFilterKind.Hsl, LayerFilterKind.PerceptiveHsl).map { kind ->
            val doc = documentWithCube(scope)
            val fill = doc.addFill()
            val before = doc.look()
            doc.paint.setLayerFilters(fill, listOf(kind.newFilter().withParam(0, 1f / 3f)), "Turn")
            await { doc.look().red() != before.red() }
            abs(doc.look().brightness() - before.brightness()).also { doc.close() }
        }
        assertTrue(changes[1] < changes[0] / 4, "$changes")
    }

    @Test
    fun filtersAndBumpStrengthComeBackWithTheScene() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        doc.paint.setLayerFilters(fill, ADDABLE_LAYER_FILTERS.map { it.newFilter().copy(channels = ROUGHNESS or 1) }, "All")
        doc.paint.setHeightStrength(3f)
        await { doc.kernelFilters(fill).size == ADDABLE_LAYER_FILTERS.size && doc.paint.heightStrength(PaintSet(doc.meshId)) == 3f }
        val filters = doc.kernelFilters(fill)
        val pixels = doc.pixels()
        val archive = doc.projectBytes()
        doc.close()

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertEquals(filters, reader.kernelFilters(fill))
        assertEquals(3f, reader.paint.heightStrength(PaintSet(reader.meshId)))
        assertContentEquals(pixels, reader.pixels())
        reader.close()
    }

    @Test
    fun bumpsGetSteeperWithTheirStrengthAndUndoBringsThemBack() = runBlocking {
        val doc = documentWithCube(scope)
        val raised = SmartLayer("Raised", FillLayerConfig(height = 0.6f), listOf(MaskEffectKind.Noise.newEffect()))
        doc.paint.editActive(LayerEdit.Smart(listOf(raised)), "Raised")
        await { doc.materialLayers.any { it.name == "Raised" } }
        assertEquals(DEFAULT_HEIGHT_STRENGTH, doc.heightStrength)
        val before = doc.slope()
        assertTrue(before > 0f)

        doc.recorded { doc.paint.setHeightStrength(DEFAULT_HEIGHT_STRENGTH / 4) }
        await { doc.heightStrength == DEFAULT_HEIGHT_STRENGTH / 4 }
        assertTrue(doc.slope() < before / 2, "$before ${doc.slope()}")
        doc.undo.undo()
        await { doc.heightStrength == DEFAULT_HEIGHT_STRENGTH }
        assertEquals(before, doc.slope())
        doc.close()
    }

    @Test
    fun aMeshWithoutLayersIsLeftWithoutThem() = runBlocking {
        val doc = emptyDocument(scope)
        val id = doc.primitives.cube(2f)
        assertTrue(doc.paint.peekLayers(PaintSet(id)).isEmpty())
        assertEquals(DEFAULT_HEIGHT_STRENGTH, doc.paint.heightStrength(PaintSet(id)))
        assertFalse(doc.paint.hasLayers(PaintSet(id)))
        doc.close()
    }

    private val Ditto3dDocument.meshId get() = assertNotNull(state.activeObjectId)

    private suspend fun Ditto3dDocument.kernelFilters(layer: Int) = paint.readLayers(PaintSet(meshId)).first { it.id == layer }.filters

    /** The textures now. The document writes the next ones into the same memory. */
    private suspend fun Ditto3dDocument.look(): PbrTextureSet = paint.readStack(PaintSet(meshId)).second.let { shown ->
        shown.copy(baseColor = shown.baseColor.copied(), aorm = shown.aorm.copied(), normal = shown.normal.copied())
    }

    private fun Texture2D?.copied() = assertNotNull(this).let { Texture2D(it.width, it.height, it.pixels.copyOf()) }

    private fun PbrTextureSet.red() = assertNotNull(baseColor).pixels[0] shr 16 and 0xFF

    private fun PbrTextureSet.roughness() = assertNotNull(aorm).pixels[0] shr 8 and 0xFF

    /** Brightness to the eye in linear light. */
    private fun PbrTextureSet.brightness(): Double {
        val pixel = assertNotNull(baseColor).pixels[0]
        val linear = { shift: Int -> Math.pow((pixel shr shift and 0xFF) / 255.0, 2.2) }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    /** How far the normals lean on average, from their red channel. */
    private suspend fun Ditto3dDocument.slope(): Double =
        assertNotNull(look().normal).pixels.map { abs((it shr 16 and 0xFF) - 128) }.average()

    private companion object {
        const val ROUGHNESS = 4
    }
}
