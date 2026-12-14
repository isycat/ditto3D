package com.isycat.ditto3d.core

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

/** Signed depth of [point] along the camera's forward line of sight from [OrbitCamera.eye]. */
fun OrbitCamera.depthOf(point: Vec3): Float = (point - eye).dot(forward())

/**
 * Keeps the camera eye and view direction unchanged while moving [OrbitCamera.target] onto the
 * depth of [point] along the line of sight (matching dittoCAD's `Camera.lookingAt` so orbit/pan
 * never leaves a ghost target floating in empty space).
 */
fun OrbitCamera.lookingAt(point: Vec3): OrbitCamera {
    val depth = depthOf(point)
    if (isOrthographic || depth <= OrbitCamera.MIN_DISTANCE) return this
    val d = depth.coerceAtMost(OrbitCamera.MAX_DISTANCE)
    return copy(target = eye + forward() * d, distance = d)
}

/** Pans the camera so a point at [depth] stays glued 1:1 under a screen drag of `(dxPx, dyPx)`. */
fun OrbitCamera.panAtDepth(dxPx: Float, dyPx: Float, heightPx: Int, depth: Float): OrbitCamera {
    val refDepth = if (isOrthographic) distance else depth.coerceAtLeast(OrbitCamera.MIN_DISTANCE)
    val worldH = 2f * refDepth * tan(fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD)
    val scale = worldH / max(heightPx, 1).toFloat()
    return pan(-dxPx * scale, dyPx * scale)
}

/** Projects [point] into screen pixels `(x, y)` for a viewport of `(width, height)`, or null if behind the camera. */
fun OrbitCamera.projectToPixel(point: Vec3, width: Int, height: Int): Pair<Float, Float>? {
    if (width <= 0 || height <= 0) return null
    val vp = viewProjectionMatrix(width.toFloat() / height.toFloat())
    val cx = vp[0] * point.x + vp[4] * point.y + vp[8] * point.z + vp[12]
    val cy = vp[1] * point.x + vp[5] * point.y + vp[9] * point.z + vp[13]
    val cw = vp[3] * point.x + vp[7] * point.y + vp[11] * point.z + vp[15]
    if (cw <= OrbitCamera.EPSILON) return null
    val ndcX = cx / cw
    val ndcY = cy / cw
    return ((ndcX + 1f) * OrbitCamera.HALF * width) to ((1f - ndcY) * OrbitCamera.HALF * height)
}

/** Distance multiplier for a signed wheel turn, measured in desktop mouse notches. */
fun wheelZoomFactor(notches: Float): Float = if (notches < 0f) ZOOM_IN_PER_NOTCH.pow(-notches) else ZOOM_OUT_PER_NOTCH.pow(notches)

private const val ZOOM_IN_PER_NOTCH = 0.88f
private const val ZOOM_OUT_PER_NOTCH = 1.14f
