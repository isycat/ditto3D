package com.isycat.ditto3d.editor

import kotlin.math.hypot

/** The size of a brush on the texture and how far apart its dabs sit, in UVs. */
internal class Brush2d(val radius: Float, val spacing: Float)

/** Lays a 2D stroke's dabs an even distance apart, however fast the pointer went, and only on the texture. */
internal class Paint2dPath {
    private var u = 0f
    private var v = 0f
    private var sinceDab = 0f
    private var started = false

    fun end() {
        started = false
    }

    /** The dabs of [brush] from where the stroke was to ([toU], [toV]) on a texture of [cols] by [rows] tiles. */
    fun lineTo(toU: Float, toV: Float, brush: Brush2d, cols: Int, rows: Int): List<Pair<Float, Float>> {
        fun onTexture(x: Float, y: Float) = x in 0f..cols.toFloat() && y in 0f..rows.toFloat()
        val fromU = u
        val fromV = v
        u = toU
        v = toV
        if (!started) {
            started = true
            sinceDab = 0f
            return if (onTexture(toU, toV)) listOf(toU to toV) else emptyList()
        }
        val length = hypot(toU - fromU, toV - fromV)
        // A fast stroke gets fewer dabs, but never so few that they come apart.
        val gap = maxOf(brush.spacing, minOf(length / MAX_DABS, brush.radius * CLOSE_RADII), length / MOST_DABS)
        val dabs = ArrayList<Pair<Float, Float>>()
        var along = (gap - sinceDab).coerceAtLeast(0f)
        while (along <= length) {
            val t = if (length > 0f) along / length else 1f
            val x = fromU + (toU - fromU) * t
            val y = fromV + (toV - fromV) * t
            if (onTexture(x, y)) dabs.add(x to y)
            along += gap
        }
        sinceDab = (length - (along - gap)).coerceAtLeast(0f)
        return dabs
    }

    private companion object {
        const val MAX_DABS = 256f
        const val MOST_DABS = 4096f
        const val CLOSE_RADII = 0.5f
    }
}
