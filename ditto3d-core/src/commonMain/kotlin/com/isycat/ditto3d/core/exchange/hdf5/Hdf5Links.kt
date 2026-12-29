package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.take
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** More entries than any project has in one group. It bounds the work that a damaged file can cause. */
internal const val MAX_ENTRIES = 1_000_000

/** The most levels that any of the search trees may have. */
internal const val MAX_TREE_DEPTH = 32

/** The entries of a group by name, with the addresses of their descriptions, or null if [messages] don't describe a group. */
internal suspend fun readLinks(source: Hdf5Source, messages: List<Hdf5Message>): Map<String, Long>? {
    val table = messages.firstOrNull { it.type == Hdf5Message.SYMBOL_TABLE }
    val info = messages.firstOrNull { it.type == Hdf5Message.LINK_INFO }
    if (table == null && info == null) return null
    val links = LinkedHashMap<String, Long>()
    if (table != null) SymbolTableLinks(source, links).read(table.reader())
    for (message in messages) {
        if (message.type == Hdf5Message.LINK) readLink(source, message.reader(), links)
    }
    if (info != null) readDenseLinks(source, info.reader(), links)
    return links
}

/** Only links to an entry in the same file count. Others are left out, as if they led nowhere. */
private fun readLink(source: Hdf5Source, reader: ByteReader, into: MutableMap<String, Long>) {
    val typeFlag = 0x08
    val orderFlag = 0x04
    val charsetFlag = 0x10
    val lengthMask = 0x03
    if (reader.u8() != 1) unreadable("The file has a link of an unknown version")
    val flags = reader.u8()
    val type = if (flags and typeFlag != 0) reader.u8() else 0
    if (flags and orderFlag != 0) reader.skip(Long.SIZE_BYTES)
    if (flags and charsetFlag != 0) reader.skip(1)
    val length = reader.number(1 shl (flags and lengthMask))
    reader.requireRoom(length, 1)
    val name = reader.text(length.toInt())
    if (type == 0) into[name] = source.address(reader)
}

/** The links of a large group, which stand in a heap that a search tree refers to. */
private suspend fun readDenseLinks(source: Hdf5Source, info: ByteReader, into: MutableMap<String, Long>) {
    val orderFlag = 0x01
    info.skip(1)
    if (info.u8() and orderFlag != 0) info.skip(Long.SIZE_BYTES)
    val heapAddress = source.address(info)
    val treeAddress = source.address(info)
    if (heapAddress == NO_ADDRESS || treeAddress == NO_ADDRESS) return
    val heap = FractalHeap.open(source, heapAddress)
    val hashSize = 4
    forEachTreeRecord(source, treeAddress) { record ->
        record.skip(hashSize)
        readLink(source, heap.read(record), into)
    }
}

/** The links of a group in the older form: a search tree over tables of entries, whose names are in a heap. */
private class SymbolTableLinks(private val source: Hdf5Source, private val into: MutableMap<String, Long>) {
    private var names = ByteReader(ByteArray(0))

    suspend fun read(message: ByteReader) {
        val tree = source.address(message)
        names = readNames(source.address(message))
        if (tree != NO_ADDRESS) readNode(SearchTree(source, type = 0, keySize = source.lengthSize), tree)
    }

    private suspend fun readNames(address: Long): ByteReader {
        val signatureVersionReserved = 8
        val header = source.structure(address, signatureVersionReserved + 2 * source.lengthSize + source.addressSize)
        header.expectSignature("HEAP")
        header.seek(signatureVersionReserved)
        val length = source.length(header)
        header.skip(source.lengthSize)
        val data = source.address(header)
        if (length > MAX_NAMES) unreadable("The names of a group are too long")
        return source.structure(data, length.toInt())
    }

    private suspend fun readNode(tree: SearchTree, address: Long, depth: Int = 0) {
        if (depth > MAX_TREE_DEPTH) unreadable("A search tree in the file is endless")
        val node = tree.node(address)
        for (child in node.children) {
            if (node.level > 0) readNode(tree, child, depth + 1) else readTable(child)
        }
    }

    private suspend fun readTable(address: Long) {
        val prefixSize = 8
        val versionAndReserved = 2
        val cacheAndScratch = 24
        val entrySize = 2 * source.addressSize + cacheAndScratch
        val prefix = source.structure(address, prefixSize)
        prefix.expectSignature("SNOD")
        prefix.skip(versionAndReserved)
        val count = prefix.u16()
        val entries = source.structure(address + prefixSize, count * entrySize)
        repeat(count) {
            val name = nameAt(source.address(entries))
            val target = source.address(entries)
            val cacheType = entries.u32()
            entries.skip(cacheAndScratch - Int.SIZE_BYTES)
            if (into.size >= MAX_ENTRIES) unreadable("A group has too many entries")
            if (cacheType != SOFT_LINK) into[name] = target
        }
    }

    private fun nameAt(offset: Long): String {
        if (offset < 0 || offset >= names.end) unreadable("An entry has no name")
        val start = offset.toInt()
        var end = start
        while (end < names.end && names.bytes[end] != 0.toByte()) end++
        return names.bytes.decodeToString(start, end)
    }

    private companion object {
        const val SOFT_LINK = 2L
        const val MAX_NAMES = 64L * 1024 * 1024
    }
}

internal class SearchTreeNode(val level: Int, val keys: List<ByteReader>, val children: List<Long>)

/** Reads the nodes of one search tree of the older kind. No node is read twice, so a damaged tree with a circle comes to an end. */
internal class SearchTree(private val source: Hdf5Source, private val type: Int, private val keySize: Int) {
    private val seen = HashSet<Long>()

    /** A node has a key, a child, a key, and so on, with one key more than there are children. */
    suspend fun node(address: Long): SearchTreeNode {
        if (!seen.add(address)) unreadable("A search tree in the file is endless")
        val fixedSize = 8
        val prefixSize = fixedSize + 2 * source.addressSize
        val prefix = source.structure(address, prefixSize)
        prefix.expectSignature("TREE")
        if (prefix.u8() != type) unreadable("A search tree in the file is of the wrong kind")
        val level = prefix.u8()
        if (level > MAX_TREE_DEPTH) unreadable("A search tree in the file is damaged")
        val count = prefix.u16()
        val body = source.structure(address + prefixSize, count * (keySize + source.addressSize))
        val keys = ArrayList<ByteReader>(count)
        val children = ArrayList<Long>(count)
        repeat(count) {
            keys += ByteReader(body.take(keySize))
            children += source.address(body)
        }
        return SearchTreeNode(level, keys, children)
    }
}
