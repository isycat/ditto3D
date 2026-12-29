package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.test.Test
import kotlin.test.assertContentEquals

class WebpExportMapsTest {
    @Test
    fun normalMapGreenIsTurnedBackForFilesAndOtherMapsStayAsTheyAre() {
        val pixels = intArrayOf(0xFF8040FF.toInt(), 0xFF10F0C0.toInt())
        val set = PbrTextureSet(baseColor = Texture2D(2, 1, pixels.copyOf()), normal = Texture2D(2, 1, pixels.copyOf()))

        val maps = set.webpMaps(NormalMapFormat.OpenGl).toMap()

        assertContentEquals(pixels, maps.getValue("BaseColor").pixels)
        assertContentEquals(intArrayOf(0xFF80BFFF.toInt(), 0xFF100FC0.toInt()), maps.getValue("Normal").pixels)
        assertContentEquals(pixels, set.webpMaps(NormalMapFormat.DirectX).toMap().getValue("Normal").pixels)
        assertContentEquals(pixels, set.normal?.pixels, "the viewport's own map must not change")
    }
}
