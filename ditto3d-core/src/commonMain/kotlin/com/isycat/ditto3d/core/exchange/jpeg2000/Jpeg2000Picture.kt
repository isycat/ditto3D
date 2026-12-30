package com.isycat.ditto3d.core.exchange.jpeg2000

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.count
import com.isycat.ditto3d.core.exchange.binary.take
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A decoded picture. [samples] has a list for each component, with the top row first and values from 0 to 2^[bits] - 1. */
internal class Jpeg2000Picture(val width: Int, val height: Int, val bits: Int, val samples: List<ShortArray>)

/**
 * Reads losslessly compressed JPEG 2000 pictures (ISO/IEC 15444-1), as programs keep their textures in: up to four components of up to
 * 16 bits in full size, the reversible transform, and packets in the order of layers or resolutions. Others are refused.
 */
internal suspend fun readJpeg2000(bytes: ByteArray, start: Int = 0, end: Int = bytes.size): Jpeg2000Picture {
    val (from, to) = findCodestream(ByteReader(bytes, start, end, bigEndian = true))
    val codestream = Codestream(ByteReader(bytes, from, to, bigEndian = true))
    codestream.read()
    return codestream.decode()
}

/** The picture itself is in one of the boxes of the file. It can also stand alone. */
private fun findCodestream(input: ByteReader): Pair<Int, Int> {
    val start = input.position
    if (input.u16() == MARKER_START) return start to input.end
    input.seek(start)
    val shortBox = 8L
    val longBox = 16L
    while (input.remaining >= shortBox) {
        val at = input.position
        var length = input.u32()
        val type = input.text(Int.SIZE_BYTES)
        val head = if (length == 1L) longBox else shortBox
        if (length == 1L) length = input.i64()
        if (length == 0L) length = (input.end - at).toLong()
        if (length < head || length > input.end - at) break
        if (type == "jp2c") return input.position to at + length.toInt()
        input.seek(at + length.toInt())
    }
    unreadable("This is not a JPEG 2000 picture")
}

private const val MARKER_START = 0xFF4F
private const val MARKER_SIZE = 0xFF51
private const val MARKER_CODING = 0xFF52
private const val MARKER_QUANTISATION = 0xFF5C
private const val MARKER_COMMENT = 0xFF64
private const val MARKER_PRECINCT_LENGTHS = 0xFF58
private const val MARKER_PACKET_LENGTHS = 0xFF57
private const val MARKER_TILE_LENGTHS = 0xFF55
private const val MARKER_TILE = 0xFF90
private const val MARKER_DATA = 0xFF93
private const val MARKER_END = 0xFFD9
private const val MAX_SIDE = 32_768
private const val MAX_AREA = 1L shl 28
private const val MAX_TILES = 65_535L
private const val MAX_COMPONENTS = 4
private const val MAX_LEVELS = 32
private const val MAX_BLOCK_BITS = 12
private const val PARALLEL_STORE_AREA = 65_536
private const val STORE_PARTS = 8

/** Right, bottom, left and top. */
private const val CORNER_NUMBERS = 4

/** The bands beside the smallest one come in threes. Colors do as well. */
private const val BANDS = 3
private const val COLORS = 3

private class Coding(
    val byResolution: Boolean,
    val layers: Int,
    val mixedColors: Boolean,
    val blockWidthBits: Int,
    val blockHeightBits: Int,
    /** How large the parts are that packets are made of, for each resolution, with the bits of the width in the low half. */
    val packetSizes: List<Int>,
) {
    /** How often the picture was halved. */
    val levels: Int get() = packetSizes.size - 1
}

private class Codestream(private val input: ByteReader) {
    private var image = Area(0, 0, 0, 0)
    private var firstTile = Area(0, 0, 0, 0)
    private var components = 0
    private var bits = 0
    private var coding: Coding? = null
    private var guardBits = 0
    private var exponents = IntArray(0)
    private val tiles = LinkedHashMap<Int, ArrayList<IntRange>>()

    private val tileColumns: Int get() = (image.right - firstTile.left + firstTile.width - 1) / firstTile.width
    private val tileRows: Int get() = (image.bottom - firstTile.top + firstTile.height - 1) / firstTile.height

    fun read() {
        if (input.u16() != MARKER_START) unreadable("This is not a JPEG 2000 picture")
        while (input.remaining >= Short.SIZE_BYTES) {
            val marker = input.u16()
            if (marker == MARKER_END) break
            val start = input.position
            val length = input.u16()
            if (length < Short.SIZE_BYTES) unreadable("The picture is damaged")
            val segment = ByteReader(input.bytes, input.position, input.position + length - Short.SIZE_BYTES, bigEndian = true)
            input.seek(start + length)
            when (marker) {
                MARKER_SIZE -> readSize(segment)
                MARKER_CODING -> coding = readCoding(segment)
                MARKER_QUANTISATION -> readQuantisation(segment)
                MARKER_TILE -> readTile(segment, start - Short.SIZE_BYTES)
                MARKER_COMMENT, MARKER_PRECINCT_LENGTHS, MARKER_PACKET_LENGTHS, MARKER_TILE_LENGTHS -> Unit
                else -> unreadable("The picture is stored in a way that can't be read")
            }
        }
    }

    private fun readSize(segment: ByteReader) {
        segment.skip(Short.SIZE_BYTES)
        val (right, bottom, left, top) = List(CORNER_NUMBERS) { readPlace(segment, MAX_SIDE) }
        // One large part is often written as if it went on far beyond the picture.
        val tileWidth = minOf(segment.u32(), 2L * MAX_SIDE).toInt()
        val tileHeight = minOf(segment.u32(), 2L * MAX_SIDE).toInt()
        val tileLeft = readPlace(segment, left)
        val tileTop = readPlace(segment, top)
        image = Area(left, top, right, bottom)
        firstTile = Area(tileLeft, tileTop, tileLeft + tileWidth, tileTop + tileHeight)
        if (image.isEmpty || firstTile.right <= left || firstTile.bottom <= top) unreadable("The picture has no size")
        val tileCount = tileColumns.toLong() * tileRows
        if (image.width.toLong() * image.height > MAX_AREA || tileCount > MAX_TILES) unreadable("The picture is too large")
        readComponents(segment)
    }

    private fun readPlace(segment: ByteReader, limit: Int): Int {
        val place = segment.u32()
        if (place > limit) unreadable("The picture is too large")
        return place.toInt()
    }

    private fun readComponents(segment: ByteReader) {
        components = segment.u16()
        if (components !in 1..MAX_COMPONENTS) unreadable("The picture has $components components")
        val depths = List(components) {
            val depth = segment.u8()
            if (segment.u8() != 1 || segment.u8() != 1) unreadable("The picture has components of different sizes")
            depth + 1
        }
        bits = depths.first()
        if (depths.any { it != bits } || bits > Short.SIZE_BITS) unreadable("The picture has an unknown depth")
    }

    private fun readCoding(segment: ByteReader): Coding {
        val ownPacketSizes = 0x01
        val sizeMask = 0x0F
        val largestPackets = 0xFF
        val style = segment.u8()
        val order = segment.u8()
        val layers = segment.u16()
        val mixed = segment.u8()
        val levels = segment.u8()
        val widthBits = (segment.u8() and sizeMask) + 2
        val heightBits = (segment.u8() and sizeMask) + 2
        val blockStyle = segment.u8()
        val reversible = segment.u8() == 1
        if (order > 1 || blockStyle != 0 || !reversible) unreadable("The picture is stored in a way that can't be read")
        if (levels > MAX_LEVELS || widthBits + heightBits > MAX_BLOCK_BITS) unreadable("The picture is damaged")
        return Coding(
            byResolution = order == 1,
            layers = layers,
            mixedColors = mixed != 0,
            blockWidthBits = widthBits,
            blockHeightBits = heightBits,
            packetSizes = List(levels + 1) { if (style and ownPacketSizes != 0) segment.u8() else largestPackets },
        )
    }

    private fun readQuantisation(segment: ByteReader) {
        val styleBits = 5
        val unusedBits = 3
        val style = segment.u8()
        guardBits = style shr styleBits
        if (style != guardBits shl styleBits) unreadable("The picture is stored in a way that can't be read")
        exponents = IntArray(segment.remaining) { segment.u8() shr unusedBits }
    }

    /** Notes where the packets of a tile are. They can be spread over several places. */
    private fun readTile(segment: ByteReader, start: Int) {
        val index = segment.u16()
        val length = segment.u32()
        val end = if (length == 0L) input.end else minOf(start + length, input.end.toLong()).toInt()
        while (true) {
            val marker = input.u16()
            if (marker == MARKER_DATA) break
            val meansNothing = marker == MARKER_COMMENT || marker == MARKER_PRECINCT_LENGTHS
            if (!meansNothing) unreadable("The picture is stored in a way that can't be read")
            input.skip(input.u16() - Short.SIZE_BYTES)
        }
        if (input.position > end) unreadable("The picture is damaged")
        tiles.getOrPut(index) { ArrayList() } += input.position until end
        input.seek(end)
    }

    suspend fun decode(): Jpeg2000Picture {
        val coding = coding ?: unreadable("The picture is damaged")
        if (image.isEmpty || exponents.size < BANDS * coding.levels + 1) unreadable("The picture is damaged")
        if (tiles.size < tileColumns * tileRows) unreadable("The picture is incomplete")
        val out = List(components) { ShortArray(image.width * image.height) }
        val tileJobs = ArrayList<Pair<Area, List<IntRange>>>(tiles.size)
        for ((index, parts) in tiles) {
            if (index >= tileColumns * tileRows) unreadable("The picture is damaged")
            val x = firstTile.left + index % tileColumns * firstTile.width
            val y = firstTile.top + index / tileColumns * firstTile.height
            val area = Area(
                left = maxOf(x, image.left),
                top = maxOf(y, image.top),
                right = minOf(x + firstTile.width, image.right),
                bottom = minOf(y + firstTile.height, image.bottom),
            )
            if (!area.isEmpty) tileJobs += area to parts
        }
        if (tileJobs.size <= 1) {
            tileJobs.firstOrNull()?.let { (area, parts) -> decodeTile(coding, area, parts, out) }
        } else {
            coroutineScope {
                tileJobs.map { (area, parts) -> async(Dispatchers.Default) { decodeTile(coding, area, parts, out) } }.awaitAll()
            }
        }
        return Jpeg2000Picture(image.width, image.height, bits, out)
    }

    private suspend fun decodeTile(coding: Coding, area: Area, parts: List<IntRange>, out: List<ShortArray>) {
        val tile = List(components) { TileComponent(coding, area) { band -> guardBits + exponents[band] - 1 } }
        val reader = if (parts.size == 1) {
            val part = parts[0]
            ByteReader(input.bytes, part.first, part.last + 1, bigEndian = true)
        } else {
            val packed = ByteArray(parts.sumOf { it.last + 1 - it.first })
            var size = 0
            for (part in parts) {
                input.bytes.copyInto(packed, size, part.first, part.last + 1)
                size += part.last + 1 - part.first
            }
            ByteReader(packed, bigEndian = true)
        }
        readPackets(coding, tile, reader)
        val decoded = if (components > 1) {
            coroutineScope { tile.map { comp -> async(Dispatchers.Default) { comp.decode() } }.awaitAll() }
        } else {
            listOf(tile[0].decode())
        }
        val mixed = if (coding.mixedColors && components >= COLORS) COLORS else 0
        if (mixed > 0) storeUnmixed(decoded, area, out)
        for (i in mixed until components) store(decoded[i], area, out[i])
    }

    private fun readPackets(coding: Coding, tile: List<TileComponent>, packets: ByteReader) {
        val addedScratch = ArrayList<CodeBlock>()
        if (coding.byResolution) {
            readPacketsByResolution(coding, tile, packets, addedScratch)
        } else {
            readPacketsByLayer(coding, tile, packets, addedScratch)
        }
    }

    private fun readPacketsByResolution(
        coding: Coding,
        tile: List<TileComponent>,
        packets: ByteReader,
        addedScratch: ArrayList<CodeBlock>,
    ) {
        for (resolution in 0..coding.levels) {
            for (layer in 0 until coding.layers) {
                if (!readResolutionPackets(tile, resolution, layer, packets, addedScratch)) return
            }
        }
    }

    private fun readPacketsByLayer(coding: Coding, tile: List<TileComponent>, packets: ByteReader, addedScratch: ArrayList<CodeBlock>) {
        for (layer in 0 until coding.layers) {
            for (resolution in 0..coding.levels) {
                if (!readResolutionPackets(tile, resolution, layer, packets, addedScratch)) return
            }
        }
    }

    private fun readResolutionPackets(
        tile: List<TileComponent>,
        resolution: Int,
        layer: Int,
        packets: ByteReader,
        addedScratch: ArrayList<CodeBlock>,
    ): Boolean {
        for (comp in tile) {
            for (packet in comp.packets[resolution]) {
                // A file may leave out the last packets, which only hold detail.
                if (packets.remaining == 0) return false
                packet.read(packets, layer, addedScratch)
            }
        }
        return true
    }

    private suspend fun store(samples: IntArray, area: Area, out: ShortArray) {
        val aw = area.width
        if (aw == image.width && area.left == image.left && area.top == image.top) {
            val total = aw * area.height
            if (total >= PARALLEL_STORE_AREA) {
                coroutineScope {
                    (0 until STORE_PARTS).map { part ->
                        val from = part * total / STORE_PARTS
                        val to = (part + 1) * total / STORE_PARTS
                        async(Dispatchers.Default) { storeFlatRange(samples, out, from, to) }
                    }.awaitAll()
                }
            } else {
                storeFlatRange(samples, out, 0, total)
            }
            return
        }
        val middle = 1 shl (bits - 1)
        val largest = (1 shl bits) - 1
        var dstRow = (area.top - image.top) * image.width + area.left - image.left
        var srcRow = 0
        repeat(area.height) {
            for (x in 0 until aw) out[dstRow + x] = (samples[srcRow + x] + middle).coerceIn(0, largest).toShort()
            dstRow += image.width
            srcRow += aw
        }
    }

    private fun storeFlatRange(samples: IntArray, out: ShortArray, from: Int, to: Int) {
        val middle = 1 shl (bits - 1)
        val largest = (1 shl bits) - 1
        for (i in from until to) out[i] = (samples[i] + middle).coerceIn(0, largest).toShort()
    }

    /** Takes red, green and blue out of a brightness and two differences, storing straight into the output planes. */
    private suspend fun storeUnmixed(decoded: List<IntArray>, area: Area, out: List<ShortArray>) {
        val aw = area.width
        if (aw == image.width && area.left == image.left && area.top == image.top) {
            val total = aw * area.height
            if (total >= PARALLEL_STORE_AREA) {
                coroutineScope {
                    (0 until STORE_PARTS).map { part ->
                        val from = part * total / STORE_PARTS
                        val to = (part + 1) * total / STORE_PARTS
                        async(Dispatchers.Default) { storeUnmixedRange(decoded, out, from, to) }
                    }.awaitAll()
                }
            } else {
                storeUnmixedRange(decoded, out, 0, total)
            }
            return
        }
        val first = decoded[0]
        val second = decoded[1]
        val third = decoded[2]
        val outR = out[0]
        val outG = out[1]
        val outB = out[2]
        val middle = 1 shl (bits - 1)
        val largest = (1 shl bits) - 1
        var dstRow = (area.top - image.top) * image.width + area.left - image.left
        var srcRow = 0
        repeat(area.height) {
            for (x in 0 until aw) {
                val src = srcRow + x
                val dst = dstRow + x
                val c1 = second[src]
                val c2 = third[src]
                val green = first[src] - ((c1 + c2) shr 2)
                outR[dst] = (c2 + green + middle).coerceIn(0, largest).toShort()
                outG[dst] = (green + middle).coerceIn(0, largest).toShort()
                outB[dst] = (c1 + green + middle).coerceIn(0, largest).toShort()
            }
            dstRow += image.width
            srcRow += aw
        }
    }

    private fun storeUnmixedRange(decoded: List<IntArray>, out: List<ShortArray>, from: Int, to: Int) {
        val first = decoded[0]
        val second = decoded[1]
        val third = decoded[2]
        val outR = out[0]
        val outG = out[1]
        val outB = out[2]
        val middle = 1 shl (bits - 1)
        val largest = (1 shl bits) - 1
        for (i in from until to) {
            val c1 = second[i]
            val c2 = third[i]
            val green = first[i] - ((c1 + c2) shr 2)
            outR[i] = (c2 + green + middle).coerceIn(0, largest).toShort()
            outG[i] = (green + middle).coerceIn(0, largest).toShort()
            outB[i] = (c1 + green + middle).coerceIn(0, largest).toShort()
        }
    }
}

/** One component of a tile, cut into resolutions, those into bands and those into blocks. [planesOf] knows the bit planes of each band. */
private class TileComponent(private val coding: Coding, private val area: Area, private val planesOf: (Int) -> Int) {
    private val blocks = ArrayList<CodeBlock>()

    /** The packets of each resolution, in the order in which every layer brings them. */
    val packets: List<List<Packet>> = List(coding.levels + 1) { packetsOf(it) }

    private fun packetsOf(resolution: Int): List<Packet> {
        val whole = area.shrunk(coding.levels - resolution)
        if (whole.isEmpty) return emptyList()
        val widthBits = coding.packetSizes[resolution] and 0xF
        val heightBits = coding.packetSizes[resolution] shr 4
        if (resolution > 0 && (widthBits == 0 || heightBits == 0)) unreadable("The picture is damaged")
        val out = ArrayList<Packet>()
        for (y in (whole.top shr heightBits)..((whole.bottom - 1) shr heightBits)) {
            for (x in (whole.left shr widthBits)..((whole.right - 1) shr widthBits)) {
                out += Packet(bandsOf(resolution).map { (band, number) -> packetBand(resolution, band, number, x, y) })
            }
        }
        return out
    }

    private fun bandsOf(resolution: Int): List<Pair<Band, Int>> =
        if (resolution == 0) listOf(Band.Low to 0) else Band.entries.drop(1).map { it to BANDS * (resolution - 1) + it.ordinal }

    private fun packetBand(resolution: Int, band: Band, number: Int, column: Int, row: Int): PacketBand {
        val halved = if (resolution == 0) 0 else 1
        val whole = area.shrunk(if (resolution == 0) coding.levels else coding.levels - resolution + 1, band)
        val widthBits = (coding.packetSizes[resolution] and 0xF) - halved
        val heightBits = (coding.packetSizes[resolution] shr 4) - halved
        val part = Area(
            left = maxOf(whole.left, column shl widthBits),
            top = maxOf(whole.top, row shl heightBits),
            right = minOf(whole.right, (column + 1) shl widthBits),
            bottom = minOf(whole.bottom, (row + 1) shl heightBits),
        )
        if (part.isEmpty) return PacketBand(0, emptyList())
        val blockWidthBits = minOf(coding.blockWidthBits, widthBits)
        val blockHeightBits = minOf(coding.blockHeightBits, heightBits)
        // The bands of a resolution lie beside and below the resolution before it.
        val before = area.shrunk(coding.levels - resolution + 1)
        val shiftX = band.xOdd * before.width - whole.left
        val shiftY = band.yOdd * before.height - whole.top
        val columns = (part.left shr blockWidthBits)..((part.right - 1) shr blockWidthBits)
        val made = ArrayList<CodeBlock>()
        for (y in (part.top shr blockHeightBits)..((part.bottom - 1) shr blockHeightBits)) {
            for (x in columns) {
                val left = maxOf(part.left, x shl blockWidthBits)
                val top = maxOf(part.top, y shl blockHeightBits)
                val width = minOf(part.right, (x + 1) shl blockWidthBits) - left
                val height = minOf(part.bottom, (y + 1) shl blockHeightBits) - top
                made += CodeBlock(band, left + shiftX, top + shiftY, width, height, planesOf(number))
            }
        }
        blocks += made
        return PacketBand(columns.count(), made)
    }

    suspend fun decode(): IntArray {
        val out = IntArray(area.width * area.height)
        val used = blocks.filter { it.passes > 0 }
        val parts = minOf(PARTS, used.size)
        if (parts > 0) {
            coroutineScope {
                // Strided assignment balances heavy low-resolution and detail blocks across all workers.
                (0 until parts).map { part ->
                    async(Dispatchers.Default) {
                        val decoder = BlockDecoder()
                        var idx = part
                        while (idx < used.size) {
                            decodeBlock(decoder, used[idx], out)
                            idx += parts
                        }
                    }
                }.awaitAll()
            }
        }
        val wavelet = Wavelet(out, area.width)
        for (resolution in 1..coding.levels) wavelet.joinParallel(area.shrunk(coding.levels - resolution))
        return out
    }

    private fun decodeBlock(decoder: BlockDecoder, block: CodeBlock, out: IntArray) {
        val topPlane = block.planes - block.emptyPlanes - 1
        if (topPlane >= Int.SIZE_BITS - 1) unreadable("The picture is damaged")
        decoder.prepare(block.width, block.height, block.band)
        decoder.decodePlanes(block.data, block.size, block.passes, topPlane, block.offset)
        decoder.writeTo(out, area.width, block.x, block.y)
    }

    private companion object {
        const val PARTS = 16
    }
}
