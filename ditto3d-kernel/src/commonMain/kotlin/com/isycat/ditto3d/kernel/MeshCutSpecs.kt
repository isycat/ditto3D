package com.isycat.ditto3d.kernel

private const val DEFAULT_DRILL_SEGMENTS = 24

data class PlaneSpec(val ox: Float, val oy: Float, val oz: Float, val nx: Float, val ny: Float, val nz: Float)

data class LineDrillSpec(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val radius: Float,
    val segments: Int = DEFAULT_DRILL_SEGMENTS,
)

data class BisectPlaneSpec(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val clearInner: Boolean = false,
    val clearOuter: Boolean = false,
    val fillCap: Boolean = true,
)
