package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/** Four by four numbers for row vectors: a point is multiplied from the left. */
internal class Matrix4(private val m: DoubleArray) {
    constructor(floats: FloatArray) : this(DoubleArray(SIZE * SIZE) { floats[it].toDouble() })

    operator fun times(next: Matrix4) = Matrix4(
        DoubleArray(SIZE * SIZE) { at -> (0 until SIZE).sumOf { m[at / SIZE * SIZE + it] * next.m[it * SIZE + at % SIZE] } },
    )

    /** What everything at a point is divided by, which grows with the distance from the eye. */
    fun depth(x: Double, y: Double, z: Double): Double = x * m[LAST] + y * m[SIZE + LAST] + z * m[2 * SIZE + LAST] + m[LAST_ROW + LAST]

    fun mulX(x: Double, y: Double, z: Double): Double = x * m[0] + y * m[SIZE] + z * m[2 * SIZE] + m[LAST_ROW]

    fun mulY(x: Double, y: Double, z: Double): Double = x * m[1] + y * m[SIZE + 1] + z * m[2 * SIZE + 1] + m[LAST_ROW + 1]

    fun mulZ(x: Double, y: Double, z: Double): Double = x * m[2] + y * m[SIZE + 2] + z * m[2 * SIZE + 2] + m[LAST_ROW + 2]

    fun mulW(x: Double, y: Double, z: Double): Double = depth(x, y, z)

    /** Before anything is divided. */
    fun homogeneous(x: Double, y: Double, z: Double) =
        DoubleArray(SIZE) { x * m[it] + y * m[SIZE + it] + z * m[2 * SIZE + it] + m[LAST_ROW + it] }

    /** Where everything leads that is seen along the view. Null if that is infinitely far away. */
    fun vanishingPoint(): DoubleArray? {
        val w = m[2 * SIZE + LAST]
        return if (abs(w) < FLAT) null else DoubleArray(SIZE - 1) { m[2 * SIZE + it] / w }.takeIf { point -> point.all { it.isFinite() } }
    }

    /** Null where the point is infinitely far away. */
    fun transform(x: Double, y: Double, z: Double): DoubleArray? {
        val out = homogeneous(x, y, z)
        val w = out[SIZE - 1]
        if (w == 0.0 || !w.isFinite()) return null
        return DoubleArray(SIZE - 1) { out[it] / w }
    }

    /** By Gauss and Jordan, always with the largest pivot. Null if there is no inverse. */
    fun inverse(): Matrix4? {
        val a = m.copyOf()
        val b = DoubleArray(SIZE * SIZE) { if (it / SIZE == it % SIZE) 1.0 else 0.0 }
        for (column in 0 until SIZE) {
            val pivot = (column until SIZE).maxBy { abs(a[it * SIZE + column]) }
            val value = a[pivot * SIZE + column]
            if (value == 0.0 || !value.isFinite()) return null
            for (i in 0 until SIZE) {
                swap(a, pivot * SIZE + i, column * SIZE + i)
                swap(b, pivot * SIZE + i, column * SIZE + i)
            }
            for (i in 0 until SIZE) {
                a[column * SIZE + i] /= value
                b[column * SIZE + i] /= value
            }
            for (row in 0 until SIZE) {
                if (row == column) continue
                val factor = a[row * SIZE + column]
                for (i in 0 until SIZE) {
                    a[row * SIZE + i] -= factor * a[column * SIZE + i]
                    b[row * SIZE + i] -= factor * b[column * SIZE + i]
                }
            }
        }
        return Matrix4(b)
    }

    private fun swap(numbers: DoubleArray, i: Int, j: Int) {
        val kept = numbers[i]
        numbers[i] = numbers[j]
        numbers[j] = kept
    }

    companion object {
        const val SIZE = 4
        private const val LAST = 3
        private const val LAST_ROW = 12
        private const val FLAT = 1e-9
    }
}

/** A part of the view, whose places go from 0 to 1. */
internal class ViewRectangle(val left: Float, val bottom: Float, val right: Float, val top: Float)

/** The view through which a stroke was painted. */
internal class StrokeCamera private constructor(private val toView: Matrix4, private val toModel: Matrix4, private val zoom: Double) {
    /** What lies on the model behind the place [x] and [y] of the view, both from 0 to 1 with y going up. */
    fun hit(surface: SppSurface, x: Float, y: Float): SurfaceHit? {
        val nx = 2.0 * x - 1.0
        val ny = 2.0 * y - 1.0
        val nearW = toModel.mulW(nx, ny, -1.0)
        val farW = toModel.mulW(nx, ny, 1.0)
        if (!validW(nearW) || !validW(farW)) return null
        val invNearW = 1.0 / nearW
        val invFarW = 1.0 / farW
        val nearX = toModel.mulX(nx, ny, -1.0) * invNearW
        val nearY = toModel.mulY(nx, ny, -1.0) * invNearW
        val nearZ = toModel.mulZ(nx, ny, -1.0) * invNearW
        val dx = toModel.mulX(nx, ny, 1.0) * invFarW - nearX
        val dy = toModel.mulY(nx, ny, 1.0) * invFarW - nearY
        val dz = toModel.mulZ(nx, ny, 1.0) * invFarW - nearZ
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        if (length == 0.0 || !length.isFinite()) return null
        val invLen = 1.0 / length
        return surface.cast(
            Vec3(nearX.toFloat(), nearY.toFloat(), nearZ.toFloat()),
            Vec3((dx * invLen).toFloat(), (dy * invLen).toFloat(), (dz * invLen).toFloat()),
        )
    }

    private fun validW(w: Double): Boolean = w != 0.0 && w.isFinite()

    /** The direction on the model that points right in the view. */
    val right: Vec3 = direction(1.0, 0.0, 0.0) ?: Vec3.UNIT_X

    /** The direction on the model that points up in the view. */
    val up: Vec3 = direction(0.0, 1.0, 0.0) ?: Vec3.UNIT_Y

    /** The direction on the model that points towards the artist. */
    val back: Vec3 = direction(0.0, 0.0, -1.0) ?: Vec3.UNIT_Z

    /** Whether the view shows the model as a mirror does. */
    val isMirrored: Boolean = right.cross(up).dot(back) < 0f

    private val eye = toModel.vanishingPoint()

    /** The direction on the model from [place] to the eye. */
    fun towardsEye(place: Vec3): Vec3 {
        if (eye == null) return back
        val way = Vec3((eye[0] - place.x).toFloat(), (eye[1] - place.y).toFloat(), (eye[2] - place.z).toFloat()).normalized()
        return if (way.dot(back) > 0f) way else back
    }

    /** Where [place] is in the view, both from 0 to 1. */
    fun seenAt(place: Vec3): Pair<Float, Float>? {
        val px = place.x.toDouble()
        val py = place.y.toDouble()
        val pz = place.z.toDouble()
        val w = toView.mulW(px, py, pz)
        if (w == 0.0 || !w.isFinite()) return null
        val invW = 1.0 / w
        return ((toView.mulX(px, py, pz) * invW + 1.0) * HALF_DOUBLE).toFloat() to
            ((toView.mulY(px, py, pz) * invW + 1.0) * HALF_DOUBLE).toFloat()
    }

    /** Reusable zero-allocation frustum clipper for [part] of the view. */
    fun clipper(part: ViewRectangle): FrustumClipper = FrustumClipper(toView, part)

    /** Whether any of the flat shape between [corners] lies in front of the camera behind [part] of the view. */
    fun sees(corners: List<Vec3>, part: ViewRectangle): Boolean = FrustumClipper(toView, part).sees(corners)

    /** How much of the model the view shows from top to bottom at the depth of [place]. */
    fun heightAt(place: Vec3): Float =
        (2 * abs(toView.depth(place.x.toDouble(), place.y.toDouble(), place.z.toDouble())) / zoom).toFloat().takeIf { it.isFinite() } ?: 0f

    private fun direction(x: Double, y: Double, z: Double): Vec3? {
        val from = toModel.transform(0.0, 0.0, 0.0) ?: return null
        val to = toModel.transform(x, y, z) ?: return null
        return Vec3((to[0] - from[0]).toFloat(), (to[1] - from[1]).toFloat(), (to[2] - from[2]).toFloat()).normalized()
    }

    companion object {
        private const val HALF_DOUBLE = 0.5

        /** The same for a matrix that leads from the view, with places from -1 to 1, back to the model. */
        fun ofInverse(toModel: FloatArray, copy: FloatArray? = null): StrokeCamera? {
            val seen = Matrix4(toModel).inverse() ?: return null
            val whole = if (copy == null) seen else Matrix4(copy) * seen
            return whole.inverse()?.let { StrokeCamera(whole, it, zoom = 1.0) }
        }

        /** [copy] moves the model before it is looked at, as for a mirrored stroke. Null if the numbers make no view. */
        fun of(view: FloatArray, projection: FloatArray, copy: FloatArray? = null): StrokeCamera? {
            val seen = Matrix4(view) * Matrix4(projection)
            val whole = if (copy == null) seen else Matrix4(copy) * seen
            return whole.inverse()?.let { StrokeCamera(whole, it, projection[0].toDouble()) }
        }
    }
}

/** Zero-allocation homogeneous Sutherland-Hodgman frustum visibility test for one view rectangle. */
internal class FrustumClipper(private val toView: Matrix4, part: ViewRectangle) {
    private val left = 2.0 * part.left - 1.0 - LOOSE
    private val right = 2.0 * part.right - 1.0 + LOOSE
    private val bottom = 2.0 * part.bottom - 1.0 - LOOSE
    private val top = 2.0 * part.top - 1.0 + LOOSE
    private var bufA = DoubleArray(INITIAL_CAPACITY * STRIDE)
    private var bufB = DoubleArray(INITIAL_CAPACITY * STRIDE)

    fun seesTriangle(positions: FloatArray, c0: Int, c1: Int, c2: Int): Boolean {
        val o0 = writeCorner(0, positions, c0)
        val o1 = writeCorner(1, positions, c1)
        val o2 = writeCorner(2, positions, c2)
        if ((o0 and o1 and o2) != 0) return false
        if ((o0 or o1 or o2) == 0) return true
        return clipPolygon(TRIANGLE_CORNERS)
    }

    fun sees(corners: List<Vec3>): Boolean {
        if (corners.isEmpty()) return false
        ensureCapacity(corners.size + PLANE_COUNT)
        var allOut = ALL_PLANES_MASK
        var anyOut = 0
        for (i in corners.indices) {
            val corner = corners[i]
            val mask = writePoint(i, corner.x.toDouble(), corner.y.toDouble(), corner.z.toDouble())
            allOut = allOut and mask
            anyOut = anyOut or mask
        }
        if (allOut != 0) return false
        if (anyOut == 0) return true
        return clipPolygon(corners.size)
    }

    private fun writeCorner(slot: Int, positions: FloatArray, vertex: Int): Int {
        val at = vertex * XYZ_STRIDE
        return writePoint(slot, positions[at].toDouble(), positions[at + 1].toDouble(), positions[at + 2].toDouble())
    }

    private fun writePoint(slot: Int, px: Double, py: Double, pz: Double): Int {
        val x = toView.mulX(px, py, pz)
        val y = toView.mulY(px, py, pz)
        val w = toView.mulW(px, py, pz)
        val base = slot * STRIDE
        bufA[base] = x
        bufA[base + 1] = y
        bufA[base + 2] = w
        var mask = 0
        if (w < LOOSE) mask = mask or MASK_NEAR
        if (x < left * w) mask = mask or MASK_LEFT
        if (right * w < x) mask = mask or MASK_RIGHT
        if (y < bottom * w) mask = mask or MASK_BOTTOM
        if (top * w < y) mask = mask or MASK_TOP
        return mask
    }

    private fun clipPolygon(initialCount: Int): Boolean {
        var count = initialCount
        var src = bufA
        var dst = bufB
        for (plane in 0 until PLANE_COUNT) {
            count = clipPlane(src, count, dst, plane)
            if (count == 0) return false
            val tmp = src
            src = dst
            dst = tmp
        }
        return true
    }

    private fun clipPlane(src: DoubleArray, count: Int, dst: DoubleArray, plane: Int): Int {
        var out = 0
        var prevAt = (count - 1) * STRIDE
        var prevDist = planeDist(src[prevAt], src[prevAt + 1], src[prevAt + 2], plane)
        for (i in 0 until count) {
            val curAt = i * STRIDE
            val curDist = planeDist(src[curAt], src[curAt + 1], src[curAt + 2], plane)
            val prevIn = prevDist >= 0.0
            val curIn = curDist >= 0.0
            if (prevIn != curIn) {
                val t = prevDist / (prevDist - curDist)
                val outAt = out * STRIDE
                dst[outAt] = src[prevAt] + (src[curAt] - src[prevAt]) * t
                dst[outAt + 1] = src[prevAt + 1] + (src[curAt + 1] - src[prevAt + 1]) * t
                dst[outAt + 2] = src[prevAt + 2] + (src[curAt + 2] - src[prevAt + 2]) * t
                out++
            }
            if (curIn) {
                val outAt = out * STRIDE
                dst[outAt] = src[curAt]
                dst[outAt + 1] = src[curAt + 1]
                dst[outAt + 2] = src[curAt + 2]
                out++
            }
            prevAt = curAt
            prevDist = curDist
        }
        return out
    }

    private fun planeDist(x: Double, y: Double, w: Double, plane: Int): Double = when (plane) {
        PLANE_NEAR -> w - LOOSE
        PLANE_LEFT -> x - left * w
        PLANE_RIGHT -> right * w - x
        PLANE_BOTTOM -> y - bottom * w
        else -> top * w - y
    }

    private fun ensureCapacity(maxVerts: Int) {
        val needed = maxVerts * STRIDE
        if (bufA.size < needed) {
            bufA = DoubleArray(needed)
            bufB = DoubleArray(needed)
        }
    }

    private companion object {
        const val LOOSE = 1e-9
        const val STRIDE = 3
        const val XYZ_STRIDE = 3
        const val TRIANGLE_CORNERS = 3
        const val PLANE_COUNT = 5
        const val INITIAL_CAPACITY = 16
        const val PLANE_NEAR = 0
        const val PLANE_LEFT = 1
        const val PLANE_RIGHT = 2
        const val PLANE_BOTTOM = 3
        const val MASK_NEAR = 1
        const val MASK_LEFT = 2
        const val MASK_RIGHT = 4
        const val MASK_BOTTOM = 8
        const val MASK_TOP = 16
        const val ALL_PLANES_MASK = 31
    }
}
