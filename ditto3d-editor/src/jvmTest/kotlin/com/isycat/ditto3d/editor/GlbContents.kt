package com.isycat.ditto3d.editor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.test.assertNotNull

private const val JSON_LENGTH = 12
private const val JSON_START = 20
private const val CHUNK_HEADER = 8

/** The materials and pictures in the bytes of a GLB file, read as another program would. */
internal class GlbContents(private val bytes: ByteArray) {
    class Picture(val type: String, bytes: ByteArray) {
        /** The color in the middle. */
        val color: Int = Image.makeFromEncoded(bytes).use { image ->
            Bitmap.makeFromImage(image).use { it.getColor(it.width / 2, it.height / 2) }
        }
    }

    private val jsonLength = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).getInt(JSON_LENGTH)
    val json = bytes.decodeToString(JSON_START, JSON_START + jsonLength)
    private val file = Json.parseToJsonElement(json).jsonObject

    val pictures: List<Picture> = file["images"]?.jsonArray.orEmpty().map { image ->
        val view = item("bufferViews", image.jsonObject["bufferView"])
        val start = JSON_START + jsonLength + CHUNK_HEADER + view.getValue("byteOffset").jsonPrimitive.int
        val type = image.jsonObject.getValue("mimeType").jsonPrimitive.content.substringAfter('/')
        Picture(type, bytes.copyOfRange(start, start + view.getValue("byteLength").jsonPrimitive.int))
    }

    /** The name of each material with its base color. */
    fun baseColors(): List<Pair<String, Int>> = file.getValue("materials").jsonArray.map { it.jsonObject }.map { material ->
        val index = material.getValue("pbrMetallicRoughness").jsonObject.getValue("baseColorTexture").jsonObject["index"]
        val texture = item("textures", index)
        val source = texture["source"] ?: texture["extensions"]?.jsonObject?.get("EXT_texture_webp")?.jsonObject?.get("source")
        material.getValue("name").jsonPrimitive.content to pictures[assertNotNull(source).jsonPrimitive.int].color
    }

    private fun item(list: String, at: JsonElement?) = file.getValue(list).jsonArray[assertNotNull(at).jsonPrimitive.int].jsonObject
}
