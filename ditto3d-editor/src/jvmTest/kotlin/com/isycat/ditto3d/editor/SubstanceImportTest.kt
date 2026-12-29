package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.substance.SubstanceDescription
import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceOutput
import com.isycat.ditto3d.core.substance.SubstanceReader
import com.isycat.ditto3d.core.substance.SubstanceSetting
import com.isycat.ditto3d.core.substance.SubstanceSettingKind
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.core.substance.lengthAtStart
import com.isycat.ditto3d.core.substance.toLittleEndian
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import toolkit.files.FilePath
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A made up graph takes the place of a `.sbsar` file. All its pixels are as bright as its one setting says. */
class SubstanceImportTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = DittoMatRegistry.library.toList()
    private val file = File.createTempFile("pattern", ".sbsar").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    private val path = FilePath.of(file.path)

    @BeforeTest
    fun useReader() {
        Substances.reader = SubstanceReader { message, bytes, _ -> if (bytes[0] == FILTER) filter(message) else answerTo(message) }
    }

    @AfterTest
    fun restore() {
        Substances.reader = null
        scope.cancel()
        file.delete()
        DittoMatRegistry.library.clear()
        DittoMatRegistry.library.addAll(library)
    }

    @Test
    fun aMaterialFollowsItsSettingsAndUndo() = runBlocking {
        val doc = documentWithCube(scope)
        val before = doc.materialLayers.map { it.id }.toSet()
        doc.paint.addSubstanceMaterial(path)
        await { doc.materialLayers.size > before.size }
        doc.awaitIdle()
        val layer = doc.materialLayers.first { it.id !in before }.id
        val place = SubstancePlace.Fill(assertNotNull(doc.activePaintSet), layer)
        assertEquals(255, doc.gray())
        val roughness = 4
        assertEquals(listOf(1, 0), doc.materialLayers.first { it.id == layer }.channelMask.let { listOf(it and 1, it and roughness) })

        doc.recorded { doc.paint.substances.change(place, doc.source(place).with(BRIGHTNESS, listOf(0f))) }
        await { doc.gray() == 0 }
        assertEquals(mapOf("brightness" to listOf(0f)), doc.source(place).numbers)
        val dark = doc.pixels()
        val archive = doc.projectBytes()

        doc.undo.undo()
        await { doc.gray() == 255 }
        assertEquals(emptyMap(), doc.source(place).numbers)
        doc.undo.redo()
        await { doc.gray() == 0 }
        doc.close()

        DittoMatRegistry.library.clear()
        val reader = emptyDocument(scope)
        reader.loadProjectBytes(archive)
        assertContentEquals(dark, reader.pixels())
        val opened = SubstancePlace.Fill(assertNotNull(reader.activePaintSet), layer)
        assertEquals(listOf(0f), reader.source(opened).numbers["brightness"])
        assertContentEquals(file.readBytes(), reader.source(opened).file.bytes)
        reader.close()
    }

    @Test
    fun aPatternMasksALayer() = runBlocking {
        val doc = documentWithCube(scope)
        val fill = doc.addFill()
        assertTrue(doc.paint.addSubstanceMask(fill, null, path))
        await { doc.paint.maskEffects(fill).size == 1 }
        doc.awaitIdle()
        assertTrue(doc.shown() > 0.999f)
        val place = SubstancePlace.Mask(assertNotNull(doc.activePaintSet), fill, 0)
        val first = doc.paint.maskEffects(fill).single().anchor
        doc.paint.substances.change(place, SubstanceSource(doc.maskSource(fill).file).with(BRIGHTNESS, listOf(0f)))
        await { doc.shown() < 0.001f }
        assertNotEquals(first, doc.paint.maskEffects(fill).single().anchor)
        doc.close()
    }

    @Test
    fun aGrayFilterKeepsTheColorsAndTheirPlaces() = runBlocking {
        file.writeBytes(byteArrayOf(FILTER))
        val doc = documentWithCube(scope, resolution = 256)
        val corner = Texture2D(256, 256, IntArray(256 * 256) { if (it % 256 < 128 && it / 256 < 128) -1 else 0xFF shl 24 })
        val fill = doc.addFill()
        doc.recorded { doc.paint.setMaskPicture(fill, null, "Corner.png", corner) }
        await { doc.shown() in 0.2f..0.3f }
        val before = doc.pixels()
        val count = doc.materialLayers.size
        doc.paint.addSubstanceMaterial(path)
        await { doc.materialLayers.size > count }
        doc.awaitIdle()
        val after = doc.pixels()
        for (at in listOf(5 to 5, 250 to 5, 5 to 250, 250 to 250).map { (x, y) -> y * 256 + x }) {
            for (shift in listOf(
                16,
                8,
                0,
            )) {
                assertEquals((before[at] ushr shift and 0xFF).toFloat(), (after[at] ushr shift and 0xFF).toFloat(), 2f)
            }
        }
        doc.close()
    }

    @Test
    fun aTipFollowsItsSettings() = runBlocking {
        val doc = documentWithCube(scope)
        val tip = assertNotNull(doc.substanceTip(path))
        doc.paint.loadedAlphas += tip
        val source = assertNotNull(tip.substance)
        doc.paint.substances.change(SubstancePlace.Tip(tip.fileName), source.with(BRIGHTNESS, listOf(0.5f)))
        await { doc.paint.loadedAlphas.single() !== tip }
        assertEquals(listOf(0.5f), doc.paint.loadedAlphas.single().substance?.numbers?.get("brightness"))
        doc.close()
    }

    @Test
    fun aFileThatCannotBeReadIsNamed() = runBlocking {
        Substances.reader = SubstanceReader { _, _, _ -> null }
        val doc = documentWithCube(scope)
        file.writeBytes(byteArrayOf(9))
        assertEquals(null, doc.substanceTip(path))
        assertTrue(assertNotNull(doc.announcement).text.contains(file.name))
        doc.close()
    }

    private suspend fun Ditto3dDocument.gray(): Int = pixels().first() and 0xFF

    private fun Ditto3dDocument.source(place: SubstancePlace.Fill): SubstanceSource =
        source(paint.fillConfigs.getValue(place.set to place.layerId).materialLink)

    private fun Ditto3dDocument.maskSource(layer: Int): SubstanceSource = source(paint.maskEffects(layer).single().materialLink)

    private fun Ditto3dDocument.source(link: MaterialLink?): SubstanceSource =
        assertNotNull(assertNotNull(paint.materials.find(assertNotNull(link))).substance)

    private fun answerTo(message: ByteArray): ByteArray {
        val question = Json.parseToJsonElement(message.decodeToString(4, 4 + message.lengthAtStart())).jsonObject
        if (question.getValue("do") == JsonPrimitive("describe")) return answer(Json.encodeToString(SubstanceDescription(listOf(GRAPH))))
        val edge = 1 shl question.getValue("size").jsonArray[0].jsonPrimitive.int
        val brightness =
            question.getValue("values").jsonArray.firstOrNull()?.jsonArray?.get(1)?.jsonArray?.single()?.jsonPrimitive?.float ?: 1f
        val picture = """{"id":"basecolor","width":$edge,"height":$edge,"channels":1,"bits":8,"offset":0}"""
        return answer("""{"pictures":[$picture]}""", ByteArray(edge * edge) { (brightness * 255).roundToInt().toByte() })
    }

    /** Gives its picture back as it is. */
    private fun filter(message: ByteArray): ByteArray {
        val length = message.lengthAtStart()
        val question = Json.parseToJsonElement(message.decodeToString(4, 4 + length)).jsonObject
        if (question.getValue("do") == JsonPrimitive("describe")) {
            val input = SubstanceSetting("input", kind = SubstanceSettingKind.Picture, gray = true)
            val graph = SubstanceGraph("Filter", mainInput = "input", settings = listOf(input), outputs = listOf(SubstanceOutput("output")))
            return answer(Json.encodeToString(SubstanceDescription(listOf(graph))))
        }
        val picture = question.getValue("pictures").jsonArray.single().jsonObject
        assertEquals(1, picture.getValue("channels").jsonPrimitive.int)
        val text = JsonObject(mapOf("pictures" to JsonArray(listOf(JsonObject(picture + ("id" to JsonPrimitive("output")))))))
        return answer(text.toString(), message.copyOfRange(4 + length, message.size))
    }

    private fun answer(text: String, pixels: ByteArray = ByteArray(0)): ByteArray =
        text.encodeToByteArray().let { it.size.toLittleEndian() + it + pixels }

    private companion object {
        const val FILTER: Byte = 7
        val BRIGHTNESS = SubstanceSetting("brightness", kind = SubstanceSettingKind.Float, default = listOf(1f))
        val GRAPH = SubstanceGraph("Pattern", settings = listOf(BRIGHTNESS), outputs = listOf(SubstanceOutput("basecolor")))
    }
}
