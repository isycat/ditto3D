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
}
