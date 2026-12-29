package com.isycat.ditto3d.core.brushes

private const val HALF = 0.5f

/** [noise] with [columns] by [rows] cells between 0 and 1, which repeats after that. */
internal fun tiled(x: Float, y: Float, columns: Int, rows: Int, seed: Int): Float {
    val fx = x * columns
    val fy = y * rows
    val column = floorOf(fx)
    val row = floorOf(fy)
    val tx = fx - column
    val ty = fy - row
    val across = tx * tx * (3f - 2f * tx)
    val along = ty * ty * (3f - 2f * ty)
    val c0 = wrapIndex(column, columns)
    val c1 = if (c0 + 1 < columns) c0 + 1 else 0
    val r0 = wrapIndex(row, rows)
    val r1 = if (r0 + 1 < rows) r0 + 1 else 0
    val near = mix(random(c0, r0, seed), random(c1, r0, seed), across)
    val far = mix(random(c0, r1, seed), random(c1, r1, seed), across)
    return mix(near, far, along)
}

private fun wrapIndex(index: Int, limit: Int): Int = if (index >= 0 && index < limit) index else index.mod(limit)

/** Several layers of [tiled], each twice as fine and half as strong as the last. */
internal fun tiledLayers(x: Float, y: Float, cells: Int, seed: Int, layers: Int): Float {
    var sum = 0f
    var total = 0f
    var weight = HALF
    for (layer in 0 until layers) {
        sum += weight * tiled(x, y, cells shl layer, cells shl layer, seed + layer)
        total += weight
        weight *= HALF
    }
    return sum / total
}
