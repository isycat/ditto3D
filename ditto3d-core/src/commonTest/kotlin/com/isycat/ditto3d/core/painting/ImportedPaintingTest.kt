package com.isycat.ditto3d.core.painting

import com.isycat.ditto3d.core.FillLayerConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ImportedPaintingTest {
    private val fill = ImportedLayer("Base", LayerContent.Fill(FillLayerConfig()))

    private fun painting(vararg layers: ImportedLayer) =
        ImportedPainting(null, listOf(ImportedTextureSet("Body", 4, 4, layers = layers.toList())))

    private fun picture(components: Int) = PaintingPixels(1, 1, components, PictureDepth.Bits8, ByteArray(components))

    @Test
    fun picturesReadTheirValuesAtEveryDepth() {
        val eight = PaintingPixels(2, 1, 1, PictureDepth.Bits8, byteArrayOf(0, -1))
        assertEquals(listOf(0f, 1f), listOf(eight.value(0, 0), eight.value(1, 0)))
        val sixteen = PaintingPixels(1, 2, 1, PictureDepth.Bits16, byteArrayOf(-1, -1, 0, 1))
        assertEquals(1f, sixteen.value(0, 0))
        assertEquals(256 / 65535f, sixteen.value(0, 1))
        val bits = 2.5f.toRawBits()
        val float = PaintingPixels(1, 1, 1, PictureDepth.Float32, ByteArray(4) { (bits ushr (it * 8)).toByte() })
        assertEquals(2.5f, float.value(0, 0))
    }

    @Test
    fun picturesOfTheWrongSizeAreRefused() {
        assertFailsWith<IllegalArgumentException> { PaintingPixels(2, 2, 1, PictureDepth.Bits16, ByteArray(4)) }
    }

    @Test
    fun channelsWithOtherComponentsAreRefused() {
        assertFailsWith<IllegalArgumentException> { LayerContent.Pixels(mapOf(PaintingChannel.Standard.BaseColor to picture(1))) }
        assertFailsWith<IllegalArgumentException> { MaskContent.Pixels(picture(3)) }
        LayerContent.Pixels(mapOf(PaintingChannel.Custom("Wetness") to picture(1)))
    }

    @Test
    fun aChannelCanHaveItsOwnCoverage() {
        val (shared, own) = picture(1) to picture(1)
        val (rough, metal) = PaintingChannel.Standard.Roughness to PaintingChannel.Standard.Metallic
        val paint = LayerContent.Pixels(mapOf(rough to picture(1), metal to picture(1)), shared, mapOf(metal to own))
        assertSame(shared, paint.coverageOf(rough))
        assertSame(own, paint.coverageOf(metal))
        assertFailsWith<IllegalArgumentException> { LayerContent.Pixels(mapOf(rough to picture(1)), null, mapOf(metal to own)) }
    }

    @Test
    fun aGroupIsRedrawnWhenALayerInItIs() {
        assertFalse(painting(fill).hasRedrawnLayers)
        val painted = ImportedLayer("Dirt", LayerContent.Pixels(mapOf(PaintingChannel.Standard.Roughness to picture(1)), redrawn = true))
        assertTrue(painting(ImportedLayer("Group", LayerContent.Group(listOf(fill, painted)))).hasRedrawnLayers)
        val masked = ImportedLayer("Moss", fill.content, mask = ImportedMask(MaskContent.Pixels(picture(1), redrawn = true)))
        assertTrue(painting(masked).hasRedrawnLayers)
    }

    @Test
    fun layersWithNotesAreNotExact() {
        val exact = painting(fill)
        assertTrue(exact.isExact(exact.sets.single()))
        val note = PaintingNote(PaintingIssue.Similar, "Blur", material = "Body")
        assertFalse(ImportedPainting(null, exact.sets, listOf(note)).isExact(exact.sets.single()))
        assertTrue(ImportedPainting(null, exact.sets, listOf(note.copy(material = "Eyes"))).isExact(exact.sets.single()))
    }

    @Test
    fun aMaterialHasEachLookOnce() {
        val body = ImportedTextureSet("Body", 4, 4, layers = listOf(fill))
        val night = ImportedTextureSet("Body", 4, 4, layers = listOf(fill), look = "Night")
        assertEquals(2, ImportedPainting(null, listOf(body, night)).sets.size)
        assertFailsWith<IllegalArgumentException> { ImportedPainting(null, listOf(body, body)) }
    }
}
