package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceDescription
import com.isycat.ditto3d.core.substance.SubstanceException
import com.isycat.ditto3d.core.substance.SubstanceFile
import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceOutput
import com.isycat.ditto3d.core.substance.SubstancePicture
import com.isycat.ditto3d.core.substance.SubstancePreset
import com.isycat.ditto3d.core.substance.SubstanceReader
import com.isycat.ditto3d.core.substance.SubstanceSetting
import com.isycat.ditto3d.core.substance.SubstanceSettingKind
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.core.substance.lengthAtStart
import com.isycat.ditto3d.core.substance.shows
import com.isycat.ditto3d.core.substance.toLittleEndian
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A made up reader answers as the one in `substance/importer` would. */
class SubstanceMapsTest {
    private val questions = ArrayList<JsonObject>()

    @AfterTest
    fun removeReader() {
        Substances.reader = null
    }

    @Test
    fun outputsFindTheirChannelsByUsageOrName() {
        val graph = graphOf(output("a", "baseColor"), output("Roughness"), output("n", "normal"), output("h", "height"), output("mask"))
        assertEquals(
            mapOf(SubstanceChannel.BaseColor to "a", SubstanceChannel.Roughness to "Roughness", SubstanceChannel.Height to "h"),
            graph.channels(),
        )
        assertEquals(listOf("mask"), graph.outputsWithoutPlace().map { it.id })
        assertEquals(mapOf(SubstanceChannel.BaseColor to "mask"), graphOf(output("mask")).channels())
        val older = graphOf(output("diffuse"), output("specular"), output("glossiness"))
        assertEquals(setOf(SubstanceChannel.Diffuse, SubstanceChannel.Specular, SubstanceChannel.Glossiness), older.channels().keys)
    }

    @Test
    fun aMaterialShowsItsGraphOnceThatIsRendered() = runBlocking {
        answerWith(
            graphOf(output("color", "baseColor"), output("gloss", "glossiness"), output("metal", "metallic")),
            mapOf("color" to listOf(255, 0, 51, 255), "gloss" to listOf(204), "metal" to listOf(255)),
        )
        val source = SubstanceSource(SubstanceFile("shown.sbsar", byteArrayOf(1)))
        val material = substanceMaterial("Shown", source, 4)
        assertEquals(listOf(1f, 0f, 0.2f, 0.2f, 1f), material.layers.single().run { listOf(baseR, baseG, baseB, roughness, metallic) })
        val maps = DittoMatEvaluator.evaluate(material, 4)
        assertEquals(List(16) { 0xFFFF0033.toInt() }, maps.baseColor?.pixels?.toList())
        assertEquals(0x80FF33FF.toInt(), maps.aorm?.pixels?.first())
        assertEquals(2, DittoMatEvaluator.evaluate(material, 2).baseColor?.width)

        val unknown = material.copy(substance = source.copy(file = SubstanceFile("other.sbsar", byteArrayOf(2))))
        assertFalse(SubstanceMaps.isReady(unknown))
        assertEquals(listOf(0xFFFF0033.toInt()), DittoMatEvaluator.evaluate(unknown, 4).baseColor?.pixels?.toList())
        assertTrue(SubstanceMaps.prepare(unknown, 4) && SubstanceMaps.isReady(unknown))
    }

    @Test
    fun allChannelsAndEmissivePackIdenticallyForDirectAndResampledSizes() = runBlocking {
        answerWith(
            graphOf(
                output("color", "baseColor"),
                output("opacity", "opacity"),
                output("rough", "roughness"),
                output("metal", "metallic"),
                output("height", "height"),
                output("ao", "ambientOcclusion"),
                output("emit", "emissive"),
            ),
            mapOf(
                "color" to listOf(200, 100, 50, 255),
                "opacity" to listOf(128),
                "rough" to listOf(64),
                "metal" to listOf(192),
                "height" to listOf(32),
                "ao" to listOf(240),
                "emit" to listOf(186, 128, 0, 255),
            ),
        )
        val source = SubstanceSource(SubstanceFile("all.sbsar", byteArrayOf(9)))
        val material = substanceMaterial("All", source, 4)
        val direct = DittoMatEvaluator.evaluate(material, 4)
        val resampled = DittoMatEvaluator.evaluate(material, 2)
        assertEquals(0x80C86432.toInt(), direct.baseColor?.pixels?.first())
        assertEquals(0x20F040C0.toInt(), direct.aorm?.pixels?.first())
        assertEquals(direct.baseColor?.pixels?.first(), resampled.baseColor?.pixels?.first())
        assertEquals(direct.aorm?.pixels?.first(), resampled.aorm?.pixels?.first())
        assertEquals(direct.emissive?.pixels?.first(), resampled.emissive?.pixels?.first())
    }

    @Test
    fun parallelResampledAndSpecularPackingProduceExactResults() = runBlocking {
        val pbrGraph = graphOf(
            output("color", "baseColor"),
            output("rough", "roughness"),
            output("metal", "metallic"),
            output("emit", "emissive"),
        )
        answerWith(
            pbrGraph,
            mapOf(
                "color" to listOf(180, 90, 45, 255),
                "rough" to listOf(80),
                "metal" to listOf(200),
                "emit" to listOf(200, 100, 50, 255),
            ),
        )
        val pbrSource = SubstanceSource(SubstanceFile("par_resampled.sbsar", byteArrayOf(11)))
        val pbrResults = Substances.render(pbrSource, 6, pbrGraph.outputs.map { it.id })
        val resampled256 = substanceTextures(pbrGraph, pbrResults, 256)
        val resampled16 = substanceTextures(pbrGraph, pbrResults, 16)
        assertEquals(256 * 256, resampled256.baseColor?.pixels?.size)
        assertEquals(resampled16.baseColor?.pixels?.first(), resampled256.baseColor?.pixels?.first())
        assertEquals(resampled16.baseColor?.pixels?.first(), resampled256.baseColor?.pixels?.last())
        assertEquals(resampled16.aorm?.pixels?.first(), resampled256.aorm?.pixels?.last())
        assertEquals(resampled16.emissive?.pixels?.first(), resampled256.emissive?.pixels?.last())

        val specGraph = graphOf(
            output("diffuse", "diffuse"),
            output("spec", "specular"),
            output("gloss", "glossiness"),
        )
        answerWith(
            specGraph,
            mapOf(
                "diffuse" to listOf(210, 140, 70, 255),
                "spec" to listOf(230, 200, 160, 255),
                "gloss" to listOf(190),
            ),
        )
        val specSource = SubstanceSource(SubstanceFile("par_spec.sbsar", byteArrayOf(12)))
        val specOutputs = specGraph.outputs.map { it.id }
        val specSmall = substanceTextures(specGraph, Substances.render(specSource, 4, specOutputs), 16)
        val specLarge = substanceTextures(specGraph, Substances.render(specSource, 8, specOutputs), 256)
        assertEquals(specSmall.baseColor?.pixels?.first(), specLarge.baseColor?.pixels?.first())
        assertEquals(specSmall.baseColor?.pixels?.first(), specLarge.baseColor?.pixels?.last())
        assertEquals(specSmall.aorm?.pixels?.first(), specLarge.aorm?.pixels?.first())
        assertEquals(specSmall.aorm?.pixels?.first(), specLarge.aorm?.pixels?.last())
    }

    @Test
    fun aRenderedGraphIsNotRenderedAgain() = runBlocking {
        answerWith(graphOf(output("height")), mapOf("height" to listOf(9)))
        val source = SubstanceSource(SubstanceFile("once.sbsar", byteArrayOf(3)))
        repeat(2) { SubstanceMaps.render(source, 4) }
        assertEquals(listOf("describe", "render"), questions.map { it.getValue("do").jsonPrimitive.content })
        SubstanceMaps.render(source.with(AMOUNT, listOf(0.25f)), 4)
        assertEquals(Json.parseToJsonElement("""[["amount",[0.25]]]"""), questions.last().getValue("values"))
    }

    @Test
    fun theReaderIsNamedWhenItIsMissingOrFails() = runBlocking {
        val source = SubstanceSource(SubstanceFile("failing.sbsar", byteArrayOf(4)))
        assertEquals(SubstanceException.Reason.NoReader, assertFailsWith<SubstanceException> { SubstanceMaps.render(source, 4) }.reason)
        Substances.reader = SubstanceReader { _, _, _ -> answer("""{"failed":"unreadable","detail":"cut off"}""") }
        assertEquals(SubstanceException.Reason.Unreadable, assertFailsWith<SubstanceException> { SubstanceMaps.render(source, 4) }.reason)
        Substances.reader = SubstanceReader { _, _, _ -> null }
        assertEquals(SubstanceException.Reason.Render, assertFailsWith<SubstanceException> { SubstanceMaps.render(source, 4) }.reason)
        assertFalse(SubstanceMaps.prepare(DittoMatData.defaultPresets().first().copy(substance = source), 4))
    }

    @Test
    fun aMaterialKeepsItsFileAndSettings() {
        val picture = SubstancePicture("dot.png", 1, 2, 1, byteArrayOf(0, -1))
        val stamp = SubstanceSetting("stamp", kind = SubstanceSettingKind.Picture)
        val source = SubstanceSource(SubstanceFile("kept.sbsar", ByteArray(300) { it.toByte() }))
            .with(AMOUNT, listOf(0.25f)).with(stamp, picture)
        val material = DittoMatData.defaultPresets().first().copy(substance = source)
        assertEquals(material, DittoMatData.fromJson(material.toJson()))
        assertNull(DittoMatData.fromJson(DittoMatData.defaultPresets().first().toJson()).substance)
        assertEquals(source.file, source.with(AMOUNT, AMOUNT.default).with(stamp, null).file)
        assertEquals(SubstanceSource(source.file), source.with(AMOUNT, AMOUNT.default).with(stamp, null))
    }

    @Test
    fun aPresetReplacesTheSettingsButNotTheSeed() {
        val values = Json.parseToJsonElement("""[["tint",[0,0,1,1]],["words","hi"],["${'$'}randomseed",[9]]]""").jsonArray.map {
            it as JsonArray
        }
        val source = SubstanceSource(
            SubstanceFile("a", byteArrayOf()),
            numbers = mapOf(
                SubstanceSource.SEED to listOf(5f),
                "amount" to listOf(1f),
            ),
        )
        val chosen = source.with(SubstancePreset("Blue", values))
        assertEquals(mapOf(SubstanceSource.SEED to listOf(5f), "tint" to listOf(0f, 0f, 1f, 1f)), chosen.numbers)
        assertEquals(mapOf("words" to "hi"), chosen.texts)
    }

    @Test
    fun resampledDownsamplingMatchesScalarBoxAverageAcrossAllSteps() {
        val edge = 18
        val pixels = IntArray(edge * edge) { i ->
            val a = (i * 37 + 13) and 0xFF
            val r = (i * 73 + 29) and 0xFF
            val g = (i * 113 + 53) and 0xFF
            val b = (i * 151 + 97) and 0xFF
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        val tex = Texture2D(edge, edge, pixels)
        // Covers exact 2x2 (18->9), non-exact 2x2 (18->7), non-pow2 SWAR (18->6, step=3),
        // pow2 SWAR (18->4, step=4), max SWAR (16->1, step=16), wide (18->1, step=18), and nearest (18->24).
        for (target in listOf(9, 7, 6, 4, 1, 24)) {
            assertEquals(scalarBoxResample(tex, target).toList(), tex.resampled(target).pixels.toList(), "target=$target")
        }
        val tex16 = Texture2D(16, 16, IntArray(256) { i -> if (i and 1 == 0) 0xFFFFFFFF.toInt() else 0xFFFEFEFE.toInt() })
        assertEquals(scalarBoxResample(tex16, 1).toList(), tex16.resampled(1).pixels.toList(), "16->1 max SWAR")
        assertEquals(scalarBoxResample(tex16, 4).toList(), tex16.resampled(4).pixels.toList(), "16->4 pow2 SWAR")
        assertEquals(scalarBoxResample(tex16, 8).toList(), tex16.resampled(8).pixels.toList(), "16->8 exact 2x2")
    }

    private fun scalarBoxResample(src: Texture2D, size: Int): IntArray {
        val step = (src.width / size).coerceAtLeast(1)
        val out = IntArray(size * size)
        for (outY in 0 until size) {
            val top = outY * src.height / size
            for (outX in 0 until size) {
                out[outY * size + outX] = scalarBoxCell(src, outX * src.width / size, top, step)
            }
        }
        return out
    }

    private fun scalarBoxCell(src: Texture2D, left: Int, top: Int, step: Int): Int {
        val area = step * step
        val half = area / 2
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (y in top until top + step) {
            val row = y * src.width
            for (x in left until left + step) {
                val px = src.pixels[row + x]
                sumA += (px ushr 24) and 0xFF
                sumR += (px ushr 16) and 0xFF
                sumG += (px ushr 8) and 0xFF
                sumB += px and 0xFF
            }
        }
        return (((sumA + half) / area) shl 24) or
            (((sumR + half) / area) shl 16) or
            (((sumG + half) / area) shl 8) or
            ((sumB + half) / area)
    }

    @Test
    fun settingsShowOnlyWhileTheirConditionHolds() {
        val source = SubstanceSource(SubstanceFile("a", byteArrayOf()))
        fun shows(condition: String, amount: Float = 0.5f): Boolean {
            val setting = SubstanceSetting("other", kind = SubstanceSettingKind.Switch, visibleIf = condition)
            return SubstanceGraph(settings = listOf(AMOUNT, setting)).shows(setting, source.with(AMOUNT, listOf(amount)))
        }
        assertTrue(shows("") && shows("input[\"amount\"] == 0.5") && shows("input.amount"))
        assertFalse(shows("input[\"amount\"] == true") || shows("input[\"amount\"]", amount = 0f))
        assertTrue(shows("1 + 2 * 3 == 7 && !(input[\"amount\"] > 1 || false)"))
        assertFalse(shows("(1 - 1) / 2 || input[\"amount\"] != 0.5"))
        for (unreadable in listOf("input[\"gone\"]", "1 +", "(1", "sin(0)", "0 0")) assertTrue(shows(unreadable), unreadable)
    }

    private fun graphOf(vararg outputs: SubstanceOutput) = SubstanceGraph("Made up", settings = listOf(AMOUNT), outputs = outputs.toList())

    private fun output(id: String, vararg usages: String) = SubstanceOutput(id, usages = usages.toList())

    /** Each output is all one color, in 8 bits. */
    private fun answerWith(graph: SubstanceGraph, colors: Map<String, List<Int>>) {
        Substances.reader = SubstanceReader { message, _, onStep ->
            val length = message.lengthAtStart()
            val question = Json.parseToJsonElement(message.decodeToString(Int.SIZE_BYTES, Int.SIZE_BYTES + length)).jsonObject
            questions += question
            if (question.getValue("do") == JsonPrimitive("describe")) {
                answer(Json.encodeToString(SubstanceDescription(listOf(graph))))
            } else {
                val edge = 1 shl question.getValue("size").jsonArray[0].jsonPrimitive.int
                val asked = question.getValue("outputs").jsonArray.map { it.jsonPrimitive.content }
                var offset = 0
                val pictures = asked.joinToString { id ->
                    val channels = colors.getValue(id).size
                    """{"id":"$id","width":$edge,"height":$edge,"channels":$channels,"bits":8,"offset":$offset}"""
                        .also { offset += edge * edge * channels }
                }
                onStep(1, 1)
                val pixels = asked.flatMap { id -> List(edge * edge) { colors.getValue(id) }.flatten() }
                answer("""{"pictures":[$pictures]}""", ByteArray(offset) { pixels[it].toByte() })
            }
        }
    }

    private fun answer(text: String, pixels: ByteArray = ByteArray(0)): ByteArray =
        text.encodeToByteArray().let { it.size.toLittleEndian() + it + pixels }

    private companion object {
        val AMOUNT = SubstanceSetting("amount", kind = SubstanceSettingKind.Float, default = listOf(0.5f))
    }
}
