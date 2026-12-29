package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Lays the picture of a fill on the model from outside, and not through its UVs. */
internal class SppProjection private constructor(
    private val kind: Kind,
    fill: SppObject,
    private val sampler: SppSampler,
    components: Int,
) {
    private enum class Kind(val code: Int) {
        Planar(code = 1),
        Triplanar(code = 2),
        Spherical(code = 3),
        Cylindrical(code = 4),
    }

    private val placement = SppPlacement(fill)
    private val position = vector(fill, "dddPosition") ?: Vec3.ZERO
    private val size = vector(fill, "dddSize")?.takeIf { it.x != 0f && it.y != 0f && it.z != 0f } ?: Vec3(1f, 1f, 1f)
    private val invSizeX = 1f / size.x
    private val invSizeY = 1f / size.y
    private val invSizeZ = 1f / size.z
    private val invMinSizeHalf = HALF / minOf(abs(size.x), abs(size.y), abs(size.z))
    private val axes = axesOf(vector(fill, "dddEulerAngles") ?: Vec3.ZERO)
    private val axis0 = axes[0]
    private val axis1 = axes[1]
    private val axis2 = axes[2]
    private val hardness = (fill.float("sideHardness")?.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f)
    private val weightStart = HALF + HALF * hardness
    private val invWeightSpan = if (weightStart >= 1f) 0f else 1f / (1f - weightStart)

    private var qx = 0f
    private var qy = 0f
    private var qz = 0f

    val color = FloatArray(components)
    var alpha = 0f
        private set

    /** Finds the color at [place] on the model. A pixel of the texture is [detail] wide there. */
    fun sample(place: Vec3, normal: Vec3, detail: Float) {
        color.fill(0f)
        alpha = 0f
        val px = place.x - position.x
        val py = place.y - position.y
        val pz = place.z - position.z
        qx = (axis0.x * px + axis0.y * py + axis0.z * pz) * invSizeX
        qy = (axis1.x * px + axis1.y * py + axis1.z * pz) * invSizeY
        qz = (axis2.x * px + axis2.y * py + axis2.z * pz) * invSizeZ
        val wide = detail * invMinSizeHalf
        when (kind) {
            Kind.Planar -> add(HALF + qx * HALF, HALF + qy * HALF, wide, 1f)
            Kind.Triplanar -> {
                val nx = axis0.x * normal.x + axis0.y * normal.y + axis0.z * normal.z
                val ny = axis1.x * normal.x + axis1.y * normal.y + axis1.z * normal.z
                val nz = axis2.x * normal.x + axis2.y * normal.y + axis2.z * normal.z
                addSides(nx, ny, nz, wide)
            }
            Kind.Cylindrical -> add(around(qx, qz), HALF + qy * HALF, wide, 1f)
            Kind.Spherical -> {
                val len2 = qx * qx + qy * qy + qz * qz
                if (len2 > 0f) {
                    val invLen = 1f / kotlin.math.sqrt(len2)
                    add(around(qx, qz), HALF + asin((qy * invLen).coerceIn(-1f, 1f)) * INV_PI, wide, 1f)
                }
            }
        }
        if (alpha > 0f) {
            val invAlpha = 1f / alpha
            for (c in color.indices) color[c] *= invAlpha
        }
    }

    private fun around(x: Float, z: Float): Float = atan2(x, z) * INV_TAU + QUARTER

    private fun addSides(nx: Float, ny: Float, nz: Float, wide: Float) {
        val ax = abs(nx)
        val ay = abs(ny)
        val az = abs(nz)
        val largest = maxOf(ax, ay, az)
        if (largest <= 0f) return
        val invLargest = 1f / largest
        val wx = weight(ax * invLargest)
        val wy = weight(ay * invLargest)
        val wz = weight(az * invLargest)
        val invSum = 1f / (wx + wy + wz)
        if (wx > 0f) add(HALF - (if (nx > 0f) qz else -qz) * HALF, HALF + qy * HALF, wide, wx * invSum)
        if (wy > 0f) add(HALF + qx * HALF, HALF - (if (ny > 0f) qz else -qz) * HALF, wide, wy * invSum)
        if (wz > 0f) add(HALF + (if (nz > 0f) qx else -qx) * HALF, HALF + qy * HALF, wide, wz * invSum)
    }

    private fun weight(part: Float): Float =
        if (weightStart >= 1f) (if (part >= 1f) 1f else 0f) else smoothStep((part - weightStart) * invWeightSpan)

    private fun add(u: Float, v: Float, wide: Float, weight: Float) {
        val placedU = placement.u(u, v)
        val placedV = placement.v(u, v)
        if (!placement.shows(placedU, placedV)) return
        sampler.sampleArea(placedU, placedV, placement.wide(wide, wide), placement.high(wide, wide))
        val scale = sampler.alpha * weight
        for (c in color.indices) color[c] += sampler.color[c] * scale
        alpha += scale
    }

    companion object {
        private const val HALF = 0.5f
        private const val QUARTER = 0.25f
        private const val AXES = 3
        private const val INV_PI = (1.0 / PI).toFloat()
        private const val INV_TAU = (1.0 / (2.0 * PI)).toFloat()

        /** Null if the picture is laid through the UVs, or in a way that isn't known. */
        fun of(fill: SppObject, sampler: SppSampler, components: Int): SppProjection? =
            Kind.entries.firstOrNull { it.code == fill.int("projection") }?.let { SppProjection(it, fill, sampler, components) }

        private fun vector(from: SppObject, field: String): Vec3? = from.floats(field)?.takeIf { it.all(Float::isFinite) }?.let { numbers ->
            if (numbers.size == AXES) numbers.let { (x, y, z) -> Vec3(x, y, z) } else null
        }

        /** Where the three axes point after turns around z, then y, then x. */
        private fun axesOf(angles: Vec3): List<Vec3> = listOf(Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z).map { axis ->
            val z = Vec3(axis.x * cos(angles.z) - axis.y * sin(angles.z), axis.x * sin(angles.z) + axis.y * cos(angles.z), axis.z)
            val y = Vec3(z.x * cos(angles.y) + z.z * sin(angles.y), z.y, z.z * cos(angles.y) - z.x * sin(angles.y))
            Vec3(y.x, y.y * cos(angles.x) - y.z * sin(angles.x), y.y * sin(angles.x) + y.z * cos(angles.x))
        }
    }
}
