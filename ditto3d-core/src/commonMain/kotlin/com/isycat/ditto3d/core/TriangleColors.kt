package com.isycat.ditto3d.core

private const val CORNERS = 3
private const val CHANNELS = 4
private const val WHITE = 0xFFFFFF
private const val BYTE_MASK = 0xFF
private const val BYTE_BITS = 8

/** The RGBA values of all corners of triangles, from the colours that [ScenePrimitives.setTriangleColors] gets. */
fun cornerColors(triangles: IntArray): FloatArray {
    val out = FloatArray(triangles.size * CORNERS * CHANNELS)
    val invByte = 1f / BYTE_MASK.toFloat()
    var at = 0
    for (color in triangles) {
        val rgb = if (color < 0) WHITE else color
        val r = (rgb shr 2 * BYTE_BITS and BYTE_MASK) * invByte
        val g = (rgb shr BYTE_BITS and BYTE_MASK) * invByte
        val b = (rgb and BYTE_MASK) * invByte
        repeat(CORNERS) {
            out[at++] = r
            out[at++] = g
            out[at++] = b
            out[at++] = 1f
        }
    }
    return out
}
