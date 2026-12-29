package com.isycat.ditto3d.kernel

data class WeightPaintDabArgs(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val group: Short,
    val brushKind: Int,
    val blendMode: Int,
    val targetWeight: Float,
    val radius: Float,
    val strength: Float,
    val autoNormalize: Boolean = true,
    val xMirror: Boolean = false,
    val mirrorGroup: Int = -1,
)
