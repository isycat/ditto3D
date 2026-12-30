package com.isycat.dittomat

import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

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

    @Test
    fun acceleratedEvaluatorMatchesReferenceOutputAcrossPresetsAndSoloChannels() {
        DittoMatEvaluator.clearCache()
        val presets = DittoMatData.defaultPresets().take(6)
        for (preset in presets) {
            val fast = DittoMatEvaluator.evaluate(preset, size = 64)
            val common = DittoMatCommonCache.evaluate(preset, size = 64, soloCustomChannel = null)
            val ref = DittoMatEvaluator.evaluateReference(preset, size = 64)
            assertTexturesClose(preset.name, "baseColor", fast.baseColor, ref.baseColor)
            assertTexturesClose(preset.name, "aorm", fast.aorm, ref.aorm)
            assertTexturesClose(preset.name, "emissive", fast.emissive, ref.emissive)
            assertTexturesClose(preset.name, "normal", fast.normal, ref.normal)
            assertTexturesClose(preset.name, "openPbr", fast.openPbr, ref.openPbr)
            assertTexturesClose(preset.name, "commonBaseColor", common.baseColor, ref.baseColor)
            assertTexturesClose(preset.name, "commonAorm", common.aorm, ref.aorm)
            assertTexturesClose(preset.name, "commonEmissive", common.emissive, ref.emissive)
            assertTexturesClose(preset.name, "commonNormal", common.normal, ref.normal)
            assertTexturesClose(preset.name, "commonOpenPbr", common.openPbr, ref.openPbr)
        }
        val coatPreset = DittoMatData.defaultPresets().first { it.name == "Glazed Ceramic" }
        val soloFast = DittoMatEvaluator.evaluate(coatPreset, size = 64, soloCustomChannel = "Coat")
        val soloRef = DittoMatEvaluator.evaluateReference(coatPreset, size = 64, soloCustomChannel = "Coat")
        assertTexturesClose("Glazed Ceramic", "soloCoat", soloFast.baseColor, soloRef.baseColor)
    }

    @Test
    fun specializedPatternAndMaskRowsMatchReferenceAcrossAllCombinations() {
        val size = 32
        for (gen in MatGeneratorKind.entries) {
            for (mask in MatMaskKind.entries) {
                for (invert in listOf(false, true)) {
                    val layer = MatLayer(
                        id = "combo",
                        name = "${gen.name}_${mask.name}_$invert",
                        kind = MatLayerKind.Generator,
                        generator = gen,
                        maskKind = mask,
                        maskInvert = invert,
                        scale = 7f,
                        maskBalance = 0.42f,
                        maskContrast = 0.65f,
                        baseR = 0.25f,
                        baseG = 0.65f,
                        baseB = 0.9f,
                        roughness = 0.35f,
                        height = 0.4f,
                    )
                    val mat = DittoMatData(name = layer.name, layers = listOf(layer))
                    DittoMatCommonCache.clear()
                    val fast = DittoMatCommonCache.evaluate(mat, size = size, soloCustomChannel = null)
                    val ref = DittoMatEvaluator.evaluateReference(mat, size = size)
                    assertTexturesClose(layer.name, "baseColor", fast.baseColor, ref.baseColor)
                    assertTexturesClose(layer.name, "aorm", fast.aorm, ref.aorm)
                }
            }
        }
    }

    @Test
    fun dagCacheCountsColdHitScalarEditAndGeneratorEditSeparately() {
        val stack = sampleDagStack()
        DittoMatEvaluator.clearCache()
        DittoMatEvaluator.stats(reset = true)

        val cold = DittoMatEvaluator.evaluate(stack, size = 128)
        val sCold = DittoMatEvaluator.stats(reset = true)
        assertEquals(0L, sCold.cacheHits)
        assertEquals(3L, sCold.layersBlended)
        assertEquals(2L, sCold.patternsComputed)

        val hit = DittoMatEvaluator.evaluate(stack, size = 128)
        val sHit = DittoMatEvaluator.stats(reset = true)
        assertEquals(1L, sHit.cacheHits)
        assertEquals(0L, sHit.layersBlended)
        assertEquals(0L, sHit.patternsComputed)
        assertEquals(0L, sHit.packsComputed)
        assertTexturesClose("DAG", "hit", hit.baseColor, cold.baseColor)

        val scalarEdited = stack.copy(
            layers = stack.layers.dropLast(1) + stack.layers.last().copy(roughness = 0.32f, opacity = 0.6f),
        )
        val edited = DittoMatEvaluator.evaluate(scalarEdited, size = 128)
        val sEdit = DittoMatEvaluator.stats(reset = true)
        assertEquals(0L, sEdit.cacheHits)
        assertEquals(2L, sEdit.prefixLayersReused)
        assertEquals(1L, sEdit.layersBlended)
        assertEquals(0L, sEdit.patternsComputed)
        assertEquals(1L, sEdit.patternsReused)
        val refEdited = DittoMatEvaluator.evaluateReference(scalarEdited, size = 128)
        assertTexturesClose("DAG", "scalarEdited", edited.baseColor, refEdited.baseColor)
        assertTexturesClose("DAG", "scalarEditedAorm", edited.aorm, refEdited.aorm)
    }

    private fun sampleDagStack(): DittoMatData = DittoMatData(
        name = "DAG Test Stack",
        layers = listOf(
            MatLayer(id = "l0", name = "Base", kind = MatLayerKind.Fill, baseR = 0.8f, baseG = 0.5f, baseB = 0.35f),
            MatLayer(
                id = "l1",
                name = "Patina",
                kind = MatLayerKind.Generator,
                opacity = 0.45f,
                height = 0.25f,
                generator = MatGeneratorKind.EdgeWear,
                maskKind = MatMaskKind.Curvature,
                scale = 7f,
            ),
            MatLayer(
                id = "l2",
                name = "Cells",
                kind = MatLayerKind.Generator,
                opacity = 0.35f,
                blendMode = MatBlendMode.Multiply,
                roughness = 0.78f,
                height = 0.12f,
                generator = MatGeneratorKind.Voronoi,
                maskKind = MatMaskKind.Noise,
                scale = 9f,
            ),
        ),
    )

    private fun assertTexturesClose(preset: String, channel: String, actual: Texture2D?, expected: Texture2D?) {
        assertEquals(expected != null, actual != null, "$preset $channel presence mismatch")
        if (actual == null || expected == null) return
        assertEquals(expected.pixels.size, actual.pixels.size, "$preset $channel size mismatch")
        var maxDiff = 0
        for (i in expected.pixels.indices) {
            val a = actual.pixels[i]
            val e = expected.pixels[i]
            val da = abs(((a ushr 24) and 0xFF) - ((e ushr 24) and 0xFF))
            val dr = abs(((a ushr 16) and 0xFF) - ((e ushr 16) and 0xFF))
            val dg = abs(((a ushr 8) and 0xFF) - ((e ushr 8) and 0xFF))
            val db = abs((a and 0xFF) - (e and 0xFF))
            val m = maxOf(maxOf(da, dr), maxOf(dg, db))
            if (m > maxDiff) maxDiff = m
        }
        assertTrue(maxDiff <= 1, "$preset $channel max channel diff $maxDiff > 1")
    }
}
