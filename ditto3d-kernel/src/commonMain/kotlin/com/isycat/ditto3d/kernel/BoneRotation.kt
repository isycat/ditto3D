package com.isycat.ditto3d.kernel

import kotlin.math.cos
import kotlin.math.sin

/** Local XYZ Euler pose in degrees, in the kernel's XYZW order. */
fun boneRotation(rxDeg: Float, ryDeg: Float, rzDeg: Float): FloatArray {
    val rad = (kotlin.math.PI / 180.0).toFloat()
    val hx = rxDeg * rad * 0.5f
    val hy = ryDeg * rad * 0.5f
    val hz = rzDeg * rad * 0.5f
    val (cx, sx) = cos(hx) to sin(hx)
    val (cy, sy) = cos(hy) to sin(hy)
    val (cz, sz) = cos(hz) to sin(hz)
    val qx = sx * cy * cz - cx * sy * sz
    val qy = cx * sy * cz + sx * cy * sz
    val qz = cx * cy * sz - sx * sy * cz
    val qw = cx * cy * cz + sx * sy * sz
    return floatArrayOf(qx, qy, qz, qw)
}
