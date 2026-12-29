package com.isycat.ditto3d.core.brushes

import kotlin.math.hypot
import kotlin.math.roundToInt

/** Noise from 0 to 1 between the corners of cells. It remembers the last cell, so only one thread may use it. */
internal abstract class CellNoise {
    private var column = Int.MIN_VALUE
    private var row = Int.MIN_VALUE
    private var nearLeft = 0f
    private var nearRight = 0f
    private var farLeft = 0f
    private var farRight = 0f

    protected abstract fun corner(column: Int, row: Int): Float

    /** At a place that is counted in cells. */
    protected fun between(across: Float, along: Float): Float {
        val atColumn = floorOf(across)
        val atRow = floorOf(along)
        if (atColumn != column || atRow != row) enter(atColumn, atRow)
        val tx = across - atColumn
        val ty = along - atRow
        val share = tx * tx * (1f + 2f * (1f - tx))
        val vShare = ty * ty * (1f + 2f * (1f - ty))
        return mix(mix(nearLeft, nearRight, share), mix(farLeft, farRight, share), vShare)
    }

    private fun enter(newColumn: Int, newRow: Int) {
        if (newRow == row && newColumn == column + 1) {
            column = newColumn
            nearLeft = nearRight
            farLeft = farRight
            nearRight = corner(newColumn + 1, newRow)
            farRight = corner(newColumn + 1, newRow + 1)
            return
        }
        if (newRow == row && newColumn == column - 1) {
            column = newColumn
            nearRight = nearLeft
            farRight = farLeft
            nearLeft = corner(newColumn, newRow)
            farLeft = corner(newColumn, newRow + 1)
            return
        }
        column = newColumn
        row = newRow
        nearLeft = corner(column, row)
        nearRight = corner(column + 1, row)
        farLeft = corner(column, row + 1)
        farRight = corner(column + 1, row + 1)
    }
}

/** The same as [tiled], but quicker from one pixel to the next. */
internal class UprightNoise(private val columns: Int, private val rows: Int, private val seed: Int) : CellNoise() {
    fun at(x: Float, y: Float) = between(x * columns, y * rows)

    override fun corner(column: Int, row: Int) = random(wrapFast(column, columns), wrapFast(row, rows), seed)
}

/** The same as [tiledLayers], but quicker from one pixel to the next. */
internal class LayeredNoise(cells: Int, seed: Int, layers: Int) {
    private val noises = Array(layers) { UprightNoise(cells shl it, cells shl it, seed + it) }
    private val invTotal = run {
        var total = 0f
        var weight = HALF
        repeat(layers) {
            total += weight
            weight *= HALF
        }
        1f / total
    }

    fun at(x: Float, y: Float): Float {
        var sum = 0f
        var weight = HALF
        for (i in noises.indices) {
            sum += weight * noises[i].at(x, y)
            weight *= HALF
        }
        return sum * invTotal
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

    private fun cells(count: Float) = (count / hypot(right.toFloat(), down.toFloat())).roundToInt().coerceAtLeast(1)

    fun at(x: Float, y: Float) = between((right * x + down * y) * columns, (right * y - down * x) * rows)

    override fun corner(column: Int, row: Int): Float {
        val placeX = right * column * rows - down * row * columns
        val placeY = down * column * rows + right * row * columns
        return random(wrapFast(placeX, places), wrapFast(placeY, places), seed)
    }
}

private fun wrapFast(v: Int, size: Int): Int = when (v) {
    in 0 until size -> v
    in size until size + size -> v - size
    in -size until 0 -> v + size
    else -> v.mod(size)
}
