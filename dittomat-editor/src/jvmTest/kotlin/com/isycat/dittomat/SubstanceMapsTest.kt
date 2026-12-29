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
