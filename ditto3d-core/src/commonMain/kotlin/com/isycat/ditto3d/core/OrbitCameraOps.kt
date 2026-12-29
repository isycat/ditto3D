package com.isycat.ditto3d.core

import kotlin.jvm.JvmInline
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

/** Packed `(x, y)` screen pixel with zero heap allocation; [isValid] is false when behind the camera. */
@JvmInline
value class ProjectedPixel internal constructor(private val packed: Long) {
    val isValid: Boolean get() = packed != INVALID_BITS
    val x: Float get() = Float.fromBits((packed ushr SHIFT_X).toInt())
    val y: Float get() = Float.fromBits(packed.toInt())

    companion object {
        private const val SHIFT_X = 32
        private const val LOW_MASK = 0xFFFF_FFFFL
        private val INVALID_BITS: Long =
            (Float.NaN.toRawBits().toLong() shl SHIFT_X) or (Float.NaN.toRawBits().toLong() and LOW_MASK)

        val Invalid: ProjectedPixel = ProjectedPixel(INVALID_BITS)

        internal fun of(x: Float, y: Float): ProjectedPixel = ProjectedPixel(
            (x.toRawBits().toLong() shl SHIFT_X) or (y.toRawBits().toLong() and LOW_MASK),
        )
    }
}

/**
 * Precomputed camera + viewport projection for projecting many 3D points into screen pixels
 * without rebuilding the 4×4 view-projection matrix or boxing per point.
 */
class ScreenProjector internal constructor(private val vp: FloatArray, private val halfWidth: Float, private val halfHeight: Float) {
    fun project(point: Vec3): ProjectedPixel = project(point.x, point.y, point.z)

    fun project(x: Float, y: Float, z: Float): ProjectedPixel {
        val m = vp
        val cw = m[M30] * x + m[M31] * y + m[M32] * z + m[M33]
        if (cw <= OrbitCamera.EPSILON) return ProjectedPixel.Invalid
        val cx = m[M00] * x + m[M01] * y + m[M02] * z + m[M03]
        val cy = m[M10] * x + m[M11] * y + m[M12] * z + m[M13]
        val ndcX = cx / cw
        val ndcY = cy / cw
        return ProjectedPixel.of((ndcX + 1f) * halfWidth, (1f - ndcY) * halfHeight)
    }

    private companion object {
        const val M00 = 0
        const val M10 = 1
        const val M30 = 3
        const val M01 = 4
        const val M11 = 5
        const val M31 = 7
        const val M02 = 8
        const val M12 = 9
        const val M32 = 11
        const val M03 = 12
        const val M13 = 13
        const val M33 = 15
    }
}

/** Builds a reusable [ScreenProjector] for a viewport of `(width, height)`, or null if empty. */
fun OrbitCamera.projector(width: Int, height: Int): ScreenProjector? {
    if (width <= 0 || height <= 0) return null
    val vp = viewProjectionMatrix(width.toFloat() / height.toFloat())
    return ScreenProjector(vp, OrbitCamera.HALF * width, OrbitCamera.HALF * height)
}

/** Projects [point] into screen pixels `(x, y)` for a viewport of `(width, height)`, or null if behind the camera. */
fun OrbitCamera.projectToPixel(point: Vec3, width: Int, height: Int): Pair<Float, Float>? {
    val px = projector(width, height)?.project(point) ?: return null
    return if (px.isValid) px.x to px.y else null
}

/** Distance multiplier for a signed wheel turn, measured in desktop mouse notches. */
fun wheelZoomFactor(notches: Float): Float = if (notches < 0f) ZOOM_IN_PER_NOTCH.pow(-notches) else ZOOM_OUT_PER_NOTCH.pow(notches)

private const val ZOOM_IN_PER_NOTCH = 0.88f
private const val ZOOM_OUT_PER_NOTCH = 1.14f
