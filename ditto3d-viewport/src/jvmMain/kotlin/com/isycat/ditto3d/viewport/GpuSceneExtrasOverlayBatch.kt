package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.Vec3
import kotlin.math.abs

data class ConstructionOverlayItem(val data: ConstructionData, val selected: Boolean)

data class BoneOverlaySegment(val head: Vec3, val tail: Vec3, val selected: Boolean = false)

data class MeasureOverlayData(val pointA: Vec3, val pointB: Vec3? = null)

private const val PLANE_GRID_STEPS = 4
private const val PLANE_GRID_SPAN = 2f
private const val RGBA_ALPHA_INDEX = 3
private const val POINT_CROSS_SIZE = 0.14f
private const val LINE_ORIGIN_CROSS_SCALE = 0.65f
private const val NORMAL_TICK_RATIO = 0.32f
private const val BONE_WIDTH_RATIO = 0.11f
private const val BONE_SHOULDER_T = 0.22f
private const val BONE_HEAD_CROSS_SCALE = 0.55f
private const val BONE_TAIL_CROSS_SCALE = 0.35f
private const val MEASURE_TICK_SIZE = 0.08f
private const val NORMAL_EPS = 1e-5f

/**
 * Builds crisp 3D hardware `GL_LINES` batches for Construction Geometry (Planes, Lines/Rays, Points),
 * Skeleton 3D Octahedral Bones, and Feature-Snapping Measurement indicators.
 */
internal object GpuSceneExtrasOverlayBatch {
    fun build(construction: List<ConstructionOverlayItem>, bones: List<BoneOverlaySegment>, measure: MeasureOverlayData?): FloatArray {
        if (construction.isEmpty() && bones.isEmpty() && measure == null) return FloatArray(0)
        val out = ArrayList<Float>(512)
        for (item in construction) appendConstruction(out, item.data, item.selected)
        for (bone in bones) appendBone(out, bone)
        if (measure != null) appendMeasure(out, measure)
        return out.toFloatArray()
    }

    private fun appendConstruction(out: MutableList<Float>, data: ConstructionData, selected: Boolean) {
        val c = if (selected) floatArrayOf(1.0f, 0.78f, 0.28f, 0.98f) else floatArrayOf(0.32f, 0.78f, 0.96f, 0.80f)
        val gridCol = if (selected) floatArrayOf(1.0f, 0.78f, 0.28f, 0.42f) else floatArrayOf(0.32f, 0.78f, 0.96f, 0.28f)
        when (data) {
            is ConstructionData.Plane -> appendPlane(out, data, c, gridCol)
            is ConstructionData.Line -> appendLine(out, data, c)
            is ConstructionData.Point -> appendCrosshair(out, data.position, POINT_CROSS_SIZE, c)
        }
    }

    private fun appendPlane(out: MutableList<Float>, plane: ConstructionData.Plane, borderCol: FloatArray, gridCol: FloatArray) {
        val n = plane.normal.normalized().takeIf { it.length() > NORMAL_EPS } ?: Vec3.UNIT_Y
        val (uDir, vDir) = basisFor(n)
        val e = plane.extent.coerceAtLeast(0.4f)
        val u = uDir * e
        val v = vDir * e
        val o = plane.origin
        val p0 = o - u - v
        val p1 = o + u - v
        val p2 = o + u + v
        val p3 = o - u + v
        pushLine(out, p0, p1, borderCol)
        pushLine(out, p1, p2, borderCol)
        pushLine(out, p2, p3, borderCol)
        pushLine(out, p3, p0, borderCol)
        for (i in 1 until PLANE_GRID_STEPS) {
            val t = -1f + PLANE_GRID_SPAN * i / PLANE_GRID_STEPS.toFloat()
            pushLine(out, o + u * t - v, o + u * t + v, gridCol)
            pushLine(out, o - u + v * t, o + u + v * t, gridCol)
        }
        // Normal vector tick from plane center.
        pushLine(out, o, o + n * (e * NORMAL_TICK_RATIO), borderCol)
    }

    private fun appendLine(out: MutableList<Float>, line: ConstructionData.Line, col: FloatArray) {
        val d = line.direction.normalized().takeIf { it.length() > NORMAL_EPS } ?: Vec3.UNIT_Y
        val half = line.halfLength.coerceAtLeast(0.5f)
        val a = line.origin - d * half
        val b = line.origin + d * half
        pushLine(out, a, b, col)
        appendCrosshair(out, line.origin, POINT_CROSS_SIZE * LINE_ORIGIN_CROSS_SCALE, col)
    }

    private fun appendBone(out: MutableList<Float>, bone: BoneOverlaySegment) {
        val delta = bone.tail - bone.head
        val len = delta.length()
        if (len <= NORMAL_EPS) return
        val dir = delta * (1f / len)
        val (u, v) = basisFor(dir)
        val shoulder = bone.head + dir * (len * BONE_SHOULDER_T)
        val w = len * BONE_WIDTH_RATIO
        val c0 = shoulder + u * w
        val c1 = shoulder + v * w
        val c2 = shoulder - u * w
        val c3 = shoulder - v * w
        val col = if (bone.selected) floatArrayOf(1.0f, 0.78f, 0.22f, 1.0f) else floatArrayOf(0.56f, 0.84f, 1.0f, 0.94f)
        val jointCol = if (bone.selected) floatArrayOf(1.0f, 0.94f, 0.56f, 1.0f) else floatArrayOf(0.84f, 0.94f, 1.0f, 0.95f)
        val corners = listOf(c0, c1, c2, c3)
        for (i in 0 until 4) {
            val cur = corners[i]
            val nxt = corners[(i + 1) % 4]
            pushLine(out, bone.head, cur, col)
            pushLine(out, cur, bone.tail, col)
            pushLine(out, cur, nxt, col)
        }
        // Center bone spine + joint crosshairs at head and tail for clear 3D readability inside meshes.
        pushLine(out, bone.head, bone.tail, jointCol)
        appendCrosshair(out, bone.head, w * BONE_HEAD_CROSS_SCALE, jointCol)
        appendCrosshair(out, bone.tail, w * BONE_TAIL_CROSS_SCALE, jointCol)
    }

    private fun appendMeasure(out: MutableList<Float>, m: MeasureOverlayData) {
        val col = floatArrayOf(0.20f, 0.96f, 0.78f, 1.0f)
        appendCrosshair(out, m.pointA, MEASURE_TICK_SIZE, col)
        val b = m.pointB ?: return
        appendCrosshair(out, b, MEASURE_TICK_SIZE, col)
        pushLine(out, m.pointA, b, col)
    }

    private fun appendCrosshair(out: MutableList<Float>, p: Vec3, s: Float, col: FloatArray) {
        pushLine(out, p - Vec3(s, 0f, 0f), p + Vec3(s, 0f, 0f), col)
        pushLine(out, p - Vec3(0f, s, 0f), p + Vec3(0f, s, 0f), col)
        pushLine(out, p - Vec3(0f, 0f, s), p + Vec3(0f, 0f, s), col)
    }

    private fun basisFor(n: Vec3): Pair<Vec3, Vec3> {
        val ref = if (abs(n.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        return u to v
    }

    private fun pushLine(out: MutableList<Float>, a: Vec3, b: Vec3, col: FloatArray) {
        out.add(a.x)
        out.add(a.y)
        out.add(a.z)
        out.add(col[0])
        out.add(col[1])
        out.add(col[2])
        out.add(col[RGBA_ALPHA_INDEX])
        out.add(b.x)
        out.add(b.y)
        out.add(b.z)
        out.add(col[0])
        out.add(col[1])
        out.add(col[2])
        out.add(col[RGBA_ALPHA_INDEX])
    }
}
