package com.isycat.ditto3d.core.substance

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Runs the reader in `substance/importer` once, apart from the app: a damaged file may end it, but not the app. The messages
 * are described there. Null when it ended without an answer. A cancelled call stops it.
 */
fun interface SubstanceReader {
    suspend fun ask(question: ByteArray, file: ByteArray, onStep: (done: Int, all: Int) -> Unit): ByteArray?
}

/** Why a `.sbsar` file or a graph in it can't be used. [message] is in English, for a bug report. */
class SubstanceException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason { NoReader, Unreadable, Render }
}

/** A picture that a graph made: rows from the top, one or four channels, little endian. */
class SubstanceResult internal constructor(info: PictureInfo, private val bytes: ByteArray, baseOffset: Int = 0) {
    val output: String = info.id
    val width: Int = info.width
    val height: Int = info.height
    val channels: Int = info.channels
    val hasColor: Boolean get() = channels > 1
    val isEightBit: Boolean get() = depth == 1
    private val offset = baseOffset + info.offset
    private val depth = info.bits / Byte.SIZE_BITS
    private val invScale = if (depth == Float.SIZE_BYTES) 0f else 1f / ((1 shl (depth * Byte.SIZE_BITS)) - 1)

    init {
        require(info.offset >= 0 && offset >= 0 && offset + width.toLong() * height * channels * depth <= bytes.size) {
            "The picture $output is cut off"
        }
    }

    /** 0 to 1, or any number in a picture of 32 bits. */
    fun value(x: Int, y: Int, channel: Int): Float = readAt(offset + ((y * width + x) * channels + channel) * depth)

    /** Reads RGB into [dst] from one pixel offset instead of recomputing coordinates per channel. */
    fun readRgb(x: Int, y: Int, dst: FloatArray) {
        val base = offset + (y * width + x) * channels * depth
        if (channels <= 1) {
            val g = readAt(base)
            dst[0] = g
            dst[1] = g
            dst[2] = g
            return
        }
        when (depth) {
            1 -> {
                dst[0] = (bytes[base].toInt() and BYTE_MASK) * invScale
                dst[1] = (bytes[base + 1].toInt() and BYTE_MASK) * invScale
                dst[2] = (bytes[base + 2].toInt() and BYTE_MASK) * invScale
            }
            Short.SIZE_BYTES -> {
                dst[0] = readU16(base) * invScale
                dst[1] = readU16(base + Short.SIZE_BYTES) * invScale
                dst[2] = readU16(base + Short.SIZE_BYTES * 2) * invScale
            }
            Float.SIZE_BYTES -> {
                dst[0] = Float.fromBits(bytes.littleEndianInt(base))
                dst[1] = Float.fromBits(bytes.littleEndianInt(base + Float.SIZE_BYTES))
                dst[2] = Float.fromBits(bytes.littleEndianInt(base + Float.SIZE_BYTES * 2))
            }
            else -> {
                dst[0] = bytes.littleEndian(base, depth) * invScale
                dst[1] = bytes.littleEndian(base + depth, depth) * invScale
                dst[2] = bytes.littleEndian(base + depth * 2, depth) * invScale
            }
        }
    }

    /** Reads one full row as normalized floats (`width` elements if 1 channel, else `width * channels`) into [dst]. */
    fun readRowFloats(y: Int, dst: FloatArray) {
        val count = width * channels
        var base = offset + y * count * depth
        when (depth) {
            1 -> for (i in 0 until count) dst[i] = (bytes[base + i].toInt() and BYTE_MASK) * invScale
            Short.SIZE_BYTES -> for (i in 0 until count) {
                dst[i] = readU16(base) * invScale
                base += Short.SIZE_BYTES
            }
            Float.SIZE_BYTES -> for (i in 0 until count) {
                dst[i] = Float.fromBits(bytes.littleEndianInt(base))
                base += Float.SIZE_BYTES
            }
            else -> for (i in 0 until count) {
                dst[i] = bytes.littleEndian(base, depth) * invScale
                base += depth
            }
        }
    }

    /** Reads one full row as 0..255 gray values into [dst], avoiding float conversion for 8-bit single-channel maps. */
    fun readRowGrayBytes(y: Int, dst: IntArray, invert: Boolean = false) {
        val stride = channels * depth
        val base = offset + y * width * stride
        if (channels <= 1) {
            readRowGraySingleChannel(base, stride, dst, invert)
            return
        }
        when (depth) {
            1 -> readRowGrayRgb8(base, stride, dst, invert)
            Short.SIZE_BYTES -> readRowGrayRgb16(base, stride, dst, invert)
            Float.SIZE_BYTES -> readRowGrayRgb32(base, stride, dst, invert)
            else -> readRowGrayRgbGeneric(base, stride, dst, invert)
        }
    }

    private fun readRowGrayRgb8(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        val scale = invScale
        if (invert) {
            for (x in 0 until width) {
                val r = (bytes[base].toInt() and BYTE_MASK) * scale
                val g = (bytes[base + 1].toInt() and BYTE_MASK) * scale
                val b = (bytes[base + 2].toInt() and BYTE_MASK) * scale
                dst[x] = toByte(1f - (LUMA_R * r + LUMA_G * g + LUMA_B * b))
                base += stride
            }
        } else {
            for (x in 0 until width) {
                val r = (bytes[base].toInt() and BYTE_MASK) * scale
                val g = (bytes[base + 1].toInt() and BYTE_MASK) * scale
                val b = (bytes[base + 2].toInt() and BYTE_MASK) * scale
                dst[x] = toByte(LUMA_R * r + LUMA_G * g + LUMA_B * b)
                base += stride
            }
        }
    }

    private fun readRowGrayRgb16(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        val scale = invScale
        val offG = Short.SIZE_BYTES
        val offB = Short.SIZE_BYTES * 2
        if (invert) {
            for (x in 0 until width) {
                val r = readU16(base) * scale
                val g = readU16(base + offG) * scale
                val b = readU16(base + offB) * scale
                dst[x] = toByte(1f - (LUMA_R * r + LUMA_G * g + LUMA_B * b))
                base += stride
            }
        } else {
            for (x in 0 until width) {
                val r = readU16(base) * scale
                val g = readU16(base + offG) * scale
                val b = readU16(base + offB) * scale
                dst[x] = toByte(LUMA_R * r + LUMA_G * g + LUMA_B * b)
                base += stride
            }
        }
    }

    private fun readRowGrayRgb32(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        val offG = Float.SIZE_BYTES
        val offB = Float.SIZE_BYTES * 2
        if (invert) {
            for (x in 0 until width) {
                val r = Float.fromBits(bytes.littleEndianInt(base))
                val g = Float.fromBits(bytes.littleEndianInt(base + offG))
                val b = Float.fromBits(bytes.littleEndianInt(base + offB))
                dst[x] = toByte(1f - (LUMA_R * r + LUMA_G * g + LUMA_B * b))
                base += stride
            }
        } else {
            for (x in 0 until width) {
                val r = Float.fromBits(bytes.littleEndianInt(base))
                val g = Float.fromBits(bytes.littleEndianInt(base + offG))
                val b = Float.fromBits(bytes.littleEndianInt(base + offB))
                dst[x] = toByte(LUMA_R * r + LUMA_G * g + LUMA_B * b)
                base += stride
            }
        }
    }

    private fun readRowGrayRgbGeneric(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        val d2 = depth * 2
        for (x in 0 until width) {
            val luma = LUMA_R * readAt(base) + LUMA_G * readAt(base + depth) + LUMA_B * readAt(base + d2)
            dst[x] = toByte(if (invert) 1f - luma else luma)
            base += stride
        }
    }

    private fun readRowGraySingleChannel(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        when (depth) {
            1 -> readRowGraySingle8(rowBase, dst, invert)
            Short.SIZE_BYTES -> readRowGraySingle16(rowBase, stride, dst, invert)
            Float.SIZE_BYTES -> readRowGraySingle32(rowBase, stride, dst, invert)
            else -> readRowGraySingleGeneric(rowBase, stride, dst, invert)
        }
    }

    private fun readRowGraySingle8(rowBase: Int, dst: IntArray, invert: Boolean) {
        if (invert) {
            for (x in 0 until width) dst[x] = BYTE_MASK - (bytes[rowBase + x].toInt() and BYTE_MASK)
        } else {
            for (x in 0 until width) dst[x] = bytes[rowBase + x].toInt() and BYTE_MASK
        }
    }

    private fun readRowGraySingle16(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        if (invert) {
            for (x in 0 until width) {
                dst[x] = BYTE_MASK - u16ToByte(readU16(base))
                base += stride
            }
        } else {
            for (x in 0 until width) {
                dst[x] = u16ToByte(readU16(base))
                base += stride
            }
        }
    }

    private fun readRowGraySingle32(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        if (invert) {
            for (x in 0 until width) {
                dst[x] = toByte(1f - Float.fromBits(bytes.littleEndianInt(base)))
                base += stride
            }
        } else {
            for (x in 0 until width) {
                dst[x] = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                base += stride
            }
        }
    }

    private fun readRowGraySingleGeneric(rowBase: Int, stride: Int, dst: IntArray, invert: Boolean) {
        var base = rowBase
        for (x in 0 until width) {
            val v = readAt(base)
            dst[x] = toByte(if (invert) 1f - v else v)
            base += stride
        }
    }

    /** Packs one full row as `0xAARRGGBB` into [dst] at [dstOffset], optionally overriding alpha from [alphaBytes]. */
    fun readRowArgb(y: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray? = null) {
        val stride = channels * depth
        val base = offset + y * width * stride
        if (depth == 1) {
            readRowArgb8(base, stride, dst, dstOffset, alphaBytes)
            return
        }
        readRowArgbHighDepth(base, stride, dst, dstOffset, alphaBytes)
    }

    private fun readRowArgb8(rowBase: Int, stride: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) {
        var base = rowBase
        val opaque = BYTE_MASK shl BYTE_3_SHIFT
        when {
            channels <= 1 && alphaBytes == null -> for (x in 0 until width) {
                val g = bytes[base + x].toInt() and BYTE_MASK
                dst[dstOffset + x] = opaque or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
            }
            channels <= 1 && alphaBytes != null -> for (x in 0 until width) {
                val g = bytes[base + x].toInt() and BYTE_MASK
                val a = alphaBytes[x]
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
            }
            channels >= ALPHA_CHANNEL_COUNT && alphaBytes == null -> for (x in 0 until width) {
                val r = bytes[base].toInt() and BYTE_MASK
                val g = bytes[base + 1].toInt() and BYTE_MASK
                val b = bytes[base + 2].toInt() and BYTE_MASK
                val a = bytes[base + BYTE_3_OFFSET].toInt() and BYTE_MASK
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            alphaBytes == null -> for (x in 0 until width) {
                val r = bytes[base].toInt() and BYTE_MASK
                val g = bytes[base + 1].toInt() and BYTE_MASK
                val b = bytes[base + 2].toInt() and BYTE_MASK
                dst[dstOffset + x] = opaque or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            else -> for (x in 0 until width) {
                val r = bytes[base].toInt() and BYTE_MASK
                val g = bytes[base + 1].toInt() and BYTE_MASK
                val b = bytes[base + 2].toInt() and BYTE_MASK
                val a = alphaBytes[x]
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
        }
    }

    private fun readRowArgbHighDepth(rowBase: Int, stride: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) {
        when (depth) {
            Short.SIZE_BYTES -> readRowArgb16(rowBase, stride, dst, dstOffset, alphaBytes)
            Float.SIZE_BYTES -> readRowArgb32(rowBase, stride, dst, dstOffset, alphaBytes)
            else -> readRowArgbGeneric(rowBase, stride, dst, dstOffset, alphaBytes)
        }
    }

    private fun readRowArgbGeneric(rowBase: Int, stride: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) {
        var base = rowBase
        val alphaOff = BYTE_3_OFFSET * depth
        val hasAlphaChannel = channels >= ALPHA_CHANNEL_COUNT
        val d2 = depth * 2
        if (channels <= 1) {
            for (x in 0 until width) {
                val a = alphaBytes?.get(x) ?: BYTE_MASK
                val g = toByte(readAt(base))
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
                base += stride
            }
            return
        }
        for (x in 0 until width) {
            val a = alphaBytes?.get(x) ?: if (hasAlphaChannel) toByte(readAt(base + alphaOff)) else BYTE_MASK
            val r = toByte(readAt(base))
            val g = toByte(readAt(base + depth))
            val b = toByte(readAt(base + d2))
            dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
            base += stride
        }
    }

    private fun readRowArgb16(rowBase: Int, stride: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) {
        var base = rowBase
        val opaque = BYTE_MASK shl BYTE_3_SHIFT
        val offG = Short.SIZE_BYTES
        val offB = Short.SIZE_BYTES * 2
        val offA = Short.SIZE_BYTES * BYTE_3_OFFSET
        when {
            channels <= 1 && alphaBytes == null -> for (x in 0 until width) {
                val g = u16ToByte(readU16(base))
                dst[dstOffset + x] = opaque or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
                base += stride
            }
            channels <= 1 && alphaBytes != null -> for (x in 0 until width) {
                val g = u16ToByte(readU16(base))
                dst[dstOffset + x] = (alphaBytes[x] shl BYTE_3_SHIFT) or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
                base += stride
            }
            channels >= ALPHA_CHANNEL_COUNT && alphaBytes == null -> for (x in 0 until width) {
                val r = u16ToByte(readU16(base))
                val g = u16ToByte(readU16(base + offG))
                val b = u16ToByte(readU16(base + offB))
                val a = u16ToByte(readU16(base + offA))
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            alphaBytes == null -> for (x in 0 until width) {
                val r = u16ToByte(readU16(base))
                val g = u16ToByte(readU16(base + offG))
                val b = u16ToByte(readU16(base + offB))
                dst[dstOffset + x] = opaque or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            else -> for (x in 0 until width) {
                val r = u16ToByte(readU16(base))
                val g = u16ToByte(readU16(base + offG))
                val b = u16ToByte(readU16(base + offB))
                dst[dstOffset + x] = (alphaBytes[x] shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
        }
    }

    private fun readRowArgb32(rowBase: Int, stride: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) {
        var base = rowBase
        val opaque = BYTE_MASK shl BYTE_3_SHIFT
        val offG = Float.SIZE_BYTES
        val offB = Float.SIZE_BYTES * 2
        val offA = Float.SIZE_BYTES * BYTE_3_OFFSET
        when {
            channels <= 1 && alphaBytes == null -> for (x in 0 until width) {
                val g = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                dst[dstOffset + x] = opaque or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
                base += stride
            }
            channels <= 1 && alphaBytes != null -> for (x in 0 until width) {
                val g = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                dst[dstOffset + x] = (alphaBytes[x] shl BYTE_3_SHIFT) or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
                base += stride
            }
            channels >= ALPHA_CHANNEL_COUNT && alphaBytes == null -> for (x in 0 until width) {
                val r = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                val g = toByte(Float.fromBits(bytes.littleEndianInt(base + offG)))
                val b = toByte(Float.fromBits(bytes.littleEndianInt(base + offB)))
                val a = toByte(Float.fromBits(bytes.littleEndianInt(base + offA)))
                dst[dstOffset + x] = (a shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            alphaBytes == null -> for (x in 0 until width) {
                val r = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                val g = toByte(Float.fromBits(bytes.littleEndianInt(base + offG)))
                val b = toByte(Float.fromBits(bytes.littleEndianInt(base + offB)))
                dst[dstOffset + x] = opaque or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
            else -> for (x in 0 until width) {
                val r = toByte(Float.fromBits(bytes.littleEndianInt(base)))
                val g = toByte(Float.fromBits(bytes.littleEndianInt(base + offG)))
                val b = toByte(Float.fromBits(bytes.littleEndianInt(base + offB)))
                dst[dstOffset + x] = (alphaBytes[x] shl BYTE_3_SHIFT) or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
        }
    }

    /** Packs one full 8-bit row through an sRGB-to-linear byte LUT into `0xFFRRGGBB` in [dst]. */
    fun readRowMappedOpaque(y: Int, dst: IntArray, dstOffset: Int, lut: IntArray) {
        val stride = channels * depth
        var base = offset + y * width * stride
        val opaque = BYTE_MASK shl BYTE_3_SHIFT
        if (channels <= 1) {
            for (x in 0 until width) {
                val g = lut[bytes[base + x].toInt() and BYTE_MASK]
                dst[dstOffset + x] = opaque or (g shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or g
            }
        } else {
            for (x in 0 until width) {
                val r = lut[bytes[base].toInt() and BYTE_MASK]
                val g = lut[bytes[base + 1].toInt() and BYTE_MASK]
                val b = lut[bytes[base + 2].toInt() and BYTE_MASK]
                dst[dstOffset + x] = opaque or (r shl BYTE_2_SHIFT) or (g shl Byte.SIZE_BITS) or b
                base += stride
            }
        }
    }

    private fun readAt(at: Int): Float = when (depth) {
        1 -> (bytes[at].toInt() and BYTE_MASK) * invScale
        Short.SIZE_BYTES -> readU16(at) * invScale
        Float.SIZE_BYTES -> Float.fromBits(bytes.littleEndianInt(at))
        else -> bytes.littleEndian(at, depth) * invScale
    }

    private fun readU16(at: Int): Int = (bytes[at].toInt() and BYTE_MASK) or ((bytes[at + 1].toInt() and BYTE_MASK) shl Byte.SIZE_BITS)

    // Exact for every u16 in 0..65535: (u * 255 + 32895) >>> 16 == round(u * 255 / 65535).
    private fun u16ToByte(value: Int): Int = (value * BYTE_MASK + U16_ROUND_BIAS) ushr BYTE_2_SHIFT

    private fun toByte(value: Float): Int = when {
        value <= 0f -> 0
        value >= 1f -> BYTE_MASK
        else -> (value * BYTE_MASK + ROUND_HALF).toInt().coerceIn(0, BYTE_MASK)
    }
}

/** Where a picture is in the bytes beside a message. */
@Serializable
internal class PictureInfo(val id: String, val width: Int, val height: Int, val channels: Int, val bits: Int, val offset: Int)

/** Reads `.sbsar` files. The program that shows the editor gives it the [reader]. */
object Substances {
    var reader: SubstanceReader? = null

    /** The graphs use all processor cores, so more at once would not be faster. The second place is for quick ones beside a slow one. */
    private val places = Semaphore(2)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun describe(file: SubstanceFile): SubstanceDescription {
        val (text, _, _) = ask(buildJsonObject { put("do", "describe") }, ByteArray(0), file) { _, _ -> }
        return json.decodeFromJsonElement(text)
    }

    /**
     * What a graph makes with its settings, in pictures of 2 to the power of [edge] pixels unless the graph has a size of its
     * own. With no [outputs], all of them.
     */
    suspend fun render(
        source: SubstanceSource,
        edge: Int,
        outputs: List<String> = emptyList(),
        onStep: (done: Int, all: Int) -> Unit = { _, _ -> },
    ): List<SubstanceResult> {
        val pictures = source.pictures.entries.toList()
        var room = 0
        val places = pictures.map { (_, picture) -> room.also { room += picture.bytes.size } }
        val pixels = ByteArray(room)
        pictures.forEachIndexed { index, (_, picture) -> picture.bytes.copyInto(pixels, places[index]) }
        val question = buildJsonObject {
            put("do", "render")
            put("graph", source.graph)
            putJsonArray("size") { repeat(2) { add(JsonPrimitive(edge)) } }
            putJsonArray("values") {
                for ((id, numbers) in source.numbers) add(pair(id, JsonArray(numbers.map(::JsonPrimitive))))
                for ((id, text) in source.texts) add(pair(id, JsonPrimitive(text)))
            }
            putJsonArray("pictures") {
                pictures.forEachIndexed { index, (id, picture) ->
                    add(
                        json.encodeToJsonElement(
                            PictureInfo.serializer(),
                            PictureInfo(id, picture.width, picture.height, picture.channels, Byte.SIZE_BITS, places[index]),
                        ),
                    )
                }
            }
            putJsonArray("outputs") { outputs.forEach { add(JsonPrimitive(it)) } }
        }
        val (text, bytes, baseOffset) = ask(question, pixels, source.file, onStep)
        return json.decodeFromJsonElement<Rendered>(text).pictures.map { SubstanceResult(it, bytes, baseOffset) }
    }

    private fun pair(id: String, value: JsonElement): JsonArray = buildJsonArray {
        add(JsonPrimitive(id))
        add(value)
    }

    private suspend fun ask(
        question: JsonElement,
        pixels: ByteArray,
        file: SubstanceFile,
        onStep: (Int, Int) -> Unit,
    ): Triple<JsonElement, ByteArray, Int> {
        val reader = reader ?: noReader()
        val answer = places.withPermit { reader.ask(message(question, pixels), file.bytes, onStep) }
            ?: throw SubstanceException(SubstanceException.Reason.Render, "The reader ended without an answer")
        val length = answer.lengthAtStart()
        val text = json.parseToJsonElement(answer.decodeToString(Int.SIZE_BYTES, Int.SIZE_BYTES + length))
        text.jsonObject["failed"]?.let { throw failure(it, text.jsonObject["detail"]) }
        return Triple(text, answer, Int.SIZE_BYTES + length)
    }

    private fun noReader(): Nothing = throw SubstanceException(SubstanceException.Reason.NoReader, "There is no reader for .sbsar files")

    private fun failure(kind: JsonElement, detail: JsonElement?): SubstanceException {
        val isUnreadable = kind == JsonPrimitive("unreadable")
        val reason = if (isUnreadable) SubstanceException.Reason.Unreadable else SubstanceException.Reason.Render
        return SubstanceException(reason, detail?.jsonPrimitive?.contentOrNull.orEmpty())
    }

    private fun message(text: JsonElement, pixels: ByteArray): ByteArray {
        val bytes = text.toString().encodeToByteArray()
        val out = ByteArray(Int.SIZE_BYTES + bytes.size + pixels.size)
        val size = bytes.size
        repeat(Int.SIZE_BYTES) { out[it] = (size ushr (it * Byte.SIZE_BITS)).toByte() }
        bytes.copyInto(out, Int.SIZE_BYTES)
        pixels.copyInto(out, Int.SIZE_BYTES + bytes.size)
        return out
    }

    @Serializable
    private class Rendered(val pictures: List<PictureInfo>)
}

/** The number in the first four bytes. */
fun ByteArray.lengthAtStart(at: Int = 0): Int {
    if (size < at + Int.SIZE_BYTES) throw SubstanceException(SubstanceException.Reason.Render, "The reader's answer is cut off")
    return littleEndianInt(at)
}

private const val BYTE_MASK = 0xFF
private const val U16_ROUND_BIAS = 32895
private const val BYTE_2_SHIFT = 16
private const val BYTE_3_SHIFT = 24
private const val BYTE_3_OFFSET = 3
private const val ALPHA_CHANNEL_COUNT = 4
private const val ROUND_HALF = 0.5f
private const val LUMA_R = 0.299f
private const val LUMA_G = 0.587f
private const val LUMA_B = 0.114f

private fun ByteArray.littleEndianInt(at: Int): Int = (this[at].toInt() and BYTE_MASK) or
    ((this[at + 1].toInt() and BYTE_MASK) shl Byte.SIZE_BITS) or
    ((this[at + 2].toInt() and BYTE_MASK) shl BYTE_2_SHIFT) or
    ((this[at + BYTE_3_OFFSET].toInt() and BYTE_MASK) shl BYTE_3_SHIFT)

private fun ByteArray.littleEndian(at: Int, count: Int): Int {
    var number = 0
    for (byte in 0 until count) {
        number = number or ((this[at + byte].toInt() and BYTE_MASK) shl (byte * Byte.SIZE_BITS))
    }
    return number
}

fun Int.toLittleEndian(): ByteArray = ByteArray(Int.SIZE_BYTES) { (this ushr (it * Byte.SIZE_BITS)).toByte() }
