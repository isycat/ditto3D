package com.isycat.ditto3d.core.exchange.jpeg2000

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** Reads single bits. After a byte of ones the next one has only seven bits, so that no marker can come up by chance. */
internal class HeaderBits(private val input: ByteReader) {
    private var current = 0
    private var left = 0

    fun bit(): Int {
        if (left == 0) {
            left = if (current == FULL_BYTE) Byte.SIZE_BITS - 1 else Byte.SIZE_BITS
            current = input.u8()
        }
        left--
        return (current shr left) and 1
    }

    fun bits(count: Int): Int {
        var value = 0
        repeat(count) { value = (value shl 1) or bit() }
        return value
    }

    /** Leaves out the rest of the last byte. */
    fun finish() {
        if (current == FULL_BYTE) input.skip(1)
    }

    private companion object {
        const val FULL_BYTE = 0xFF
    }
}

/** A pyramid of numbers in which each is at most as large as the four that it stands for (ISO/IEC 15444-1, B.10.2). */
internal class TagTree(width: Int, height: Int) {
    private class Level(val width: Int, height: Int) {
        val lowest = IntArray(width * height)
        val known = BooleanArray(width * height)
    }

    private val levels = ArrayList<Level>()

    init {
        var w = width
        var h = height
        levels += Level(w, h)
        while (w * h > 1) {
            w = (w + 1) / 2
            h = (h + 1) / 2
            levels += Level(w, h)
        }
    }

    /** Reads on until it is clear whether the number at [x] and [y] is below [limit]. */
    fun isBelow(bits: HeaderBits, x: Int, y: Int, limit: Int): Boolean {
        var low = 0
        for (i in levels.indices.reversed()) {
            val level = levels[i]
            val at = (y shr i) * level.width + (x shr i)
            low = maxOf(low, level.lowest[at])
            while (low < limit && !level.known[at]) {
                if (bits.bit() != 0) level.known[at] = true else low++
            }
            level.lowest[at] = low
        }
        return low < limit && levels[0].known[y * levels[0].width + x]
    }

    fun value(bits: HeaderBits, x: Int, y: Int, largest: Int): Int {
        var limit = 1
        while (!isBelow(bits, x, y, limit)) {
            if (++limit > largest + 1) unreadable("The picture is damaged")
        }
        return limit - 1
    }
}

/** One block of coefficients, whose passes arrive in pieces. It lies at [x] and [y] in the coefficients of its component. */
internal class CodeBlock(val band: Band, val x: Int, val y: Int, val width: Int, val height: Int, val planes: Int) {
    var passes = 0
    var emptyPlanes = 0
    var data = ByteArray(0)
    var offset = 0
    var size = 0
    private var owned = false
    private var lengthBits = INITIAL_LENGTH_BITS
    private var announced = 0

    /** Reads how many passes the packet adds, and how many bytes they have. */
    fun readAddition(bits: HeaderBits) {
        val added = passCount(bits)
        while (bits.bit() != 0) if (++lengthBits > MAX_LENGTH_BITS) unreadable("The picture is damaged")
        val more = Int.SIZE_BITS - 1 - added.countLeadingZeroBits()
        announced = bits.bits(minOf(lengthBits + more, Int.SIZE_BITS - 1))
        passes += added
    }

    fun readData(input: ByteReader) {
        val added = announced
        val from = input.skip(added)
        announced = 0
        if (added == 0) return
        if (size == 0) {
            data = input.bytes
            offset = from
            size = added
            owned = false
            return
        }
        val needed = size + added
        if (!owned) {
            val copy = ByteArray(maxOf(needed, minOf(size * 2, MAX_GROWTH)))
            data.copyInto(copy, 0, offset, offset + size)
            data = copy
            offset = 0
            owned = true
        } else if (needed > data.size) {
            data = data.copyOf(maxOf(needed, minOf(data.size * 2, MAX_GROWTH)))
        }
        input.bytes.copyInto(data, size, from, from + added)
        size = needed
    }

    private fun passCount(bits: HeaderBits): Int {
        if (bits.bit() == 0) return 1
        if (bits.bit() == 0) return 2
        val two = bits.bits(PASS_BITS_2)
        if (two != PASS_MASK_2) return PASS_BASE_2 + two
        val five = bits.bits(PASS_BITS_5)
        if (five != PASS_MASK_5) return PASS_BASE_5 + five
        return PASS_BASE_7 + bits.bits(PASS_BITS_7)
    }

    private companion object {
        const val INITIAL_LENGTH_BITS = 3
        const val MAX_LENGTH_BITS = 32
        const val MAX_GROWTH = 1 shl 24
        const val PASS_BITS_2 = 2
        const val PASS_MASK_2 = (1 shl PASS_BITS_2) - 1
        const val PASS_BASE_2 = 3
        const val PASS_BITS_5 = 5
        const val PASS_MASK_5 = (1 shl PASS_BITS_5) - 1
        const val PASS_BASE_5 = 6
        const val PASS_BITS_7 = 7
        const val PASS_BASE_7 = 37
    }
}

/** The blocks of one band that arrive in the same packets. */
internal class PacketBand(val columns: Int, val blocks: List<CodeBlock>) {
    private val included = TagTree(maxOf(columns, 1), maxOf(blocks.size / maxOf(columns, 1), 1))
    private val emptyPlanes = TagTree(maxOf(columns, 1), maxOf(blocks.size / maxOf(columns, 1), 1))

    /** Gives the blocks that the packet of [layer] adds to. */
    fun readHeader(bits: HeaderBits, layer: Int, into: MutableList<CodeBlock>) {
        var x = 0
        var y = 0
        for (i in blocks.indices) {
            val block = blocks[i]
            val first = block.passes == 0
            val here = if (first) included.isBelow(bits, x, y, layer + 1) else bits.bit() != 0
            if (here) {
                if (first) block.emptyPlanes = emptyPlanes.value(bits, x, y, block.planes)
                block.readAddition(bits)
                into += block
            }
            if (++x == columns) {
                x = 0
                y++
            }
        }
    }
}

internal class Packet(private val bands: List<PacketBand>) {
    fun read(input: ByteReader, layer: Int, added: ArrayList<CodeBlock> = ArrayList()) {
        skipMarker(input, MARKER_START, MARKER_START_SIZE)
        val bits = HeaderBits(input)
        added.clear()
        if (bits.bit() != 0) bands.forEach { it.readHeader(bits, layer, added) }
        bits.finish()
        skipMarker(input, MARKER_END, Short.SIZE_BYTES)
        added.forEach { it.readData(input) }
    }

    /** The markers are optional, and packed data never begins like one. */
    private fun skipMarker(input: ByteReader, marker: Int, size: Int) {
        if (input.remaining < Short.SIZE_BYTES) return
        val at = input.position
        val found = input.u16() == marker
        input.seek(at)
        if (found) input.skip(size)
    }

    private companion object {
        const val MARKER_START = 0xFF91
        const val MARKER_START_SIZE = 6
        const val MARKER_END = 0xFF92
    }
}
