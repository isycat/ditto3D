package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.SmartLibrary
import com.isycat.ditto3d.viewport.Texture2D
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Masks that read a picture or a material. */
class MaskMapsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = DittoMatRegistry.library.toList()

    @AfterTest
    fun restoreLibrary() {
        scope.cancel()
        DittoMatRegistry.library.clear()
        DittoMatRegistry.library.addAll(library)
    }

    @Test
    fun aPictureMasksALayerAndComesBackWithTheScene() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        await { doc.shown() > 0.999f }
        doc.recorded { doc.paint.setMaskPicture(fill, null, "Quarter.png", quarter(128)) }
        await { doc.shown() in 0.2f..0.3f }
        assertEquals("Quarter.png", doc.paint.maskEffects(fill).single().anchor)

        doc.recorded { doc.paint.changeMaskEffect(fill, 0) { it.copy(invert = true) } }
        await { doc.shown() in 0.7f..0.8f }
        val pixels = doc.pixels()
        val archive = doc.projectBytes()
        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertContentEquals(pixels, reader.pixels())
        reader.close()

        doc.undo.undo()
        await { doc.shown() in 0.2f..0.3f }
        doc.undo.undo()
        await { doc.shown() > 0.999f }
        doc.undo.redo()
        await { doc.shown() in 0.2f..0.3f }
        doc.close()
    }

    @Test
    fun anotherPictureTakesThePlaceOfTheFirst() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        doc.paint.setMaskPicture(fill, null, "Quarter.png", quarter(128))
        await { doc.shown() in 0.2f..0.3f }
        doc.paint.setMaskPicture(fill, 0, "é".repeat(60) + ".png", Texture2D(2, 2, IntArray(4) { WHITE }))
        await { doc.shown() > 0.999f }
        assertTrue(doc.paint.maskEffects(fill).single().anchor.encodeToByteArray().size <= 64)
        doc.close()
    }

    @Test
    fun aMaskShowsItsMaterialInFullDetailAndFollowsItsEdits() = runBlocking {
        val doc = documentWithCube(scope, resolution = FINE)
        val meshId = assertNotNull(doc.state.activeObjectId)
        val fill = doc.addFill()
        val material = plain(1f)
        DittoMatRegistry.register(material)
        doc.paint.addMaskEffect(fill, MaskEffectKind.Material.newEffect().copy(anchor = material.id))
        await { doc.shown() > 0.999f }
        await { doc.paint.fillMapDetail(FillMapPlace(PaintSet(meshId), fill, 0)) == FillMapDetail(FINE, FINE) }

        doc.paint.applyMaterialEdit(material.copy(layers = plain(0f).layers))
        await { doc.shown() < 0.001f }
        await { doc.paint.fillMapDetail(FillMapPlace(PaintSet(meshId), fill, 0))?.edge == FINE }
        assertTrue(doc.shown() < 0.001f)
        doc.close()
    }

    @Test
    fun materialsInMasksComeWithTheSceneAndWithSmartMasks() = runBlocking {
        val material = plain(0f)
        DittoMatRegistry.register(material)
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        doc.paint.addMaskEffect(fill, MaskEffectKind.Material.newEffect().copy(anchor = material.id))
        await { doc.shown() < 0.001f }
        val archive = doc.projectBytes()
        val saved = SmartLibrary(masks = listOf(doc.paint.smartMaskOf(fill, "Mine"))).toJson()
        doc.close()
        DittoMatRegistry.library.clear()

        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertTrue(reader.shown() < 0.001f)
        val layers = reader.paint.readLayers(PaintSet(reader.state.order.single()))
        val link = assertNotNull(layers.first { it.id == fill }.maskEffects.single().materialLink)
        assertEquals(material.layers, assertNotNull(reader.paint.materials.find(link)).layers)
        reader.close()

        val other = documentWithCube(scope)
        // The same id with another look: the mask must still get the material that it was saved with.
        other.paint.materials.put(material.copy(layers = plain(1f).layers))
        val cover = other.addFill()
        await { other.shown() > 0.999f }
        other.paint.applySmartMask(cover, SmartLibrary.fromJson(saved).masks.single())
        await { other.shown() < 0.001f }
        other.close()
    }

    @Test
    fun aRemeshLeavesTheSettingsOfAMaterialInAMask() = runBlocking {
        val material = plain(1f)
        DittoMatRegistry.register(material)
        val doc = documentWithCube(scope)
        val meshId = assertNotNull(doc.state.activeObjectId)
        val fill = doc.addFill()
        val laid = MaskEffectKind.Material.newEffect().copy(anchor = material.id)
            .withParam(MaskEffect.PROJECTION, FillProjectionKind.Uv.code.toFloat()).withParam(2, 3f)
        doc.recorded { doc.paint.addMaskEffect(fill, laid) }
        doc.recorded { doc.paint.addMaskEffect(fill, MaskEffectKind.Levels.newEffect()) }
        doc.recorded { doc.voxelRemesh(meshId, "Remesh", voxel = 0.2f, smoothPasses = 0) }
        val effect = doc.paint.readLayers(PaintSet(meshId)).first { it.id == fill }.maskEffects.first()
        assertEquals(3f, effect.param(2))
        assertTrue(doc.shown() > 0.99f)
        doc.close()
    }

    private fun plain(shade: Float) = DittoMatData(
        name = "Plain",
        layers = listOf(MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = shade, baseG = shade, baseB = shade)),
    )

    /** Black, with one white quarter. */
    private fun quarter(edge: Int) =
        Texture2D(edge, edge, IntArray(edge * edge) { if (it % edge < edge / 2 && it / edge < edge / 2) WHITE else BLACK })

    private companion object {
        const val WHITE = -1
        const val BLACK = 0xFF shl 24
        const val FINE = 512
    }
}
