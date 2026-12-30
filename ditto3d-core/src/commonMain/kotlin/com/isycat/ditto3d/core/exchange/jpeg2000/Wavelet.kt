package com.isycat.ditto3d.core.exchange.jpeg2000

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Part of the grid that a picture lies on, without the last column and row. */
internal class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = maxOf(0, right - left)
    val height: Int get() = maxOf(0, bottom - top)
    val isEmpty: Boolean get() = width == 0 || height == 0

    /** The same part at half the size, [levels] times over. For the coefficients of a [band], those that lie on odd places of it. */
    fun shrunk(levels: Int, band: Band = Band.Low): Area = Area(
        left = shrink(left, levels, band.xOdd),
        top = shrink(top, levels, band.yOdd),
        right = shrink(right, levels, band.xOdd),
        bottom = shrink(bottom, levels, band.yOdd),
    )

    private fun shrink(value: Int, levels: Int, odd: Int): Int {
        if (levels == 0) return value
        val step = 1L shl levels
        return (value - odd * (step shr 1) + step - 1).floorDiv(step).toInt()
    }
}

/**
 * Turns the coefficients of a component back into the picture, with the reversible 5/3 transform (ISO/IEC 15444-1, annex F). Each round joins
 * the four parts of one resolution, which lie in the corners of [data]. [stride] is the length of its rows.
 */
internal class Wavelet(private val data: IntArray, private val stride: Int) {
    private var rowScratch = IntArray(0)
    private var colScratch = Array(COLUMNS_AT_ONCE) { IntArray(0) }
    private var joinedScratch = Array(COLUMNS_AT_ONCE) { IntArray(0) }

    fun join(area: Area) {
        if (area.isEmpty) return
        val w = area.width
        val h = area.height
        if (rowScratch.size < w) rowScratch = IntArray(w)
        joinRowRange(area, 0, h, rowScratch)
        joinColumns(area)
    }

    /** Joins rows and columns across cores when the resolution level is large enough to amortize dispatch. */
    suspend fun joinParallel(area: Area) {
        if (area.isEmpty) return
        val w = area.width
        val h = area.height
        if (w.toLong() * h < PARALLEL_AREA || (w < PARALLEL_MIN_SIDE && h < PARALLEL_MIN_SIDE)) {
            join(area)
            return
        }
        joinRowsParallel(area)
        joinColumnsParallel(area)
    }

    private suspend fun joinRowsParallel(area: Area) {
        val h = area.height
        val w = area.width
        val parts = minOf(PARALLEL_PARTS, (h + MIN_ROWS_PER_PART - 1) / MIN_ROWS_PER_PART)
        if (parts <= 1) {
            if (rowScratch.size < w) rowScratch = IntArray(w)
            joinRowRange(area, 0, h, rowScratch)
            return
        }
        coroutineScope {
            (0 until parts).map { part ->
                val fromRow = part * h / parts
                val toRow = (part + 1) * h / parts
                async(Dispatchers.Default) { joinRowRange(area, fromRow, toRow, IntArray(w)) }
            }.awaitAll()
        }
    }

    private fun joinRowRange(area: Area, fromRow: Int, toRow: Int, row: IntArray) {
        val w = area.width
        val firstOdd = area.left and 1
        var start = fromRow * stride
        for (y in fromRow until toRow) {
            data.copyInto(row, 0, start, start + w)
            joinLine(row, w, firstOdd) { at, value -> data[start + at] = value }
            start += stride
        }
    }

    private suspend fun joinColumnsParallel(area: Area) {
        val w = area.width
        val h = area.height
        val strips = (w + COLUMNS_AT_ONCE - 1) / COLUMNS_AT_ONCE
        val parts = minOf(PARALLEL_PARTS, strips)
        if (parts <= 1) {
            joinColumns(area)
            return
        }
        coroutineScope {
            (0 until parts).map { part ->
                val fromX = (part * strips / parts) * COLUMNS_AT_ONCE
                val toX = minOf(w, ((part + 1) * strips / parts) * COLUMNS_AT_ONCE)
                async(Dispatchers.Default) {
                    val columns = Array(COLUMNS_AT_ONCE) { IntArray(h) }
                    val joined = Array(COLUMNS_AT_ONCE) { IntArray(h) }
                    joinColumnRange(area, fromX, toX, columns, joined)
                }
            }.awaitAll()
        }
    }

    /** Several columns at a time, because going down one by one is hard on the memory. */
    private fun joinColumns(area: Area) {
        val h = area.height
        if (colScratch[0].size < h) {
            colScratch = Array(COLUMNS_AT_ONCE) { IntArray(h) }
            joinedScratch = Array(COLUMNS_AT_ONCE) { IntArray(h) }
        }
        joinColumnRange(area, 0, area.width, colScratch, joinedScratch)
    }

    private fun joinColumnRange(area: Area, fromX: Int, toX: Int, columns: Array<IntArray>, joined: Array<IntArray>) {
        val h = area.height
        val firstOdd = area.top and 1
        for (x in fromX until toX step COLUMNS_AT_ONCE) {
            val count = minOf(COLUMNS_AT_ONCE, toX - x)
            var base = x
            for (y in 0 until h) {
                for (i in 0 until count) columns[i][y] = data[base + i]
                base += stride
            }
            for (i in 0 until count) {
                val out = joined[i]
                joinLine(columns[i], h, firstOdd) { at, value -> out[at] = value }
            }
            base = x
            for (y in 0 until h) {
                for (i in 0 until count) data[base + i] = joined[i][y]
                base += stride
            }
        }
    }

    /** [line] has the smooth values first and the details behind them. The smooth ones belong to the even places of the whole picture. */
    private inline fun joinLine(line: IntArray, length: Int, firstOdd: Int, put: (Int, Int) -> Unit) {
        if (length == 1) {
            put(0, if (firstOdd == 1) line[0] shr 1 else line[0])
            return
        }
        val smoothCount = (length + 1 - firstOdd) ushr 1
        val detailLast = length - smoothCount - 1
        // Peel i = 0; interior iterations need no bounds clamping or i > 0 checks.
        val left0 = line[smoothCount + (firstOdd - 1).coerceIn(0, detailLast)]
        val right0 = line[smoothCount + firstOdd.coerceIn(0, detailLast)]
        val smooth0 = line[0] - ((left0 + right0 + 2) shr 2)
        put(firstOdd, smooth0)
        if (firstOdd > 0) put(0, left0 + smooth0)
        var before = smooth0
        val interiorEnd = smoothCount - 1
        if (interiorEnd > 1) {
            var left = line[smoothCount + firstOdd]
            val detailShift = smoothCount + firstOdd
            for (i in 1 until interiorEnd) {
                val right = line[detailShift + i]
                val smooth = line[i] - ((left + right + 2) shr 2)
                val at = (i shl 1) + firstOdd
                put(at, smooth)
                put(at - 1, left + ((before + smooth) shr 1))
                before = smooth
                left = right
            }
        }
        if (smoothCount > 1) {
            val i = interiorEnd
            val left = line[smoothCount + (i - 1 + firstOdd).coerceIn(0, detailLast)]
            val right = line[smoothCount + (i + firstOdd).coerceIn(0, detailLast)]
            val smooth = line[i] - ((left + right + 2) shr 2)
            val at = (i shl 1) + firstOdd
            put(at, smooth)
            put(at - 1, left + ((before + smooth) shr 1))
            before = smooth
        }
        if ((length - 1 + firstOdd) and 1 == 1) put(length - 1, line[length - 1] + before)
    }

    private companion object {
        const val COLUMNS_AT_ONCE = 16
        const val PARALLEL_AREA = 65_536L
        const val PARALLEL_MIN_SIDE = 64
        const val PARALLEL_PARTS = 8
        const val MIN_ROWS_PER_PART = 32
    }
}
