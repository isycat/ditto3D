package com.isycat.ditto3d.core

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot

private const val AT_POLE = 1e-3f
private const val SQUARE = 1f - 1e-5f

/**
 * Turned about its target to be seen from [facing], with [right] of the model at the right of the screen, which says how the view
 * lies when it looks straight down or up. Square to a face it becomes a flat view, where the projection has those.
 */
fun OrbitCamera.turnedTo(facing: Vec3, right: Vec3): OrbitCamera {
    val to = facing.normalized()
    if (to.length() <= OrbitCamera.EPSILON) return this
    val yaw = if (hypot(to.x, to.z) > AT_POLE) atan2(to.x, to.z) else atan2(-right.z, right.x)
    val pitch = asin(to.y.coerceIn(-1f, 1f)).coerceIn(ViewPreset.Bottom.pitchRad, ViewPreset.Top.pitchRad)
    return copy(yawRad = yaw, pitchRad = pitch, turnedToFace = maxOf(abs(to.x), abs(to.y), abs(to.z)) >= SQUARE)
}

/** Where the view looks from. The camera stops just short of straight down and up, and this says so exactly. */
fun OrbitCamera.squareFacing(): Vec3 = facing().let { if (turnedToFace) OrbitCamera.nearestAxis(it) else it }
