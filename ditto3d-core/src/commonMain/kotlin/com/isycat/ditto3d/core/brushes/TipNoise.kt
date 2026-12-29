package com.isycat.ditto3d.core.brushes

private const val MOST = 0xFFFFFF
private const val INV_MOST = 1f / MOST
private const val HALF = 0.5f
private const val SMOOTH_THREE = 3f
private const val SMOOTH_TWO = 2f

/** A random place along a side of a cell, at least [margin] from its ends. */
internal fun placeInCell(column: Int, row: Int, seed: Int, margin: Float) = margin + (1f - 2f * margin) * random(column, row, seed)

/** Visits the cell of a grid that holds a place, and the eight cells around it. */
internal inline fun aroundCell(x: Float, y: Float, visit: (column: Int, row: Int) -> Unit) {
    val column = floorOf(x)
    val row = floorOf(y)
    for (beside in -1..1) for (above in -1..1) visit(column + beside, row + above)
}

/** Noise from about -0.5 to 0.5, to push places aside with. */
internal fun bend(x: Float, y: Float, seed: Int): Float = layered(x, y, seed, layers = 3) - HALF

/** Several layers of [noise], each finer and weaker than the last and turned, so that no grid shows. */
internal fun layered(x: Float, y: Float, seed: Int, layers: Int): Float {
    var atX = x
    var atY = y
    var sum = 0f
    var total = 0f
    var weight = HALF
    for (layer in 0 until layers) {
        sum += weight * noise(atX, atY, seed + layer)
        total += weight
        weight *= HALF
        val nextX = atX * 1.62f - atY * 1.21f + 17.3f
        val nextY = atX * 1.21f + atY * 1.62f + 9.1f
        atX = nextX
        atY = nextY
    }
    return sum / total
}

internal fun noise(x: Float, y: Float, seed: Int): Float {
    val column = floorOf(x)
    val row = floorOf(y)
    val tx = x - column
    val ty = y - row
    val across = tx * tx * (3f - 2f * tx)
    val along = ty * ty * (3f - 2f * ty)
    val near = mix(random(column, row, seed), random(column + 1, row, seed), across)
    val far = mix(random(column, row + 1, seed), random(column + 1, row + 1, seed), across)
    return mix(near, far, along)
}

/** A number from 0 to 1 that only depends on the cell and [seed]. */
internal fun random(column: Int, row: Int, seed: Int): Float {
    val cell = column * 374761393 + row * 668265263 + seed * 974711
    val once = (cell xor (cell ushr 13)) * 1274126177
    val twice = (once xor (once ushr 16)) * 1911520717
    val bits = (twice xor (twice ushr 15)) and MOST
    return bits * INV_MOST
}

internal fun floorOf(value: Float): Int {
    val truncated = value.toInt()
    return if (value < truncated) truncated - 1 else truncated
}

internal fun mix(from: Float, to: Float, share: Float) = from + (to - from) * share

/** 0 at [from] and 1 at [to], in a straight line. [from] may be the larger one. */
internal fun ramp(from: Float, to: Float, value: Float) = ((value - from) / (to - from)).coerceIn(0f, 1f)

internal fun smooth(from: Float, to: Float, value: Float): Float = ramp(from, to, value).let { it * it * (SMOOTH_THREE - SMOOTH_TWO * it) }
