package com.isycat.ditto3d.viewport

private const val EDGE_FLOATS = 4
private const val CORNER_FLOATS = 2
private const val HALF_KEY_BITS = 32
private const val HASH_FACTOR = -7046029254386353131L
private const val HASH_SHIFT = 33
private const val SMALLEST_TABLE = 16

/** How many islands the layout has: groups of edges that touch in the flat view. */
fun UvOverlaySnapshot.islandCount(): Int {
    val edges = minOf(edgeCount, edgePairs.size / EDGE_FLOATS)
    val corners = CornerNumbers(edges * 2)
    val parents = IntArray(edges * 2) { it }
    fun root(of: Int): Int {
        var at = of
        while (parents[at] != at) {
            parents[at] = parents[parents[at]]
            at = parents[at]
        }
        return at
    }
    var islands = 0
    for (edge in 0 until edges) {
        val before = corners.count
        val from = root(corners.of(edgePairs, edge * EDGE_FLOATS))
        val to = root(corners.of(edgePairs, edge * EDGE_FLOATS + CORNER_FLOATS))
        islands += corners.count - before
        if (from != to) {
            parents[from] = to
            islands--
        }
    }
    return islands
}

/** Numbers places in the order they come up, without an object for each, as dense meshes have millions. */
private class CornerNumbers(most: Int) {
    var count = 0
        private set
    private val size = generateSequence(SMALLEST_TABLE) { it * 2 }.first { it >= most * 2 }
    private val keys = LongArray(size)
    private val numbers = IntArray(size) { -1 }

    fun of(pairs: FloatArray, at: Int): Int {
        // Adding zero makes one of the two zeros that a float has.
        val u = (pairs[at] + 0f).toRawBits().toLong()
        val v = (pairs[at + 1] + 0f).toRawBits().toLong() and 0xFFFFFFFFL
        val key = (u shl HALF_KEY_BITS) or v
        val hash = key * HASH_FACTOR
        var slot = (hash xor (hash ushr HASH_SHIFT)).toInt() and (size - 1)
        while (numbers[slot] >= 0 && keys[slot] != key) slot = (slot + 1) and (size - 1)
        if (numbers[slot] < 0) {
            keys[slot] = key
            numbers[slot] = count++
        }
        return numbers[slot]
    }
}
