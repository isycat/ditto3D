package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

internal class GridTarget(
    val width: Int,
    val height: Int,
    val viewProj: FloatArray,
    val colorBuffer: IntArray,
    val depthBuffer: FloatArray,
)

/**
 * Exact per-pixel infinite world-ground plane (`y = 0`) grid renderer.
 *
 * Intersects each pixel's camera ray with `y = 0`, checks exact clip-space depth against the
 * rendered mesh depth buffer, and anti-aliases minor/major grid lines + X/Z world axes with
 * smooth radial horizon fade. Zero near-plane line popping, zero dotted artifacts.
 */
internal object GroundGridRenderer {
    private const val HALF = 0.5f
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val TEN = 10.0
    private const val MIN_STEP = 0.01
    private const val STEP_SCALE = 0.22
    private const val MAJOR_DIV = 5f
    private const val RAY_Y_EPS = 1e-5f
    private const val MAX_T_MULT = 40f
    private const val FADE_DIST_MULT = 11f
    private const val MIN_FADE_STEPS = 20f
    private const val MIN_FOOTPRINT_RATIO = 0.002f
    private const val MOIRE_START_RATIO = 0.14f
    private const val MOIRE_SPAN_RATIO = 0.36f
    private const val GRID_DEPTH_BIAS = 0.0002f
    private const val MIN_ALPHA = 0.015f
    private const val AXIS_LINE_WIDTH = 1.35f
    private const val MAJOR_LINE_WIDTH = 1.05f
    private const val MINOR_LINE_WIDTH = 0.85f
    private const val MINOR_ALPHA = 0.24f
    private const val MAJOR_ALPHA = 0.44f
    private const val AXIS_ALPHA = 0.82f
    private const val BYTE_MASK = 0xFF
    private const val SHIFT_ALPHA = 24
    private const val SHIFT_RED = 16
    private const val SHIFT_GREEN = 8

    private const val AXIS_X_R = 229
    private const val AXIS_X_G = 83
    private const val AXIS_X_B = 75
    private const val AXIS_Z_R = 83
    private const val AXIS_Z_G = 155
    private const val AXIS_Z_B = 245
    private const val MAJOR_R = 116
    private const val MAJOR_G = 114
    private const val MAJOR_B = 148
    private const val MINOR_R = 78
    private const val MINOR_G = 77
    private const val MINOR_B = 104

    private const val M20 = 2
    private const val M30 = 3
    private const val M22 = 10
    private const val M32 = 11
    private const val M23 = 14
    private const val M33 = 15

    private class GridCameraBasis(camera: OrbitCamera, width: Int, height: Int) {
        val eye: Vec3 = camera.eye
        val fwd: Vec3 = camera.forward()
        val right: Vec3 = camera.right()
        val up: Vec3 = camera.up()
        val halfH: Float = tan(camera.fovDegrees * HALF * DEG_TO_RAD)
        val halfW: Float = halfH * (width.toFloat() / height.toFloat())
        val invW: Float = 2f / width.toFloat()
        val invH: Float = 2f / height.toFloat()
        val ortho: Boolean = camera.projection == ProjectionMode.Orthographic
        val distance: Float = camera.distance
        val minorStep: Float = TEN.pow(floor(log10(max(camera.distance.toDouble() * STEP_SCALE, MIN_STEP)))).toFloat()
        val majorStep: Float = minorStep * MAJOR_DIV
        val fadeRadiusSq: Float = max(camera.distance * FADE_DIST_MULT, minorStep * MIN_FADE_STEPS).let { it * it }
        val maxRayT: Float = max(camera.distance * MAX_T_MULT, camera.farPlane)
        val centerX: Float = camera.target.x
        val centerZ: Float = camera.target.z
    }

    private data class GridCoverage(val fade: Float, val axisX: Float, val axisZ: Float, val major: Float, val minor: Float)

    fun render(target: GridTarget, camera: OrbitCamera) {
        if (target.width <= 0 || target.height <= 0) return
        val basis = GridCameraBasis(camera, target.width, target.height)
        for (py in 0 until target.height) {
            val ndcY = 1f - (py + HALF) * basis.invH
            renderRow(target, basis, py, ndcY)
        }
    }

    private fun renderRow(target: GridTarget, basis: GridCameraBasis, py: Int, ndcY: Float) {
        val rowOffset = py * target.width
        for (px in 0 until target.width) {
            val ndcX = (px + HALF) * basis.invW - 1f
            shadePixel(target, basis, rowOffset + px, ndcX, ndcY)
        }
    }

    private fun shadePixel(target: GridTarget, b: GridCameraBasis, idx: Int, ndcX: Float, ndcY: Float) {
        val hit = intersectGround(b, ndcX, ndcY) ?: return
        val wx = hit.first
        val wz = hit.second
        val vp = target.viewProj
        val clipW = vp[M30] * wx + vp[M32] * wz + vp[M33]
        if (clipW <= RAY_Y_EPS) return
        val ndcZ = (vp[M20] * wx + vp[M22] * wz + vp[M23]) / clipW
        if (ndcZ - GRID_DEPTH_BIAS >= target.depthBuffer[idx]) return

        val dxC = wx - b.centerX
        val dzC = wz - b.centerZ
        val fade = exp(-(dxC * dxC + dzC * dzC) / b.fadeRadiusSq)
        if (fade < MIN_ALPHA) return

        val nextX = intersectGround(b, ndcX + b.invW, ndcY)?.first ?: wx
        val nextZ = intersectGround(b, ndcX, ndcY - b.invH)?.second ?: wz
        val rawFootX = max(abs(wx - nextX), RAY_Y_EPS)
        val rawFootZ = max(abs(wz - nextZ), RAY_Y_EPS)
        val footX = min(rawFootX, b.minorStep * HALF)
        val footZ = min(rawFootZ, b.minorStep * HALF)
        val rawFootMax = max(rawFootX, rawFootZ)
        val minorAa = (1f - (rawFootMax / b.minorStep - MOIRE_START_RATIO) / MOIRE_SPAN_RATIO).coerceIn(0f, 1f)
        val majorAa = (1f - (rawFootMax / b.majorStep - MOIRE_START_RATIO) / MOIRE_SPAN_RATIO).coerceIn(0f, 1f)
        val cov = GridCoverage(
            fade = fade,
            axisX = lineCoverage(abs(wz), footZ * AXIS_LINE_WIDTH),
            axisZ = lineCoverage(abs(wx), footX * AXIS_LINE_WIDTH),
            major = max(
                gridCoverage(wx, b.majorStep, footX * MAJOR_LINE_WIDTH),
                gridCoverage(wz, b.majorStep, footZ * MAJOR_LINE_WIDTH),
            ) * majorAa,
            minor = max(
                gridCoverage(wx, b.minorStep, footX * MINOR_LINE_WIDTH),
                gridCoverage(wz, b.minorStep, footZ * MINOR_LINE_WIDTH),
            ) * minorAa,
        )
        target.colorBuffer[idx] = compositeGridPixel(target.colorBuffer[idx], cov)
    }

    private fun intersectGround(b: GridCameraBasis, ndcX: Float, ndcY: Float): Pair<Float, Float>? {
        val sx = ndcX * b.halfW
        val sy = ndcY * b.halfH
        return if (b.ortho) intersectOrtho(b, sx, sy) else intersectPerspective(b, sx, sy)
    }

    private fun intersectPerspective(b: GridCameraBasis, sx: Float, sy: Float): Pair<Float, Float>? {
        val dy = b.fwd.y + b.right.y * sx + b.up.y * sy
        val t = if (abs(dy) >= RAY_Y_EPS) -b.eye.y / dy else -1f
        if (t <= 0f || t > b.maxRayT) return null
        val dx = b.fwd.x + b.right.x * sx + b.up.x * sy
        val dz = b.fwd.z + b.right.z * sx + b.up.z * sy
        return (b.eye.x + dx * t) to (b.eye.z + dz * t)
    }

    private fun intersectOrtho(b: GridCameraBasis, sx: Float, sy: Float): Pair<Float, Float>? {
        if (abs(b.fwd.y) < RAY_Y_EPS) return null
        val oy = b.eye.y + b.right.y * (sx * b.distance) + b.up.y * (sy * b.distance)
        val t = -oy / b.fwd.y
        if (t <= 0f || t > b.maxRayT) return null
        val ox = b.eye.x + b.right.x * (sx * b.distance) + b.up.x * (sy * b.distance)
        val oz = b.eye.z + b.right.z * (sx * b.distance) + b.up.z * (sy * b.distance)
        return (ox + b.fwd.x * t) to (oz + b.fwd.z * t)
    }

    private fun gridCoverage(coord: Float, step: Float, footprint: Float): Float {
        val scaled = coord / step
        val dist = abs(scaled - floor(scaled + HALF)) * step
        return lineCoverage(dist, max(footprint, step * MIN_FOOTPRINT_RATIO))
    }

    private fun lineCoverage(dist: Float, width: Float): Float = (1f - dist / max(width, RAY_Y_EPS)).coerceIn(0f, 1f)

    private fun compositeGridPixel(dst: Int, cov: GridCoverage): Int {
        var out = dst
        val minorA = cov.minor * MINOR_ALPHA * cov.fade
        if (minorA > MIN_ALPHA) out = blendRgb(out, MINOR_R, MINOR_G, MINOR_B, minorA)
        val majorA = cov.major * MAJOR_ALPHA * cov.fade
        if (majorA > MIN_ALPHA) out = blendRgb(out, MAJOR_R, MAJOR_G, MAJOR_B, majorA)
        val xA = cov.axisX * AXIS_ALPHA * cov.fade
        if (xA > MIN_ALPHA) out = blendRgb(out, AXIS_X_R, AXIS_X_G, AXIS_X_B, xA)
        val zA = cov.axisZ * AXIS_ALPHA * cov.fade
        if (zA > MIN_ALPHA) out = blendRgb(out, AXIS_Z_R, AXIS_Z_G, AXIS_Z_B, zA)
        return out
    }

    private fun blendRgb(dst: Int, sr: Int, sg: Int, sb: Int, alpha: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        val inv = 1f - a
        val dr = (dst ushr SHIFT_RED) and BYTE_MASK
        val dg = (dst ushr SHIFT_GREEN) and BYTE_MASK
        val db = dst and BYTE_MASK
        val r = (dr * inv + sr * a).toInt().coerceIn(0, BYTE_MASK)
        val g = (dg * inv + sg * a).toInt().coerceIn(0, BYTE_MASK)
        val b = (db * inv + sb * a).toInt().coerceIn(0, BYTE_MASK)
        return (BYTE_MASK shl SHIFT_ALPHA) or (r shl SHIFT_RED) or (g shl SHIFT_GREEN) or b
    }
}
