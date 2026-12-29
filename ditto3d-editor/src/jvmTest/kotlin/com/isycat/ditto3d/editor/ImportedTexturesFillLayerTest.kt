package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ImportedTexturesFillLayerTest {
    @Test
    fun importedFillMapsFlipsYAndForcesNeutralHeightAlpha() {
        val topLeft = 0xFFE04020.toInt()
        val topRight = 0xFF30D060.toInt()
        val bottomLeft = 0xFF2050F0.toInt()
        val bottomRight = 0xFFF0D010.toInt()
        val base = Texture2D(2, 2, intArrayOf(topLeft, topRight, bottomLeft, bottomRight))
        // Imported AORM PNG has opaque 0xFF alpha (not height) with distinct AO/Rough/Metal bytes.
        val aorm = Texture2D(
            2,
            2,
            intArrayOf(
                0xFFE0A010.toInt(),
                0xFFD08020.toInt(),
                0xFFC06030.toInt(),
                0xFFB04040.toInt(),
            ),
        )
        val emTop = 0xFF903010.toInt()
        val emTopLinear = 0xFF470801.toInt()
        val emBot = 0xFF000000.toInt()
        val emissive = Texture2D(1, 2, intArrayOf(emTop, emBot))

        val maps = assertNotNull(importedFillMaps(PbrTextureSet(baseColor = base, aorm = aorm, emissive = emissive)))
        assertEquals(2, maps.width)
        assertEquals(2, maps.height)

        // Row 0 of bottom-up output must match bottom row of top-down input.
        assertEquals(bottomLeft, maps.baseArgb[0])
        assertEquals(bottomRight, maps.baseArgb[1])
        assertEquals(topLeft, maps.baseArgb[2])
        assertEquals(topRight, maps.baseArgb[3])

        // AORM alpha MUST be forced to neutral height 0x80 while preserving AO/Roughness/Metallic RGB.
        assertEquals(0x80C06030.toInt(), maps.aormArgb[0])
        assertEquals(0x80B04040.toInt(), maps.aormArgb[1])
        assertEquals(0x80E0A010.toInt(), maps.aormArgb[2])
        assertEquals(0x80D08020.toInt(), maps.aormArgb[3])

        // Mismatched emissive (1x2 -> 2x2) must resample and flip Y cleanly, from sRGB to linear.
        assertEquals(emBot, maps.emissiveArgb[0])
        assertEquals(emBot, maps.emissiveArgb[1])
        assertEquals(emTopLinear, maps.emissiveArgb[2])
        assertEquals(emTopLinear, maps.emissiveArgb[3])
    }

    @Test
    fun importedFillMapsReturnsNullForEmptyTextureSetAndDefaultsMissingChannels() {
        assertNull(importedFillMaps(PbrTextureSet()))

        val baseOnly = Texture2D(2, 2, IntArray(4) { 0xFFAA5533.toInt() })
        val maps = assertNotNull(importedFillMaps(PbrTextureSet(baseColor = baseOnly)))
        assertEquals(ScenePaintLayers.DEFAULT_AORM_ARGB, maps.aormArgb[0])
        assertEquals(ScenePaintLayers.OPAQUE_ALPHA, maps.emissiveArgb[0])
    }
}
