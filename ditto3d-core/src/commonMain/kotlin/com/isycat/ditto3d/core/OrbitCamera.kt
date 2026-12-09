package com.isycat.ditto3d.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

private const val HALF_PI_F = (PI * 0.5).toFloat()
private const val QUARTER_PI_F = (PI * 0.25).toFloat()
private const val NEAR_POLE_PITCH = (PI * 0.495).toFloat()
private const val ISO_PITCH = 0.48f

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
    val projection: ProjectionMode = ProjectionMode.Perspective,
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

    fun forward(): Vec3 = (target - eye).normalized()

    fun right(): Vec3 {
        val r = forward().cross(Vec3.UNIT_Y)
        return if (r.length() > EPSILON) r.normalized() else Vec3.UNIT_X
    }

    fun up(): Vec3 = right().cross(forward()).normalized()

    fun orbit(deltaYawRad: Float, deltaPitchRad: Float): OrbitCamera = copy(
        yawRad = yawRad + deltaYawRad,
        pitchRad = (pitchRad + deltaPitchRad).coerceIn(-NEAR_POLE_PITCH, NEAR_POLE_PITCH),
    )

    fun pan(deltaRightUnits: Float, deltaUpUnits: Float): OrbitCamera {
        val offset = right() * deltaRightUnits + up() * deltaUpUnits
        return copy(target = target + offset)
    }

    fun zoom(factor: Float): OrbitCamera = copy(
        distance = (distance * factor).coerceIn(MIN_DISTANCE, MAX_DISTANCE),
    )

    fun snapTo(preset: ViewPreset): OrbitCamera = copy(
        yawRad = preset.yawRad,
        pitchRad = preset.pitchRad,
    )

    fun frameBounds(bounds: BoundingBox): OrbitCamera {
        val radius = max(bounds.radius, MIN_FRAME_RADIUS)
        val halfFovRad = (fovDegrees * HALF) * DEG_TO_RAD
        val dist = (radius / sin(halfFovRad)) * FRAME_PADDING
        return copy(
            target = bounds.center,
            distance = dist.coerceIn(MIN_DISTANCE, MAX_DISTANCE),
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
        val fwd = forward()
        val r = right()
        val u = up()
        return when (projection) {
            ProjectionMode.Perspective -> {
                val dir = (fwd + r * (ndcX * halfW) + u * (ndcY * halfH)).normalized()
                Ray3(eye, dir)
            }
            ProjectionMode.Orthographic -> {
                val orthoOrigin = eye + r * (ndcX * halfW * distance) + u * (ndcY * halfH * distance)
                Ray3(orthoOrigin, fwd)
            }
        }
    }

    companion object {
        internal const val EPSILON = 1e-6f
        internal const val HALF = 0.5f
        internal const val DEG_TO_RAD = (PI / 180.0).toFloat()
        internal const val ALREADY_FACING_EPS = 1e-4f
        private const val MIN_DISTANCE = 0.05f
        private const val MAX_DISTANCE = 5000f
        private const val MIN_FRAME_RADIUS = 0.25f
        private const val FRAME_PADDING = 1.18f
        private const val NEAR_DISTANCE_RATIO = 0.002f
        private const val MIN_NEAR_PLANE = 0.01f
        private const val MAX_NEAR_PLANE = 1.0f
        private const val FAR_DISTANCE_RATIO = 100f
        private const val MIN_FAR_PLANE = 500f
    }
}

object CameraMatrices {
    private const val MAT4_DIM = 4
    private const val MAT4_SIZE = 16

    fun viewMatrix(camera: OrbitCamera): FloatArray {
        val f = camera.forward()
        val s = camera.right()
        val u = s.cross(f)
        val e = camera.eye
        return floatArrayOf(
            s.x, u.x, -f.x, 0f,
            s.y, u.y, -f.y, 0f,
            s.z, u.z, -f.z, 0f,
            -s.dot(e), -u.dot(e), f.dot(e), 1f,
        )
    }

    fun projectionMatrix(camera: OrbitCamera, aspect: Float): FloatArray {
        val safeAspect = max(aspect, OrbitCamera.EPSILON)
        val f = 1f / tan(camera.fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD)
        val nf = 1f / (camera.nearPlane - camera.farPlane)
        return when (camera.projection) {
            ProjectionMode.Perspective -> floatArrayOf(
                f / safeAspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (camera.farPlane + camera.nearPlane) * nf, -1f,
                0f, 0f, 2f * camera.farPlane * camera.nearPlane * nf, 0f,
            )
            ProjectionMode.Orthographic -> {
                val halfH = camera.distance * tan(camera.fovDegrees * OrbitCamera.HALF * OrbitCamera.DEG_TO_RAD)
                val halfW = halfH * safeAspect
                floatArrayOf(
                    1f / halfW, 0f, 0f, 0f,
                    0f, 1f / halfH, 0f, 0f,
                    0f, 0f, 2f * nf, 0f,
                    0f, 0f, (camera.farPlane + camera.nearPlane) * nf, 1f,
                )
            }
        }
    }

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
fun OrbitCamera.facing(): Vec3 = (eye - target).normalized()

/** Turns the camera to look from direction `(dx, dy, dz)`, flipping to the opposite side if already there. */
fun OrbitCamera.lookFrom(dx: Float, dy: Float, dz: Float): OrbitCamera {
    val dir = Vec3(dx, dy, dz).normalized()
    if (dir.length() <= OrbitCamera.EPSILON) return this
    val targetDir = if (facing().dot(dir) >= 1f - OrbitCamera.ALREADY_FACING_EPS) dir * -1f else dir
    val nextPitch = asin(targetDir.y.coerceIn(-1f, 1f)).coerceIn(-NEAR_POLE_PITCH, NEAR_POLE_PITCH)
    val horizSq = targetDir.x * targetDir.x + targetDir.z * targetDir.z
    val nextYaw = if (horizSq > OrbitCamera.EPSILON) atan2(targetDir.x, targetDir.z) else yawRad
    return copy(yawRad = nextYaw, pitchRad = nextPitch)
}

/** Spins the camera by [quarters] 90-degree increments about the world vertical axis. */
fun OrbitCamera.spinQuarter(quarters: Int): OrbitCamera = copy(yawRad = yawRad + quarters * HALF_PI_F)
