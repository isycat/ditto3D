package com.isycat.dittomat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DittoMatEvaluatorTest {
    @Test
    fun dittoMatJsonRoundTripsAndExtractsSmartGroups() {
        val copper = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" }
        val roundTripped = DittoMatData.fromJson(copper.toJson())
        assertEquals(copper, roundTripped)

        val groupId = copper.layers.first().id
        val extracted = roundTripped.extractSmartGroup(groupId, "Exported Copper")
        assertNotNull(extracted)
        assertEquals("Exported Copper", extracted.name)
        assertEquals(2, extracted.layers.size)
    }

    @Test
    fun evaluatorGeneratesPbrTextureMapsFromLayerStack() {
        val copper = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" }
        val textures = DittoMatEvaluator.evaluate(copper, size = 64)
        assertNotNull(textures.baseColor)
        assertNotNull(textures.aorm)
        assertEquals(64, textures.baseColor!!.width)
        assertEquals(64, textures.aorm!!.height)
    }

    @Test
    fun evaluatorPacksOpenPbrSecondaryLobesAndOpacity() {
        val mat = DittoMatData(
            name = "Lacquered Velvet",
            customChannels = listOf(
                CustomChannelDef("Coat", 0f),
                CustomChannelDef("Coat Roughness", 0.2f),
                CustomChannelDef("Sheen", 0f),
                CustomChannelDef("Subsurface", 0f),
                CustomChannelDef("Opacity", 1f),
            ),
            layers = listOf(
                MatLayer(
                    id = "base",
                    name = "Base",
                    kind = MatLayerKind.Fill,
                    customValues = mapOf(
                        "Coat" to 0.8f,
                        "Coat Roughness" to 0.2f,
                        "Sheen" to 0.6f,
                        "Subsurface" to 0.4f,
                        "Opacity" to 0.5f,
                    ),
                ),
            ),
        )
        val tex = DittoMatEvaluator.evaluate(mat, size = 16)
        val lobes = assertNotNull(tex.openPbr, "Expected packed OpenPBR secondary-lobe texture")
        val px = lobes.pixels[0]
        val sss = (px ushr 24) and 0xFF
        val coat = (px ushr 16) and 0xFF
        val coatR = (px ushr 8) and 0xFF
        val fuzz = px and 0xFF
        assertEquals(102, sss)
        assertEquals(204, coat)
        assertEquals(51, coatR)
        assertEquals(153, fuzz)
        val baseAlpha = (tex.baseColor!!.pixels[0] ushr 24) and 0xFF
        assertEquals(127, baseAlpha)
    }
}
