package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.take
import com.isycat.ditto3d.core.exchange.binary.unreadable

private const val PREFIX_SIZE = 6
private const val CHECKSUM_SIZE = 4

/** How many bytes a number up to [limit] takes in the newer structures. */
private fun bytesFor(limit: Long): Int = (Long.SIZE_BITS - 1 - maxOf(limit, 1L).countLeadingZeroBits()) / Byte.SIZE_BITS + 1

/** Gives every record of the newer kind of search tree at [address] to [visit]. */
internal suspend fun forEachTreeRecord(source: Hdf5Source, address: Long, visit: suspend (ByteReader) -> Unit) {
    val fixedSize = 18
    val header = source.structure(address, fixedSize + source.addressSize + source.lengthSize)
    header.expectSignature("BTHD")
    header.skip(2)
    val nodeSize = header.u32()
    val recordSize = header.u16()
    val depth = header.u16()
    header.skip(2)
    val root = source.address(header)
    val rootRecords = header.u16()
    val largestNode = 16L * 1024 * 1024
    if (nodeSize > largestNode || recordSize == 0 || depth > MAX_TREE_DEPTH) unreadable("A search tree in the file is damaged")
    if (root == NO_ADDRESS) return
    RecordTree(source, nodeSize.toInt(), recordSize, depth).visit(root, rootRecords, depth, visit)
}

private class RecordTree(private val source: Hdf5Source, private val nodeSize: Int, private val recordSize: Int, depth: Int) {
    private val leafRecords = maxOf(0, (nodeSize - PREFIX_SIZE - CHECKSUM_SIZE) / recordSize)
    private val countSize = bytesFor(leafRecords.toLong())
    private var visited = 0

    /** How many bytes the number of all records below a child takes, for a child of each level. A leaf's has none. */
    private val totalSizes = IntArray(depth + 1)

    init {
        var below = leafRecords.toLong()
        for (level in 1..depth) {
            val pointer = source.addressSize + countSize + totalSizes[level - 1]
            val records = maxOf(0, (nodeSize - PREFIX_SIZE - CHECKSUM_SIZE - pointer) / (recordSize + pointer))
            below = minOf((records + 1) * below + records, Int.MAX_VALUE.toLong() * Int.MAX_VALUE)
            totalSizes[level] = bytesFor(below)
        }
    }

    suspend fun visit(address: Long, records: Int, level: Int, visit: suspend (ByteReader) -> Unit) {
        val node = source.structure(address, nodeSize)
        node.expectSignature(if (level == 0) "BTLF" else "BTIN")
        node.skip(2)
        repeat(records) {
            if (++visited > MAX_ENTRIES) unreadable("A search tree in the file is endless")
            visit(ByteReader(node.take(recordSize)))
        }
        if (level == 0) return
        repeat(records + 1) {
            val child = source.address(node)
            val childRecords = node.number(countSize).toInt()
            node.skip(totalSizes[level - 1])
            if (++visited > MAX_ENTRIES) unreadable("A search tree in the file is endless")
            visit(child, childRecords, level - 1, visit)
        }
    }
}

/**
 * A heap of small objects. Its blocks form rows of [width]: the first two rows have blocks of the starting size, and from then on each row
 * doubles it. Rows with blocks too large to be filled directly have a smaller table of the same kind in every place.
 */
internal class FractalHeap private constructor(
    private val source: Hdf5Source,
    private val shape: Shape,
    private val root: Long,
    private val rootRows: Int,
) {
    private class Shape(val offsetSize: Int, val lengthSize: Int, val width: Int, val startSize: Long, val largestDirect: Long) {
        fun blockSize(row: Int): Long = if (row == 0) startSize else startSize shl minOf(row - 1, MAX_ROWS)
    }

    /** Reads the object that the id at the reader's position names. */
    suspend fun read(id: ByteReader): ByteReader {
        val kindMask = 0x30
        if (id.u8() and kindMask != 0) unreadable("A name in the file is stored in a way that can't be read")
        val offset = id.number(shape.offsetSize)
        val length = id.number(shape.lengthSize)
        if (length > MAX_OBJECT) unreadable("A name in the file is too long")
        return find(root, rootRows, offset, length.toInt(), MAX_TREE_DEPTH)
    }

    private suspend fun find(block: Long, rows: Int, offset: Long, length: Int, depthLeft: Int): ByteReader {
        if (block == NO_ADDRESS || depthLeft <= 0) unreadable("A name in the file can't be found")
        if (rows == 0) return source.structure(block + offset, length)
        var left = offset
        var position = blockPrefix()
        for (row in 0 until rows) {
            val size = shape.blockSize(row)
            val column = left / size
            if (column < shape.width) {
                val entry = source.structure(block + position + column * source.addressSize, source.addressSize)
                return find(source.address(entry), rowsBelow(size), left % size, length, depthLeft - 1)
            }
            left -= size * shape.width
            position += shape.width * source.addressSize
        }
        unreadable("A name in the file can't be found")
    }

    private fun blockPrefix(): Int {
        val signatureAndVersion = 5
        return signatureAndVersion + source.addressSize + shape.offsetSize
    }

    /** The rows of the table that fills a block of [size] bytes, or 0 where the block holds the objects themselves. */
    private fun rowsBelow(size: Long): Int {
        if (size <= shape.largestDirect) return 0
        var rows = 0
        var held = 0L
        while (held < size && rows < MAX_ROWS) held += shape.blockSize(rows++) * shape.width
        return rows
    }

    companion object {
        private const val MAX_ROWS = 40
        private const val MAX_OBJECT = 1_048_576L

        suspend fun open(source: Hdf5Source, address: Long): FractalHeap {
            val idFlagsAndSizes = 14
            val lengthsBeforeTable = 10
            val addressesBeforeTable = 2
            val beforeTable = idFlagsAndSizes + lengthsBeforeTable * source.lengthSize + addressesBeforeTable * source.addressSize
            val tableSize = 8 + 2 * source.lengthSize + source.addressSize
            val header = source.structure(address, beforeTable + tableSize)
            header.expectSignature("FRHP")
            header.skip(1 + Short.SIZE_BYTES)
            if (header.u16() != 0) unreadable("The names in the file are compressed, which can't be read")
            header.skip(1)
            val largestObject = header.u32()
            header.seek(beforeTable)
            val width = header.u16()
            val startSize = source.length(header)
            val largestDirect = source.length(header)
            val offsetBits = header.u16()
            header.skip(Short.SIZE_BYTES)
            val root = source.address(header)
            val rows = header.u16()
            val largestStart = 1L shl 30
            val soundTable = width > 0 && startSize in 1..largestStart
            if (!soundTable || offsetBits > Long.SIZE_BITS || rows > MAX_ROWS) unreadable("The names in the file are damaged")
            val shape = Shape(
                offsetSize = (offsetBits + Byte.SIZE_BITS - 1) / Byte.SIZE_BITS,
                lengthSize = minOf(bytesFor(largestDirect), bytesFor(largestObject)),
                width = width,
                startSize = startSize,
                largestDirect = largestDirect,
            )
            return FractalHeap(source, shape, root, rows)
        }
    }
}
