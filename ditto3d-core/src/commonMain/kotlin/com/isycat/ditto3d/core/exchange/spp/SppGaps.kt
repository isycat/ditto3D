package com.isycat.ditto3d.core.exchange.spp

/**
 * What the pixels between the UV islands show. An island has the pixels with their middle on a triangle, which are [covered], and one more
 * all around. Every other pixel is a copy of the nearest one of those.
 */
internal class SppGaps(private val width: Int, private val height: Int, private val covered: BooleanArray, painted: BooleanArray) {
    /** For each pixel the one that it shows. Pixels that are [painted] themselves show that, as far as they belong to an island. */
    val sources: IntArray

    init {
        val island = BooleanArray(covered.size) { isBeside(it) }
        val nearest = if (island.any { it }) nearestIn(island) else IntArray(covered.size) { it }
        val shown = nearestAround(island, painted)
        sources = IntArray(covered.size) { shown[nearest[it]] }
    }

    /**
     * How far one can go from each pixel, up to 127 pixels across and down, without getting to one that shows another or over the edge of
     * the texture. Those that show another have 0.
     */
    val clear: ByteArray by lazy {
        val free = ByteArray(sources.size) { if (sources[it] == it) Byte.MAX_VALUE else 0 }
        for (y in 0 until height) {
            val rowOff = y * width
            val isEdgeRow = y == 0
            for (x in 0 until width) {
                val pixel = rowOff + x
                if (free[pixel] == 0.toByte()) continue
                val least = if (isEdgeRow || x == 0 || x == width - 1) {
                    0
                } else {
                    val above = pixel - width
                    minOf(free[above - 1], free[above], minOf(free[above + 1], free[pixel - 1])).toInt()
                }
                free[pixel] = minOf(free[pixel].toInt(), least + 1).toByte()
            }
        }
        for (y in height - 1 downTo 0) {
            val rowOff = y * width
            val isEdgeRow = y == height - 1
            for (x in width - 1 downTo 0) {
                val pixel = rowOff + x
                if (free[pixel] == 0.toByte()) continue
                val least = if (isEdgeRow || x == 0 || x == width - 1) {
                    0
                } else {
                    val below = pixel + width
                    minOf(free[below - 1], free[below], minOf(free[below + 1], free[pixel + 1])).toInt()
                }
                free[pixel] = minOf(free[pixel].toInt(), least + 1).toByte()
            }
        }
        free
    }

    private fun isBeside(pixel: Int): Boolean = covered[pixel] || anyAround(pixel) { covered[it] } != null

    private inline fun anyAround(pixel: Int, isWanted: (Int) -> Boolean): Int? {
        val x = pixel % width
        val y = pixel / width
        for (row in maxOf(y - 1, 0)..minOf(y + 1, height - 1)) {
            for (column in maxOf(x - 1, 0)..minOf(x + 1, width - 1)) {
                if (isWanted(row * width + column)) return row * width + column
            }
        }
        return null
    }

    /** The outermost pixels of an island that no triangle touches show one beside them. */
    private fun nearestAround(island: BooleanArray, painted: BooleanArray) = IntArray(island.size) { pixel ->
        if (!island[pixel] || painted[pixel]) pixel else anyAround(pixel) { covered[it] } ?: pixel
    }

    /** The nearest pixel of [island] for each one, after Meijster. Of two that are as near, the upper or the right one counts. */
    private fun nearestIn(island: BooleanArray): IntArray {
        val rows = rowsAboveOrBelow(island)
        val nearest = IntArray(island.size)
        val columns = IntArray(width)
        val starts = IntArray(width)
        for (y in 0 until height) {
            fun away(column: Int): Long = (rows[y * width + column] - y).toLong()

            fun distance(x: Int, column: Int): Long = (x - column).toLong() * (x - column) + away(column) * away(column)
            var last = -1
            for (column in 0 until width) {
                if (rows[y * width + column] == NONE) continue
                while (last >= 0 && distance(starts[last], columns[last]) >= distance(starts[last], column)) last--
                val start = if (last < 0) {
                    0L
                } else {
                    val before = columns[last]
                    val squares =
                        column.toLong() * column - before.toLong() * before + away(column) * away(column) - away(before) * away(before)
                    -(-squares).floorDiv(2L * (column - before))
                }
                if (start < width) {
                    last++
                    columns[last] = column
                    starts[last] = start.toInt()
                }
            }
            for (x in width - 1 downTo 0) {
                while (starts[last] > x) last--
                nearest[y * width + x] = rows[y * width + columns[last]] * width + columns[last]
            }
        }
        return nearest
    }

    /** For each pixel the row of the nearest one of [island] in its column. */
    private fun rowsAboveOrBelow(island: BooleanArray): IntArray {
        val rows = IntArray(island.size)
        for (x in 0 until width) rows[x] = if (island[x]) 0 else NONE
        for (y in 1 until height) {
            val rowOff = y * width
            val prevOff = rowOff - width
            for (x in 0 until width) {
                val p = rowOff + x
                rows[p] = if (island[p]) y else rows[prevOff + x]
            }
        }
        for (y in height - 2 downTo 0) {
            val rowOff = y * width
            val nextOff = rowOff + width
            for (x in 0 until width) {
                val p = rowOff + x
                val below = rows[nextOff + x]
                // What was found above stays unless this one is nearer.
                val above = if (rows[p] == NONE) Int.MAX_VALUE else y - rows[p]
                if (below > y && below - y < above) rows[p] = below
            }
        }
        return rows
    }

    private companion object {
        const val NONE = -1
    }
}
