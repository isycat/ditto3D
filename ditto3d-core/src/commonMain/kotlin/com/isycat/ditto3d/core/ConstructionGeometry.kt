package com.isycat.ditto3d.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs

private const val GEOM_EPS = 1e-6f
private const val DEFAULT_PLANE_EXTENT = 1.6f
private const val PLANE_EXTENT_PAD = 1.4f
private const val LINE_LENGTH_PAD = 1.25f
private const val DEFAULT_LINE_HALF_LEN = 2.5f
private const val MIN_POINTS_FOR_PLANE = 3

/**
 * Pure `commonMain` construction geometry definitions (Plane, Line/Ray, Point) usable in Booleans,
 * planar splits, line drilling, and feature-snapping measurements on both JVM and WasmJS.
 */
@Serializable
sealed interface ConstructionData {
    @Serializable
    @SerialName("plane")
    data class Plane(val origin: Vec3, val normal: Vec3, val extent: Float = DEFAULT_PLANE_EXTENT) : ConstructionData

    @Serializable
    @SerialName("line")
    data class Line(val origin: Vec3, val direction: Vec3, val halfLength: Float = DEFAULT_LINE_HALF_LEN) : ConstructionData

    @Serializable
    @SerialName("point")
    data class Point(val position: Vec3) : ConstructionData
}

object ConstructionMath {
    fun fitPlaneFromPoints(points: List<Vec3>, fallbackNormal: Vec3? = null): ConstructionData.Plane? {
        if (points.isEmpty()) return null
        val centroid = averagePoints(points)
        val n = when {
            fallbackNormal != null && fallbackNormal.length() > GEOM_EPS -> fallbackNormal.normalized()
            points.size >= MIN_POINTS_FOR_PLANE -> bestNormalFromThreeOrMore(points) ?: return null
            else -> return null
        }
        val maxDist = points.maxOfOrNull { (it - centroid).length() } ?: 0f
        val extent = (maxDist * PLANE_EXTENT_PAD).coerceAtLeast(DEFAULT_PLANE_EXTENT)
        return ConstructionData.Plane(centroid, n, extent)
    }

    fun fitLineFromPoints(points: List<Vec3>): ConstructionData.Line? {
        if (points.size < 2) return null
        val a = points.first()
        val b = points.maxByOrNull { (it - a).length() } ?: return null
        val delta = b - a
        val len = delta.length()
        if (len <= GEOM_EPS) return null
        val mid = (a + b) * 0.5f
        return ConstructionData.Line(mid, delta.normalized(), (len * LINE_LENGTH_PAD).coerceAtLeast(DEFAULT_LINE_HALF_LEN))
    }

    /** Intersects two non-parallel construction planes into an infinite construction line. */
    fun intersectPlanes(a: ConstructionData.Plane, b: ConstructionData.Plane): ConstructionData.Line? {
        val n1 = a.normal.normalized()
        val n2 = b.normal.normalized()
        val dir = n1.cross(n2)
        val denom = dir.dot(dir)
        if (denom <= GEOM_EPS) return null
        val d1 = n1.dot(a.origin)
        val d2 = n2.dot(b.origin)
        val p = ((n2 * d1 - n1 * d2).cross(dir) * (-1f / denom))
        return ConstructionData.Line(p, dir.normalized(), DEFAULT_LINE_HALF_LEN)
    }

    /** Intersects a construction line with a non-parallel construction plane into a point. */
    fun intersectLinePlane(line: ConstructionData.Line, plane: ConstructionData.Plane): ConstructionData.Point? {
        val d = line.direction.normalized()
        val n = plane.normal.normalized()
        val denom = d.dot(n)
        if (abs(denom) <= GEOM_EPS) return null
        val t = (plane.origin - line.origin).dot(n) / denom
        return ConstructionData.Point(line.origin + d * t)
    }

    fun averagePoints(points: List<Vec3>): Vec3 {
        if (points.isEmpty()) return Vec3.ZERO
        val inv = 1f / points.size.toFloat()
        return Vec3(
            points.sumOf { it.x.toDouble() }.toFloat() * inv,
            points.sumOf { it.y.toDouble() }.toFloat() * inv,
            points.sumOf { it.z.toDouble() }.toFloat() * inv,
        )
    }

    private fun bestNormalFromThreeOrMore(points: List<Vec3>): Vec3? {
        val p0 = points[0]
        var best = Vec3.ZERO
        var bestLen = 0f
        for (i in 1 until points.size) {
            val e1 = points[i] - p0
            if (e1.length() <= GEOM_EPS) continue
            for (j in (i + 1) until points.size) {
                val c = e1.cross(points[j] - p0)
                val len = c.length()
                if (len > bestLen) {
                    bestLen = len
                    best = c
                }
            }
        }
        return if (bestLen > GEOM_EPS) best.normalized() else null
    }
}
