package com.isycat.ditto3d.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tan

private const val HALF_PI_F = (PI * 0.5).toFloat()
private const val QUARTER_PI_F = (PI * 0.25).toFloat()
private const val NEAR_POLE_PITCH = (PI * 0.495).toFloat()
private const val ISO_PITCH = 0.48f
private const val DEFAULT_FACE_ON_RAD = (5.0 * PI / 180.0).toFloat()
private const val FULL_TURN_F = (2.0 * PI).toFloat()

data class Ray3(val origin: Vec3, val direction: Vec3)

enum class ViewPreset(val yawRad: Float, val pitchRad: Float) {
    Front(0f, 0f),
    Back(PI.toFloat(), 0f),
    Right(HALF_PI_F, 0f),
    Left(-HALF_PI_F, 0f),
    Top(0f, NEAR_POLE_PITCH),
    Bottom(0f, -NEAR_POLE_PITCH),
    Iso(QUARTER_PI_F, ISO_PITCH),
}

data class OrbitCamera(
    val target: Vec3 = Vec3.ZERO,
    val yawRad: Float = ViewPreset.Iso.yawRad,
    val pitchRad: Float = ViewPreset.Iso.pitchRad,
    val distance: Float = 5.0f,
    val fovDegrees: Float = 45f,
    val nearPlane: Float = 0.05f,
    val farPlane: Float = 2000f,
    val projection: ProjectionMode = ProjectionMode.PerspectiveWithOrthoFaces,
    val turnedToFace: Boolean = false,
    val orthoWhenFaceOn: Boolean = false,
    val faceOnWithinRad: Float = DEFAULT_FACE_ON_RAD,
    /** The [distance] at the last zoom or fit, which the ground grid's spacing goes by. Turning, panning and [lookingAt] keep it. */
    val gridDistance: Float = distance,
) {
    val eye: Vec3
        get() {
            val cp = cos(pitchRad)
            val sp = sin(pitchRad)
            val cy = cos(yawRad)
            val sy = sin(yawRad)
            return Vec3(
                x = target.x + distance * cp * sy,
                y = target.y + distance * sp,
                z = target.z + distance * cp * cy,
            )
        }

    /** True when currently projecting orthogonally (always in Orthographic, or face-on in PerspectiveWithOrthoFaces). */
    val isOrthographic: Boolean
        get() = when (projection) {
            ProjectionMode.Orthographic -> true
            ProjectionMode.Perspective -> false
            ProjectionMode.PerspectiveWithOrthoFaces -> {
                val f = facing()
                val aligned = maxOf(abs(f.x), abs(f.y), abs(f.z)) >= 1f - SQUARE_EPS
                (turnedToFace || orthoWhenFaceOn) && aligned
            }
        }

    /** Angle in radians from the nearest cardinal world axis. */
    val offAxisRad: Float
        get() {
            val f = facing()
            return acos(maxOf(abs(f.x), abs(f.y), abs(f.z)).coerceIn(-1f, 1f))
        }

    fun forward(): Vec3 {
        val cp = cos(pitchRad)
        return Vec3(-cp * sin(yawRad), -sin(pitchRad), -cp * cos(yawRad))
    }

    // Analytical right from yaw alone (matching dittoCAD Camera.kt) so pitching near poles never jitters or flips.
    fun right(): Vec3 = Vec3(cos(yawRad), 0f, -sin(yawRad))

    fun up(): Vec3 {
        val sp = sin(pitchRad)
        return Vec3(-sp * sin(yawRad), cos(pitchRad), -sp * cos(yawRad))
    }

    fun orbit(deltaYawRad: Float, deltaPitchRad: Float): OrbitCamera = copy(
        yawRad = yawRad + deltaYawRad,
        pitchRad = (pitchRad + deltaPitchRad).coerceIn(-NEAR_POLE_PITCH, NEAR_POLE_PITCH),
        turnedToFace = false,
    )

    fun pan(deltaRightUnits: Float, deltaUpUnits: Float): OrbitCamera {
        val offset = right() * deltaRightUnits + up() * deltaUpUnits
        return copy(target = target + offset)
    }

    fun zoom(factor: Float): OrbitCamera = zoomedTo((distance * factor).coerceIn(MIN_DISTANCE, MAX_DISTANCE))

    fun snapTo(preset: ViewPreset): OrbitCamera = copy(
        yawRad = preset.yawRad,
        pitchRad = preset.pitchRad,
        turnedToFace = preset != ViewPreset.Iso,
    )

    fun frameBounds(bounds: BoundingBox): OrbitCamera {
        val radius = max(bounds.radius, MIN_FRAME_RADIUS)
        val halfFovRad = (fovDegrees * HALF) * DEG_TO_RAD
        val dist = (radius / sin(halfFovRad)) * FRAME_PADDING
        return zoomedTo(dist.coerceIn(MIN_DISTANCE, MAX_DISTANCE), bounds.center).copy(
            nearPlane = (dist * NEAR_DISTANCE_RATIO).coerceIn(MIN_NEAR_PLANE, MAX_NEAR_PLANE),
            farPlane = max(dist * FAR_DISTANCE_RATIO, MIN_FAR_PLANE),
        )
    }

    fun viewProjectionMatrix(aspect: Float): FloatArray =
        CameraMatrices.multiplyMat4(CameraMatrices.projectionMatrix(this, aspect), CameraMatrices.viewMatrix(this))

    fun screenRay(normX: Float, normY: Float, aspect: Float): Ray3 {
        val ndcX = normX * 2f - 1f
        val ndcY = 1f - normY * 2f
        val halfH = tan(fovDegrees * HALF * DEG_TO_RAD)
        val halfW = halfH * max(aspect, EPSILON)
        val cp = cos(pitchRad)
        val sp = sin(pitchRad)
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        val fx = -cp * sy
        val fy = -sp
        val fz = -cp * cy
        val r = Vec3(cy, 0f, -sy)
        val u = Vec3(-sp * sy, cp, -sp * cy)
        val eyePos = Vec3(target.x - distance * fx, target.y - distance * fy, target.z - distance * fz)
        return if (isOrthographic) {
            val orthoOrigin = eyePos + r * (ndcX * halfW * distance) + u * (ndcY * halfH * distance)
            Ray3(orthoOrigin, Vec3(fx, fy, fz))
        } else {
            val dir = (Vec3(fx, fy, fz) + r * (ndcX * halfW) + u * (ndcY * halfH)).normalized()
            Ray3(eyePos, dir)
        }
    }

    companion object {
        internal const val EPSILON = 1e-6f
        internal const val POLE_EPS = 1e-4f
        internal const val SQUARE_EPS = 2e-4f
        internal const val HALF = 0.5f
        internal const val DEG_TO_RAD = (PI / 180.0).toFloat()
        internal const val MIN_DISTANCE = 0.05f
        internal const val MAX_DISTANCE = 5000f
        private const val MIN_FRAME_RADIUS = 0.25f
        private const val FRAME_PADDING = 1.18f
        private const val NEAR_DISTANCE_RATIO = 0.002f
        private const val MIN_NEAR_PLANE = 0.01f
        private const val MAX_NEAR_PLANE = 1.0f
        private const val FAR_DISTANCE_RATIO = 100f
        private const val MIN_FAR_PLANE = 500f

        internal fun nearestAxis(v: Vec3): Vec3 = when {
            abs(v.x) >= abs(v.y) && abs(v.x) >= abs(v.z) -> Vec3(if (v.x >= 0f) 1f else -1f, 0f, 0f)
            abs(v.y) >= abs(v.z) -> Vec3(0f, if (v.y >= 0f) 1f else -1f, 0f)
            else -> Vec3(0f, 0f, if (v.z >= 0f) 1f else -1f)
        }
    }
}

/** At [distance], with a grid to match. */
internal fun OrbitCamera.zoomedTo(distance: Float, target: Vec3 = this.target): OrbitCamera =
    copy(target = target, distance = distance, gridDistance = distance)

/** How large a pixel is at [point], in a view [heightPx] tall. */
fun OrbitCamera.worldPerPixel(point: Vec3, heightPx: Int): Float {
    val depth = if (isOrthographic) distance else (point - eye).dot(forward()).coerceAtLeast(0f)
    return 2f * depth * tan(fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD) / max(heightPx, 1)
}

object CameraMatrices {
    private const val MAT4_DIM = 4
    private const val MAT4_SIZE = 16

    fun viewMatrix(camera: OrbitCamera): FloatArray {
        val cp = cos(camera.pitchRad)
        val sp = sin(camera.pitchRad)
        val cy = cos(camera.yawRad)
        val sy = sin(camera.yawRad)
        val fx = -cp * sy
        val fy = -sp
        val fz = -cp * cy
        val sx = cy
        val sz = -sy
        val ux = -sp * sy
        val uy = cp
        val uz = -sp * cy
        val ex = camera.target.x - camera.distance * fx
        val ey = camera.target.y - camera.distance * fy
        val ez = camera.target.z - camera.distance * fz
        return floatArrayOf(
            sx, ux, -fx, 0f,
            0f, uy, -fy, 0f,
            sz, uz, -fz, 0f,
            -(sx * ex + sz * ez), -(ux * ex + uy * ey + uz * ez), fx * ex + fy * ey + fz * ez, 1f,
        )
    }

    fun projectionMatrix(camera: OrbitCamera, aspect: Float): FloatArray {
        val safeAspect = max(aspect, OrbitCamera.EPSILON)
        val tanHalfFov = tan(camera.fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD)
        val effectiveFar = max(camera.farPlane, camera.distance * DYNAMIC_FAR_RATIO)
        return if (camera.isOrthographic) {
            // Orthographic projection has no eye-plane singularity; a symmetric [-far, +far] clip
            // volume ensures zooming close to any mesh never slices through its front surface.
            val orthoNear = -effectiveFar
            val orthoNf = 1f / (orthoNear - effectiveFar)
            val halfH = camera.distance * tanHalfFov
            val halfW = halfH * safeAspect
            floatArrayOf(
                1f / halfW, 0f, 0f, 0f,
                0f, 1f / halfH, 0f, 0f,
                0f, 0f, 2f * orthoNf, 0f,
                0f, 0f, (effectiveFar + orthoNear) * orthoNf, 1f,
            )
        } else {
            val f = 1f / tanHalfFov
            val effectiveNear = (camera.distance * DYNAMIC_NEAR_RATIO).coerceIn(MIN_DYNAMIC_NEAR, MAX_DYNAMIC_NEAR)
            val nf = 1f / (effectiveNear - effectiveFar)
            floatArrayOf(
                f / safeAspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (effectiveFar + effectiveNear) * nf, -1f,
                0f, 0f, 2f * effectiveFar * effectiveNear * nf, 0f,
            )
        }
    }

    private const val DYNAMIC_NEAR_RATIO = 0.002f
    private const val MIN_DYNAMIC_NEAR = 0.001f
    private const val MAX_DYNAMIC_NEAR = 0.5f
    private const val DYNAMIC_FAR_RATIO = 80f

    fun multiplyMat4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(MAT4_SIZE)
        for (col in 0 until MAT4_DIM) {
            for (row in 0 until MAT4_DIM) {
                var sum = 0f
                for (k in 0 until MAT4_DIM) {
                    sum += a[k * MAT4_DIM + row] * b[col * MAT4_DIM + k]
                }
                out[col * MAT4_DIM + row] = sum
            }
        }
        return out
    }
}

/** Unit vector pointing from target toward the viewer (opposite of [OrbitCamera.forward]). */
fun OrbitCamera.facing(): Vec3 {
    val cp = cos(pitchRad)
    return Vec3(cp * sin(yawRad), sin(pitchRad), cp * cos(yawRad))
}

/** Orbits about [pivot] so [pivot] remains stationary on screen (matching dittoCAD's `Camera.orbitedAbout`). */
fun OrbitCamera.orbitAbout(pivot: Vec3, deltaYawRad: Float, deltaPitchRad: Float): OrbitCamera {
    val oldEye = eye
    val oldRight = right()
    val oldUp = up()
    val oldFwd = forward()
    val turned = orbit(deltaYawRad, deltaPitchRad)
    val offset = pivot - oldEye
    val newEye = pivot -
        turned.right() * offset.dot(oldRight) -
        turned.up() * offset.dot(oldUp) -
        turned.forward() * offset.dot(oldFwd)
    return turned.copy(target = newEye + turned.forward() * distance)
}

/** Locks onto the nearest cardinal axis when `PerspectiveWithOrthoFaces` + `orthoWhenFaceOn` is active. */
fun OrbitCamera.lockedAbout(pivot: Vec3): OrbitCamera {
    val locks = projection == ProjectionMode.PerspectiveWithOrthoFaces && orthoWhenFaceOn && offAxisRad <= faceOnWithinRad
    if (!locks) return this
    val axis = OrbitCamera.nearestAxis(facing())
    val square = lookFromDirect(axis.x, axis.y, axis.z)
    val yawBy = (square.yawRad - yawRad).let { it - FULL_TURN_F * round(it / FULL_TURN_F) }
    val pitchBy = square.pitchRad - pitchRad
    return orbitAbout(pivot, yawBy, pitchBy).copy(turnedToFace = true)
}

/** Zooms by [factor] toward the world point [under] or the target plane under normalized pointer `(normX, normY)`. */
fun OrbitCamera.zoomToward(factor: Float, normX: Float, normY: Float, aspect: Float, under: Vec3? = null): OrbitCamera {
    val clampedDist = (distance * factor).coerceIn(OrbitCamera.MIN_DISTANCE, OrbitCamera.MAX_DISTANCE)
    val effectiveFactor = clampedDist / max(distance, OrbitCamera.EPSILON)
    val point = under ?: run {
        val ray = screenRay(normX, normY, aspect)
        val denom = ray.direction.dot(forward())
        if (abs(denom) > OrbitCamera.EPSILON) ray.origin + ray.direction * (distance / denom) else target
    }
    return zoomedTo(clampedDist, point + (target - point) * effectiveFactor)
}

internal fun OrbitCamera.lookFromDirect(dx: Float, dy: Float, dz: Float): OrbitCamera {
    val dir = Vec3(dx, dy, dz).normalized()
    if (dir.length() <= OrbitCamera.EPSILON) return this
    val nonZeroAxes = listOf(dir.x, dir.y, dir.z).count { abs(it) > OrbitCamera.POLE_EPS }
    val isFace = nonZeroAxes == 1
    val nextPitch = asin(dir.y.coerceIn(-1f, 1f)).coerceIn(-NEAR_POLE_PITCH, NEAR_POLE_PITCH)
    val horizSq = dir.x * dir.x + dir.z * dir.z
    val nextYaw = if (horizSq > OrbitCamera.EPSILON) atan2(dir.x, dir.z) else round(yawRad / HALF_PI_F) * HALF_PI_F
    return copy(yawRad = nextYaw, pitchRad = nextPitch, turnedToFace = isFace)
}
