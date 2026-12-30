package com.isycat.ditto3d.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min

private const val DIST_EQUAL_EPS = 1e-4f
private const val ANGLE_EPS_DEG = 0.05f
private const val LEN_SQ_EPS = 1e-12f
private const val ANGLE_DECIMALS = 2
private const val LEN_DECIMALS = 3
private const val RAD_TO_DEG = (180.0 / PI).toFloat()

sealed interface MeasuredFeature {
    val anchor: Vec3
    val label: String

    data class Vertex(val meshId: Long, val index: Int, val position: Vec3) : MeasuredFeature {
        override val anchor: Vec3 get() = position
        override val label: String get() = "Vertex #$index"
    }

    data class Edge(val meshId: Long, val index: Int, val a: Vec3, val b: Vec3) : MeasuredFeature {
        override val anchor: Vec3 get() = (a + b) * 0.5f
        override val label: String get() = "Edge #$index"
        val direction: Vec3 get() = (b - a).normalized()
        val length: Float get() = (b - a).length()
    }

    data class Face(
        val meshId: Long,
        val index: Int,
        val centroid: Vec3,
        val normal: Vec3,
        val vertices: List<Vec3>,
        /** The corners of the triangles that it is made of. */
        val triangles: List<Vec3> = emptyList(),
    ) : MeasuredFeature {
        override val anchor: Vec3 get() = centroid
        override val label: String get() = "Face #$index"
    }
}

data class MeasurementResult(
    val featureA: MeasuredFeature,
    val featureB: MeasuredFeature,
    val exactDistance: Float?,
    val minDistance: Float?,
    val maxDistance: Float?,
    val angleDeg: Float?,
    val lineA: Vec3,
    val lineB: Vec3,
) {
    /** Concise noise-free readout: single distance when exact, min/max only when distinct, angle only when meaningful. */
    fun formatSummary(unit: LengthUnit = LengthUnit.Meters): String {
        val parts = ArrayList<String>(3)
        if (exactDistance != null) {
            parts.add("Dist ${formatLen(exactDistance, unit)}")
        } else {
            minDistance?.let { parts.add("Min ${formatLen(it, unit)}") }
            maxDistance?.let { parts.add("Max ${formatLen(it, unit)}") }
        }
        angleDeg?.let { parts.add("Angle ${NumberFormatter.decimal(it.toDouble(), ANGLE_DECIMALS)}°") }
        return parts.joinToString("  ·  ")
    }

    /** The length of the line between the two features, as it is written beside it. */
    fun formatLine(unit: LengthUnit): String = formatLen((lineB - lineA).length(), unit)

    private fun formatLen(meters: Float, unit: LengthUnit): String {
        val v = meters.toDouble() / unit.metersPerUnit
        return "${NumberFormatter.decimal(v, LEN_DECIMALS)} ${unit.suffix}"
    }
}

/**
 * Pure `commonMain` exact CAD-style measurement calculator between snapped mesh features
 * (Vertex, Edge, Face): reports ONLY non-redundant quantities (single distance when 1 exact
 * distance exists; min & max distance when distinct; angle when measuring edges/faces).
 */
object FeatureMeasureMath {
    fun measure(a: MeasuredFeature, b: MeasuredFeature): MeasurementResult = when {
        a is MeasuredFeature.Vertex && b is MeasuredFeature.Vertex -> measurePoints(a, b, a.position, b.position)
        a is MeasuredFeature.Vertex && b is MeasuredFeature.Edge -> measurePointEdge(a, b, a.position, b)
        a is MeasuredFeature.Edge && b is MeasuredFeature.Vertex -> measurePointEdge(a, b, b.position, a)
        a is MeasuredFeature.Vertex && b is MeasuredFeature.Face -> measurePointFace(a, b, a.position, b)
        a is MeasuredFeature.Face && b is MeasuredFeature.Vertex -> measurePointFace(a, b, b.position, a)
        a is MeasuredFeature.Edge && b is MeasuredFeature.Edge -> measureEdges(a, b)
        a is MeasuredFeature.Face && b is MeasuredFeature.Face -> measureFaces(a, b)
        a is MeasuredFeature.Edge && b is MeasuredFeature.Face -> measureEdgeFace(a, b, a, b)
        else -> measureEdgeFace(a, b, b as MeasuredFeature.Edge, a as MeasuredFeature.Face)
    }

    private fun measurePoints(a: MeasuredFeature, b: MeasuredFeature, pa: Vec3, pb: Vec3): MeasurementResult = MeasurementResult(
        featureA = a,
        featureB = b,
        exactDistance = (pb - pa).length(),
        minDistance = null,
        maxDistance = null,
        angleDeg = null,
        lineA = pa,
        lineB = pb,
    )

    private data class DistSpan(val minD: Float, val maxD: Float, val angleDeg: Float?, val lineA: Vec3, val lineB: Vec3)

    private fun measurePointEdge(a: MeasuredFeature, b: MeasuredFeature, p: Vec3, edge: MeasuredFeature.Edge): MeasurementResult {
        val closest = closestPointOnSegment(p, edge.a, edge.b)
        val minD = (closest - p).length()
        val maxD = max((edge.a - p).length(), (edge.b - p).length())
        return buildDistResult(a, b, DistSpan(minD, maxD, angleDeg = null, lineA = p, lineB = closest))
    }

    private fun measurePointFace(a: MeasuredFeature, b: MeasuredFeature, p: Vec3, face: MeasuredFeature.Face): MeasurementResult {
        val n = face.normal.normalized()
        val signed = (p - face.centroid).dot(n)
        val proj = p - n * signed
        val planeDist = abs(signed)
        val maxD = face.vertices.maxOfOrNull { (it - p).length() } ?: planeDist
        val minD = min(planeDist, face.vertices.minOfOrNull { (it - p).length() } ?: planeDist)
        return buildDistResult(a, b, DistSpan(minD, maxD, angleDeg = null, lineA = p, lineB = proj))
    }

    private fun measureEdges(e1: MeasuredFeature.Edge, e2: MeasuredFeature.Edge): MeasurementResult {
        val (c1, c2) = closestPointsBetweenSegments(e1.a, e1.b, e2.a, e2.b)
        val minD = (c2 - c1).length()
        val maxD = listOf(
            (e1.a - e2.a).length(),
            (e1.a - e2.b).length(),
            (e1.b - e2.a).length(),
            (e1.b - e2.b).length(),
        ).max()
        val ang = acuteAngleDeg(e1.direction, e2.direction)
        val isParallel = ang < ANGLE_EPS_DEG
        val exact = if (isParallel) minD else null
        return if (exact != null) {
            MeasurementResult(e1, e2, exactDistance = exact, minDistance = null, maxDistance = null, angleDeg = 0f, lineA = c1, lineB = c2)
        } else {
            buildDistResult(e1, e2, DistSpan(minD, maxD, angleDeg = ang, lineA = c1, lineB = c2))
        }
    }

    private fun measureFaces(f1: MeasuredFeature.Face, f2: MeasuredFeature.Face): MeasurementResult {
        val n1 = f1.normal.normalized()
        val n2 = f2.normal.normalized()
        val dot = n1.dot(n2).coerceIn(-1f, 1f)
        val ang = acos(abs(dot)) * RAD_TO_DEG
        if (ang < ANGLE_EPS_DEG) {
            val d = abs((f2.centroid - f1.centroid).dot(n1))
            val proj = f2.centroid - n1 * (f2.centroid - f1.centroid).dot(n1)
            return MeasurementResult(
                f1,
                f2,
                exactDistance = d,
                minDistance = null,
                maxDistance = null,
                angleDeg = 0f,
                lineA = proj,
                lineB = f2.centroid,
            )
        }
        val pts1 = f1.vertices.ifEmpty { listOf(f1.centroid) }
        val pts2 = f2.vertices.ifEmpty { listOf(f2.centroid) }
        var minD = Float.POSITIVE_INFINITY
        var maxD = 0f
        var bestA = f1.centroid
        var bestB = f2.centroid
        for (p1 in pts1) {
            for (p2 in pts2) {
                val d = (p2 - p1).length()
                if (d < minD) {
                    minD = d
                    bestA = p1
                    bestB = p2
                }
                if (d > maxD) maxD = d
            }
        }
        return buildDistResult(f1, f2, DistSpan(minD, maxD, angleDeg = ang, lineA = bestA, lineB = bestB))
    }

    private fun measureEdgeFace(
        a: MeasuredFeature,
        b: MeasuredFeature,
        edge: MeasuredFeature.Edge,
        face: MeasuredFeature.Face,
    ): MeasurementResult {
        val n = face.normal.normalized()
        val da = abs((edge.a - face.centroid).dot(n))
        val db = abs((edge.b - face.centroid).dot(n))
        val minD = min(da, db)
        val maxD = max(da, db)
        val closestOnEdge = if (da <= db) edge.a else edge.b
        val closestOnPlane = closestOnEdge - n * (closestOnEdge - face.centroid).dot(n)
        val sinAng = abs(edge.direction.dot(n)).coerceIn(0f, 1f)
        val ang = (PI * 0.5 - acos(sinAng)).toFloat() * RAD_TO_DEG
        return buildDistResult(a, b, DistSpan(minD, maxD, angleDeg = abs(ang), lineA = closestOnEdge, lineB = closestOnPlane))
    }

    private fun buildDistResult(a: MeasuredFeature, b: MeasuredFeature, span: DistSpan): MeasurementResult =
        if (abs(span.maxD - span.minD) <= DIST_EQUAL_EPS) {
            MeasurementResult(
                a,
                b,
                exactDistance = span.minD,
                minDistance = null,
                maxDistance = null,
                angleDeg = span.angleDeg,
                lineA = span.lineA,
                lineB = span.lineB,
            )
        } else {
            MeasurementResult(
                a,
                b,
                exactDistance = null,
                minDistance = span.minD,
                maxDistance = span.maxD,
                angleDeg = span.angleDeg,
                lineA = span.lineA,
                lineB = span.lineB,
            )
        }

    private fun acuteAngleDeg(d1: Vec3, d2: Vec3): Float = acos(abs(d1.dot(d2)).coerceIn(0f, 1f)) * RAD_TO_DEG

    private fun closestPointOnSegment(p: Vec3, a: Vec3, b: Vec3): Vec3 {
        val ab = b - a
        val len2 = ab.dot(ab)
        if (len2 <= LEN_SQ_EPS) return a
        val t = ((p - a).dot(ab) / len2).coerceIn(0f, 1f)
        return a + ab * t
    }

    private fun closestPointsBetweenSegments(p1: Vec3, q1: Vec3, p2: Vec3, q2: Vec3): Pair<Vec3, Vec3> {
        val d1 = q1 - p1
        val d2 = q2 - p2
        val r = p1 - p2
        val a = d1.dot(d1)
        val e = d2.dot(d2)
        return when {
            a <= LEN_SQ_EPS && e <= LEN_SQ_EPS -> p1 to p2
            a <= LEN_SQ_EPS -> p1 to closestPointOnSegment(p1, p2, q2)
            e <= LEN_SQ_EPS -> closestPointOnSegment(p2, p1, q1) to p2
            else -> solveSegmentPair(p1, q1, p2, q2)
        }
    }

    private fun solveSegmentPair(p1: Vec3, q1: Vec3, p2: Vec3, q2: Vec3): Pair<Vec3, Vec3> {
        val d1 = q1 - p1
        val d2 = q2 - p2
        val r = p1 - p2
        val a = d1.dot(d1)
        val e = d2.dot(d2)
        val f = d2.dot(r)
        val b = d1.dot(d2)
        val c = d1.dot(r)
        val denom = a * e - b * b
        var s = if (denom > LEN_SQ_EPS) ((b * f - c * e) / denom).coerceIn(0f, 1f) else 0f
        var t = (b * s + f) / e
        if (t < 0f) {
            t = 0f
            s = (-c / a).coerceIn(0f, 1f)
        } else if (t > 1f) {
            t = 1f
            s = ((b - c) / a).coerceIn(0f, 1f)
        }
        return (p1 + d1 * s) to (p2 + d2 * t)
    }
}
