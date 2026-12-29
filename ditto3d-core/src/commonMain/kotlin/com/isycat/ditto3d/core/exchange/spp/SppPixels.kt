package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import com.isycat.ditto3d.core.exchange.binary.count
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unpackLz4Block
import com.isycat.ditto3d.core.exchange.binary.unreadable
import com.isycat.ditto3d.core.exchange.hdf5.Hdf5File
import com.isycat.ditto3d.core.exchange.jpeg2000.Jpeg2000Picture
import com.isycat.ditto3d.core.exchange.jpeg2000.readJpeg2000
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.PaintingPicture
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import kotlin.math.pow
import kotlin.math.roundToInt

internal const val MAX_8 = 255f
internal const val MAX_16 = 65_535f
private const val U8_COUNT = 256
private val U8_TO_F32 = FloatArray(U8_COUNT) { it / MAX_8 }
private const val MAX_SIDE = 32_768
private const val BYTE_2_SHIFT = 16
private const val BYTE_3_SHIFT = 24
private const val BYTE_3_OFFSET = 3

/** From an sRGB value to linear light, both from 0 to 1. */
internal fun srgbToLinear(value: Float): Float {
    val straightEnd = 0.04045f
    val straight = 12.92f
    val offset = 0.055f
    val power = 2.4f
    return if (value <= straightEnd) value / straight else ((value + offset) / (1 + offset)).pow(power)
}

internal fun linearToSrgb(value: Float): Float {
    val straightEnd = 0.0031308f
    val straight = 12.92f
    val offset = 0.055f
    val power = 1 / 2.4f
    val limited = value.coerceIn(0f, 1f)
    return if (limited <= straightEnd) limited * straight else (1 + offset) * limited.pow(power) - offset
}

/** A number of 16 bits with a sign, five bits of exponent and ten of fraction. */
internal fun halfToFloat(half: Int): Float {
    val fractionBits = 10
    val fractionMask = 0x3FF
    val exponentMask = 0x1F
    val signMask = 0x8000
    val floatFractionBits = 23
    val rebias = 112
    val smallest = 1f / (1 shl 24)
    val sign = if (half and signMask != 0) -1f else 1f
    val exponent = (half shr fractionBits) and exponentMask
    val fraction = half and fractionMask
    return sign * when (exponent) {
        0 -> fraction * smallest
        exponentMask -> if (fraction == 0) Float.POSITIVE_INFINITY else Float.NaN
        else -> Float.fromBits(((exponent + rebias) shl floatFractionBits) or (fraction shl (floatFractionBits - fractionBits)))
    }
}

/** How the numbers of a stored picture are to be understood. */
internal enum class Samples(val bytes: Int) {
    Bits8(bytes = 1),
    Bits16(bytes = 2),
    Half(bytes = 2),
    Float32(bytes = 4),
}

/** The unpacked bytes of a picture with [components] numbers for each pixel. */
internal class RawPicture(
    val width: Int,
    val height: Int,
    val components: Int,
    val samples: Samples,
    val bytes: ByteArray,
    val bottomFirst: Boolean,
) {
    init {
        if (bytes.size.toLong() != width.toLong() * height * components * samples.bytes) unreadable("A picture has the wrong size")
    }

    /** Whether it holds whole numbers, which stand for 0 to 1. */
    val isWhole: Boolean get() = samples == Samples.Bits8 || samples == Samples.Bits16

    /** The place of a pixel, where [y] counts from the top. */
    fun pixel(x: Int, y: Int): Int = (if (bottomFirst) height - 1 - y else y) * width + x

    fun byteAt(pixel: Int, component: Int): Int = bytes[pixel * components + component].toUByte().toInt()

    fun value(pixel: Int, component: Int): Float {
        val at = (pixel * components + component) * samples.bytes
        return when (samples) {
            Samples.Bits8 -> U8_TO_F32[byte(at)]
            Samples.Bits16 -> pair(at) / MAX_16
            Samples.Half -> halfToFloat(pair(at)).takeIf { it.isFinite() } ?: 0f
            Samples.Float32 -> Float.fromBits(pair(at) or (pair(at + 2) shl Short.SIZE_BITS)).takeIf { it.isFinite() } ?: 0f
        }
    }

    private fun byte(at: Int): Int = bytes[at].toUByte().toInt()

    private fun pair(at: Int): Int = byte(at) or (byte(at + 1) shl Byte.SIZE_BITS)
}

/** Builds pixels out of numbers from 0 to 1. */
internal inline fun paintPixels(width: Int, height: Int, components: Int, depth: PictureDepth, value: (Int, Int) -> Float): PaintingPixels {
    val bytes = ByteArray(width * height * components * depth.bytes)
    for (pixel in 0 until width * height) depth.write(bytes, pixel, components) { value(pixel, it) }
    return PaintingPixels(width, height, components, depth, bytes)
}

/** The same for a whole texture, on all cores. */
internal suspend inline fun paintTexture(
    width: Int,
    height: Int,
    components: Int,
    depth: PictureDepth,
    crossinline value: (Int, Int) -> Float,
): PaintingPixels {
    val bytes = ByteArray(width * height * components * depth.bytes)
    forEachOnAllCores(width * height) { pixel -> depth.write(bytes, pixel, components) { value(pixel, it) } }
    return PaintingPixels(width, height, components, depth, bytes)
}

private inline fun PictureDepth.write(into: ByteArray, pixel: Int, components: Int, value: (Int) -> Float) {
    for (component in 0 until components) {
        val at = (pixel * components + component) * bytes
        val number = value(component)
        when (this) {
            PictureDepth.Bits8 -> into[at] = (number.coerceIn(0f, 1f) * MAX_8).roundToInt().toByte()
            PictureDepth.Bits16 -> {
                val whole = (number.coerceIn(0f, 1f) * MAX_16).roundToInt()
                into[at] = whole.toByte()
                into[at + 1] = (whole shr Byte.SIZE_BITS).toByte()
            }
            PictureDepth.Float32 -> {
                val bits = number.toRawBits()
                into[at] = bits.toByte()
                into[at + 1] = (bits shr Byte.SIZE_BITS).toByte()
                into[at + 2] = (bits shr BYTE_2_SHIFT).toByte()
                into[at + BYTE_3_OFFSET] = (bits shr BYTE_3_SHIFT).toByte()
            }
        }
    }
}

/** A finished channel, as the program last kept it. */
internal class SppFinishedChannel private constructor(
    private val file: Hdf5File,
    private val path: String,
    private val channel: SppChannel,
    override val width: Int,
    override val height: Int,
    private val format: StoredFormat,
) : PaintingPicture {
    override val components: Int get() = channel.target.components

    private class StoredFormat(val components: Int, val samples: Samples, val isSrgb: Boolean = false)

    private suspend fun readRaw(): RawPicture {
        val bytes = file.read(path) ?: unreadable("A finished channel is missing")
        val settings = SppPropertyMap.read(bytes)
        val packedSize = ByteReader(bytes, settings.end, bigEndian = true)
        val packed = packedSize.count(1)
        val start = packedSize.position
        val size = width.toLong() * height * format.components * format.samples.bytes
        val stored = settings.long("bufferSize")
        if (stored != size) unreadable("A finished channel has the wrong size")
        val content = unpackLz4Block(bytes, start, start + packed, size.toInt())
        return RawPicture(width, height, format.components, format.samples, content, bottomFirst = true)
    }

    /** What the painted part of the channel looks like on average, as in the file and with colors in linear light. */
    suspend fun average(): FloatArray {
        val raw = readRaw()
        val alpha = format.components - 1
        val sums = DoubleArray(components)
        var weight = 0.0
        for (pixel in 0 until width * height step AVERAGE_STEP) {
            val covered = raw.value(pixel, alpha)
            if (covered <= 0f) continue
            for (c in 0 until components) {
                sums[c] += raw.linear(pixel, minOf(c, alpha - 1)).toDouble()
            }
            weight += covered
        }
        return FloatArray(components) { if (weight > 0.0) (sums[it] / weight).toFloat() else 0f }
    }

    /** All of the channel on [width] by [height] pixels, with numbers like those of [average]. */
    suspend fun shrunk(width: Int, height: Int): FloatArray {
        val raw = readRaw()
        val sums = FloatArray(width * height * components)
        val counts = IntArray(width * height)
        val dstX = IntArray(this.width) { (it.toLong() * width / this.width).toInt() }
        val alpha = format.components - 1
        for (y in 0 until this.height) {
            val toRow = (y.toLong() * height / this.height).toInt() * width
            val srcRow = (if (raw.bottomFirst) this.height - 1 - y else y) * this.width
            for (x in 0 until this.width) {
                val to = toRow + dstX[x]
                val at = srcRow + x
                counts[to]++
                val covered = raw.value(at, alpha).coerceIn(0f, 1f)
                val base = to * components
                for (c in 0 until components) sums[base + c] += raw.shownWithCoverage(at, c, alpha, covered)
            }
        }
        for (pixel in counts.indices) {
            val invCount = 1f / maxOf(1, counts[pixel])
            val base = pixel * components
            for (c in 0 until components) sums[base + c] *= invCount
        }
        return sums
    }

    override suspend fun load(): PaintingPixels {
        val raw = try {
            readRaw()
        } catch (e: UnreadableFileException) {
            throw InvalidPainting("A finished channel can't be read. ${e.message}.", e)
        }
        val bytes = ByteArray(width * height * components * channel.depth.bytes)
        val alpha = format.components - 1
        forEachOnAllCores(height) { y ->
            val dstRow = y * width
            val srcRow = (if (raw.bottomFirst) height - 1 - y else y) * width
            for (x in 0 until width) {
                val at = srcRow + x
                val covered = raw.value(at, alpha).coerceIn(0f, 1f)
                channel.depth.write(bytes, dstRow + x, components) { component ->
                    channel.toTarget(raw.shownWithCoverage(at, component, alpha, covered), component)
                }
            }
        }
        return PaintingPixels(width, height, components, channel.depth, bytes)
    }

    /** What is stored has already been multiplied by how much of it there is. The rest shows an unpainted surface. */
    private fun RawPicture.shownWithCoverage(pixel: Int, component: Int, alpha: Int, covered: Float): Float {
        val painted = if (covered > 0f) linear(pixel, minOf(component, alpha - 1)) else 0f
        return painted + (1f - covered) * channel.unpainted(component)
    }

    private fun RawPicture.linear(pixel: Int, component: Int): Float =
        if (format.isSrgb) linearShades[byteAt(pixel, component)] else value(pixel, component)

    companion object {
        private const val LAST_SHADE = 255

        /** Colors in sRGB always have 8 bits. */
        private val linearShades = FloatArray(LAST_SHADE + 1) { srgbToLinear(it / LAST_SHADE.toFloat()) }
        private const val SRGB_WITH_ALPHA = 35_907
        private const val GRAY_WITH_ALPHA = 33_323
        private const val GRAY_HALF_WITH_ALPHA = 33_327
        private const val COLOR_HALF_WITH_ALPHA = 34_842
        private const val SETTINGS_SIZE = 4_096

        /** Enough pixels for an average, and not in line with the rows of any size that textures have. */
        private const val AVERAGE_STEP = 61

        /** Null if there is no such channel, or if it is stored in a way that can't be read. */
        suspend fun open(file: Hdf5File, path: String, channel: SppChannel): SppFinishedChannel? {
            val settings = SppPropertyMap.read(file.read(path, SETTINGS_SIZE) ?: return null)
            val format = when (settings.int("internalFormat")) {
                SRGB_WITH_ALPHA -> StoredFormat(components = 4, Samples.Bits8, isSrgb = true)
                GRAY_WITH_ALPHA -> StoredFormat(components = 2, Samples.Bits8)
                GRAY_HALF_WITH_ALPHA -> StoredFormat(components = 2, Samples.Half)
                COLOR_HALF_WITH_ALPHA -> StoredFormat(components = 4, Samples.Half)
                else -> null
            }
            val width = settings.int("width") ?: 0
            val height = settings.int("height") ?: 0
            val sound = width in 1..MAX_SIDE && height in 1..MAX_SIDE && settings.text("compression") == "lz4"
            return if (format != null && sound) SppFinishedChannel(file, path, channel, width, height, format) else null
        }
    }
}

/** What the beginning of a picture says that the artist put into the project. */
internal class SppImageForm private constructor(
    private val settings: SppPropertyMap,
    private val isBlueFirst: Boolean,
    form: Pair<Int, Samples>,
) {
    private val width = settings.int("width") ?: 0
    private val height = settings.int("height") ?: 0
    private val components = form.first
    private val samples = form.second
    private val compression = settings.text("compression")

    init {
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) unreadable("A picture has no size")
        if (width.toLong() * height * components * samples.bytes > Int.MAX_VALUE) unreadable("A picture is too large")
        val isKnown = if (compression == TILES) samples == Samples.Bits8 || samples == Samples.Bits16 else compression in listOf(LZ4, PLAIN)
        if (!isKnown) unreadable("A picture is stored in a way that can't be read")
    }

    suspend fun unpack(bytes: ByteArray): RawPicture {
        val from = ByteReader(bytes, settings.end)
        val size = width * height * components * samples.bytes
        val content = when (compression) {
            TILES -> readTiles(from, settings.int("tilesCount") ?: 1, SppTiles(width, height, components, samples))
            LZ4 -> {
                val packed = settings.int("dataSizeLZ4") ?: 0
                from.skip(packed)
                unpackLz4Block(bytes, settings.end, settings.end + packed, size)
            }
            else -> from.skip(size).let { bytes.copyOfRange(it, it + size) }
        }
        if (isBlueFirst && compression != TILES) swapRedAndBlue(content)
        return RawPicture(width, height, components, samples, content, bottomFirst = false)
    }

    private fun swapRedAndBlue(pixels: ByteArray) {
        for (blue in pixels.indices step components) {
            val red = blue + 2
            pixels[blue] = pixels[red].also { pixels[red] = pixels[blue] }
        }
    }

    companion object {
        /** More bytes than this never come before the pixels. */
        const val LONGEST = 4_096
        private const val TILES = "jp2"
        private const val LZ4 = "lz4"
        private const val PLAIN = "raw"
        private val FORMAT_REGEX = Regex("(LUM|RGB|RGBA)(8|16|16F|32F)")

        /** Reads the form out of all [bytes] of a picture, or of the first [LONGEST]. */
        fun read(bytes: ByteArray): SppImageForm {
            val settings = SppPropertyMap.read(bytes)
            val name = settings.text("format").orEmpty()
            val isBlueFirst = name == "BGRA8"
            return SppImageForm(settings, isBlueFirst, formOf(if (isBlueFirst) "RGBA8" else name))
        }

        /** The names say what a pixel is made of and how many bits each part has, with an F for floating point. */
        private fun formOf(name: String): Pair<Int, Samples> {
            val match = FORMAT_REGEX.matchEntire(name) ?: unreadable("A picture is stored in a way that can't be read")
            val components = when (match.groupValues[1]) {
                "LUM" -> 1
                "RGB" -> 3
                else -> 4
            }
            val samples = when (match.groupValues[2]) {
                "8" -> Samples.Bits8
                "16" -> Samples.Bits16
                "16F" -> Samples.Half
                else -> Samples.Float32
            }
            return components to samples
        }
    }
}

/** Reads a picture that the artist put into the project. */
internal suspend fun readSppImage(bytes: ByteArray): RawPicture = SppImageForm.read(bytes).unpack(bytes)

private class SppTiles(val width: Int, val height: Int, val components: Int, val samples: Samples) {
    fun store(picture: Jpeg2000Picture, component: Int, tile: SppTile, out: ByteArray) {
        val from = picture.samples[component]
        val tileW = picture.width
        val tileH = from.size / tileW
        val stride = components * samples.bytes
        val compOff = component * samples.bytes
        val is16 = samples == Samples.Bits16
        var src = 0
        for (y in 0 until tileH) {
            var at = ((tile.y + y) * width + tile.x) * stride + compOff
            for (x in 0 until tileW) {
                val sample = from[src++].toInt()
                out[at] = sample.toByte()
                if (is16) out[at + 1] = (sample shr Byte.SIZE_BITS).toByte()
                at += stride
            }
        }
    }
}

private class SppTile(val x: Int, val y: Int, val size: Int)

private suspend fun readTiles(input: ByteReader, count: Int, form: SppTiles): ByteArray {
    val entrySize = 24
    input.requireRoom(count.toLong(), entrySize)
    val tiles = List(count) {
        val x = input.i32()
        val y = input.i32()
        input.skip(2 * Int.SIZE_BYTES)
        val size = input.i64()
        input.requireRoom(size, 1)
        SppTile(x, y, size.toInt())
    }
    val out = ByteArray(form.width * form.height * form.components * form.samples.bytes)
    for (tile in tiles) {
        val start = input.skip(tile.size)
        val picture = readJpeg2000(input.bytes, start, start + tile.size)
        val fits = tile.x >= 0 && tile.y >= 0 && tile.x <= form.width - picture.width && tile.y <= form.height - picture.height
        if (!fits || picture.samples.size != form.components || picture.bits != form.samples.bytes * Byte.SIZE_BITS) {
            unreadable("A picture has parts that don't fit")
        }
        for (component in 0 until form.components) form.store(picture, component, tile, out)
    }
    return out
}
