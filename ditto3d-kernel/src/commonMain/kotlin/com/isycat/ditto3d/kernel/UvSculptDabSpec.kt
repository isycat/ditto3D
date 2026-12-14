package com.isycat.ditto3d.kernel

data class UvSculptDabSpec(
    val brushKind: Int,
    val cu: Float,
    val cv: Float,
    val du: Float,
    val dv: Float,
    val radius: Float = 0.14f,
    val strength: Float = 0.45f,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val lockBorders: Boolean = true,
)
