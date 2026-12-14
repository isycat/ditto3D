package com.isycat.ditto3d.kernel

data class PaintDab3dParams(
    val layerId: Int,
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val channelMask: Int = 0xFF,
    val r: Float = 0.8f,
    val g: Float = 0.8f,
    val b: Float = 0.8f,
    val a: Float = 1f,
    val metallic: Float = 0f,
    val roughness: Float = 0.45f,
    val height: Float = 0.5f,
    val radius: Float = 0.25f,
    val strength: Float = 0.85f,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val symmetryMask: Int = 0,
    val eraser: Boolean = false,
    val recordUndo: Boolean = true,
)
