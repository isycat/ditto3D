package com.isycat.ditto3d.core.brushes

import kotlin.math.hypot
import kotlin.math.roundToInt

private const val SMOOTH_THREE = 3f
private const val SMOOTH_TWO = 2f

/** Noise from 0 to 1 between the corners of cells. It remembers the last cell, so only one thread may use it. */
internal abstract class CellNoise {
    private var column = Int.MIN_VALUE
    private var row = Int.MIN_VALUE
    private var nearLeft = 0f
    private var nearRight = 0f
    private var nearDiff = 0f
    private var farLeft = 0f
    private var farRight = 0f
    private var farDiff = 0f

    protected abstract fun corner(column: Int, row: Int): Float

    /** At a place that is counted in cells. */
    protected fun between(across: Float, along: Float): Float {
        val atColumn = floorOf(across)
        val atRow = floorOf(along)
        if (atColumn != column || atRow != row) enter(atColumn, atRow)
        val tx = across - atColumn
        val ty = along - atRow
        val share = tx * tx * (SMOOTH_THREE - SMOOTH_TWO * tx)
        val vShare = ty * ty * (SMOOTH_THREE - SMOOTH_TWO * ty)
        val near = nearLeft + nearDiff * share
        val far = farLeft + farDiff * share
        return near + (far - near) * vShare
    }

    private fun enter(newColumn: Int, newRow: Int) {
        if (newRow == row && newColumn == column + 1) {
            column = newColumn
            nearLeft = nearRight
            farLeft = farRight
            nearRight = corner(newColumn + 1, newRow)
            farRight = corner(newColumn + 1, newRow + 1)
        } else if (newRow == row && newColumn == column - 1) {
            column = newColumn
            nearRight = nearLeft
            farRight = farLeft
            nearLeft = corner(newColumn, newRow)
            farLeft = corner(newColumn, newRow + 1)
        } else if (newColumn == column && newRow == row + 1) {
            row = newRow
            nearLeft = farLeft
            nearRight = farRight
            farLeft = corner(newColumn, newRow + 1)
            farRight = corner(newColumn + 1, newRow + 1)
        } else if (newColumn == column && newRow == row - 1) {
            row = newRow
            farLeft = nearLeft
            farRight = nearRight
            nearLeft = corner(newColumn, newRow)
            nearRight = corner(newColumn + 1, newRow)
        } else {
            column = newColumn
            row = newRow
            nearLeft = corner(column, row)
            nearRight = corner(column + 1, row)
            farLeft = corner(column, row + 1)
            farRight = corner(column + 1, row + 1)
        }
        nearDiff = nearRight - nearLeft
        farDiff = farRight - farLeft
    }
}

/** The same as [tiled], but quicker from one pixel to the next. */
internal class UprightNoise(private val columns: Int, private val rows: Int, private val seed: Int) : CellNoise() {
    private val columnsF = columns.toFloat()
    private val rowsF = rows.toFloat()
    private var cachedRow0 = Int.MIN_VALUE
    private var cachedRow0Wrap = 0
    private var cachedRow1Wrap = 0
    private var rowVShare = 0f
    private var rowCol = Int.MIN_VALUE
    private var rowLeft = 0f
    private var rowRight = 0f
    private var rowDiff = 0f

    fun at(x: Float, y: Float) = between(x * columnsF, y * rowsF)

    /** Precomputes row wrap indices and vertical blend weight for a scanline of constant [y]. */
    fun prepareRow(y: Float) {
        val along = y * rowsF
        val atRow = floorOf(along)
        val ty = along - atRow
        rowVShare = ty * ty * (SMOOTH_THREE - SMOOTH_TWO * ty)
        if (atRow != cachedRow0) {
            cachedRow0 = atRow
            cachedRow0Wrap = wrapFast(atRow, rows)
            cachedRow1Wrap = if (cachedRow0Wrap + 1 < rows) cachedRow0Wrap + 1 else 0
        }
        rowCol = Int.MIN_VALUE
    }

    /** Evaluates along the row last passed to [prepareRow] with one horizontal lerp per pixel. */
    fun atRow(x: Float): Float {
        val across = x * columnsF
        val atColumn = floorOf(across)
        if (atColumn != rowCol) enterRowColumn(atColumn)
        val tx = across - atColumn
        val share = tx * tx * (SMOOTH_THREE - SMOOTH_TWO * tx)
        return rowLeft + rowDiff * share
    }

    private fun enterRowColumn(newColumn: Int) {
        if (newColumn == rowCol + 1) {
            rowCol = newColumn
            rowLeft = rowRight
            rowRight = blendedColumn(newColumn + 1)
        } else if (newColumn == rowCol - 1) {
            rowCol = newColumn
            rowRight = rowLeft
            rowLeft = blendedColumn(newColumn)
        } else {
            rowCol = newColumn
            rowLeft = blendedColumn(newColumn)
            rowRight = blendedColumn(newColumn + 1)
        }
        rowDiff = rowRight - rowLeft
    }

    private fun blendedColumn(column: Int): Float {
        val col = wrapFast(column, columns)
        val near = random(col, cachedRow0Wrap, seed)
        val far = random(col, cachedRow1Wrap, seed)
        return near + (far - near) * rowVShare
    }

    override fun corner(column: Int, row: Int): Float {
        val wrappedRow = when (row) {
            cachedRow0 -> cachedRow0Wrap
            cachedRow0 + 1 -> cachedRow1Wrap
            else -> {
                cachedRow0 = row
                cachedRow0Wrap = wrapFast(row, rows)
                cachedRow1Wrap = if (cachedRow0Wrap + 1 < rows) cachedRow0Wrap + 1 else 0
                cachedRow0Wrap
            }
        }
        return random(wrapFast(column, columns), wrappedRow, seed)
    }
}

/** The same as [tiledLayers], but quicker from one pixel to the next. */
internal class LayeredNoise(cells: Int, seed: Int, layers: Int) {
    private val noises = Array(layers) { UprightNoise(cells shl it, cells shl it, seed + it) }
    private val weights = run {
        var total = 0f
        var weight = HALF
        val raw = FloatArray(layers) {
            val w = weight
            total += w
            weight *= HALF
            w
        }
        val invTotal = 1f / total
        FloatArray(layers) { raw[it] * invTotal }
    }

    fun at(x: Float, y: Float): Float {
        var sum = 0f
        for (i in noises.indices) {
            sum += weights[i] * noises[i].at(x, y)
        }
        return sum
    }

    fun prepareRow(y: Float) {
        for (i in noises.indices) noises[i].prepareRow(y)
    }

    fun atRow(x: Float): Float {
        var sum = 0f
        for (i in noises.indices) {
            sum += weights[i] * noises[i].atRow(x)
        }
        return sum
    }

    private companion object {
        const val HALF = 0.5f
    }
}

/**
 * Noise with about [across] by [along] cells, turned to a direction [right] steps across and [down] steps down. Whole steps make it repeat
 * without a seam. Each corner gets its number from its place in the picture, so nothing in it repeats earlier.
 */
internal class TurnedNoise(private val right: Int, private val down: Int, across: Float, along: Float, private val seed: Int) :
    CellNoise() {
    private val columns = cells(across)
    private val rows = cells(along)
    private val places = columns * rows * (right * right + down * down)
    private val rxCol = (right * columns).toFloat()
    private val dyCol = (down * columns).toFloat()
    private val ryRow = (right * rows).toFloat()
    private val dxRow = (down * rows).toFloat()
    private val rRows = right * rows
    private val dCols = down * columns
    private val dRows = down * rows
    private val rCols = right * columns

    private fun cells(count: Float) = (count / hypot(right.toFloat(), down.toFloat())).roundToInt().coerceAtLeast(1)

    fun at(x: Float, y: Float) = between(rxCol * x + dyCol * y, ryRow * y - dxRow * x)

    override fun corner(column: Int, row: Int): Float {
        val placeX = rRows * column - dCols * row
        val placeY = dRows * column + rCols * row
        return random(wrapFast(placeX, places), wrapFast(placeY, places), seed)
    }
}

private fun wrapFast(v: Int, size: Int): Int = when (v) {
    in 0 until size -> v
    in size until size + size -> v - size
    in -size until 0 -> v + size
    else -> v.mod(size)
}
