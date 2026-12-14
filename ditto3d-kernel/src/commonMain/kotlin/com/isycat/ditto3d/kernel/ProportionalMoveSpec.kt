package com.isycat.ditto3d.kernel

data class ProportionalMoveSpec(
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val radius: Float,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val connectedOnly: Boolean = false,
)
