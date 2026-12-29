package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.exchange.binary.unreadable

private const val DIMENSIONS = 2
private const val SIZE_AND_MASK = 8

/** Reads where the chunks of a one-dimensional dataset begin, by their number. Those with [NO_ADDRESS] hold zeros. */
internal suspend fun readChunkPlaces(source: Hdf5Source, tree: Long, chunkSize: Long, count: Int): LongArray {
    val places = LongArray(count) { NO_ADDRESS }
    if (tree == NO_ADDRESS || count == 0) return places
    val nodes = SearchTree(source, type = 1, keySize = SIZE_AND_MASK + DIMENSIONS * Long.SIZE_BYTES)
    readChunkNode(nodes, tree, chunkSize, places, depth = 0)
    return places
}

private suspend fun readChunkNode(tree: SearchTree, address: Long, chunkSize: Long, into: LongArray, depth: Int) {
    if (depth > MAX_TREE_DEPTH) unreadable("A search tree in the file is endless")
    val node = tree.node(address)
    node.children.forEachIndexed { i, child ->
        if (node.level > 0) {
            readChunkNode(tree, child, chunkSize, into, depth + 1)
        } else {
            val key = node.keys[i]
            key.skip(SIZE_AND_MASK)
            val chunk = key.i64() / chunkSize
            // Chunks behind the end are left from a time when the dataset was longer.
            if (chunk in into.indices) into[chunk.toInt()] = child
        }
    }
}
