package com.isycat.ditto3d.viewport

/**
 * Counts how often triangles use each edge, whichever way round. The ones used once are the outline.
 *
 * It has a table of its own because the two ends of an edge usually have numbers close to each other. Kotlin/Native's
 * HashMap hashes a Long to the same few values for all of those, and then took minutes for 100,000 triangles.
 */
internal class EdgeTally {
    private var edges = LongArray(LEAST_ROOM) { NONE }
    private var once = BooleanArray(LEAST_ROOM)
    private var count = 0

    fun add(a: Int, b: Int, c: Int) {
        use(a, b)
        use(b, c)
        use(c, a)
    }

    inline fun forEachOnce(action: (Int, Int) -> Unit) {
        for (at in edges.indices) if (once[at]) action((edges[at] ushr Int.SIZE_BITS).toInt(), edges[at].toInt())
    }

    private fun use(a: Int, b: Int) {
        val edge = (minOf(a, b).toLong() shl Int.SIZE_BITS) or maxOf(a, b).toLong()
        val at = placeOf(edge)
        if (edges[at] == edge) {
            once[at] = false
            return
        }
        edges[at] = edge
        once[at] = true
        if (++count * 2 > edges.size) grow()
    }

    /** Where [edge] is, or else the free place where it belongs. */
    private fun placeOf(edge: Long): Int {
        val last = edges.size - 1
        var at = (edge * MIX ushr Int.SIZE_BITS).toInt() and last
        while (edges[at] != edge && edges[at] != NONE) at = (at + 1) and last
        return at
    }

    private fun grow() {
        val oldEdges = edges
        val oldOnce = once
        edges = LongArray(oldEdges.size * 2) { NONE }
        once = BooleanArray(edges.size)
        for (from in oldEdges.indices) {
            if (oldEdges[from] == NONE) continue
            val at = placeOf(oldEdges[from])
            edges[at] = oldEdges[from]
            once[at] = oldOnce[from]
        }
    }

    private companion object {
        /** A power of two, as every size of the table. */
        const val LEAST_ROOM = 64
        const val NONE = -1L

        /** 2 to the power of 64 divided by the golden ratio, which spreads neighbouring numbers far apart. */
        const val MIX = -0x61c8864680b583ebL
    }
}
