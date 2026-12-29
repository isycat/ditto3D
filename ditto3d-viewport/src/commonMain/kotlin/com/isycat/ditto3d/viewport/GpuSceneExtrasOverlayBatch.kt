package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.Vec3

data class ConstructionOverlayItem(val data: ConstructionData, val selected: Boolean)

private const val POINT_CROSS_SIZE = 0.14f
private const val LINE_ORIGIN_CROSS_SCALE = 0.65f
private const val NORMAL_EPS = 1e-5f
private const val NOT_CHOSEN_ALPHA = 0.6f
private const val INITIAL_FLOATS = 256

/** The lines and points of construction geometry. Planes have no edges, so they show by their glow and by [PlaneCut]. */
internal object GpuSceneExtrasOverlayBatch {
    fun build(construction: List<ConstructionOverlayItem>): FloatArray {
        if (construction.isEmpty()) return FloatArray(0)
        val out = FloatBatch(INITIAL_FLOATS)
        for ((data, selected) in construction) {
            val ink = ViewportPalette.constructing.let { Rgba(it.red, it.green, it.blue, if (selected) 1f else NOT_CHOSEN_ALPHA) }
            when (data) {
                is ConstructionData.Plane -> Unit
                is ConstructionData.Line -> appendLine(out, data, ink)
                is ConstructionData.Point -> appendCrosshair(out, data.position, POINT_CROSS_SIZE, ink)
            }
        }
        return out.toArray()
    }

    private fun appendLine(out: FloatBatch, line: ConstructionData.Line, col: Rgba) {
        val d = line.direction.normalized().takeIf { it.length() > NORMAL_EPS } ?: Vec3.UNIT_Y
        val half = line.halfLength.coerceAtLeast(0.5f)
        val a = line.origin - d * half
        val b = line.origin + d * half
        pushLine(out, a, b, col)
        appendCrosshair(out, line.origin, POINT_CROSS_SIZE * LINE_ORIGIN_CROSS_SCALE, col)
    }

    private fun appendCrosshair(out: FloatBatch, p: Vec3, s: Float, col: Rgba) {
        pushLine(out, p - Vec3(s, 0f, 0f), p + Vec3(s, 0f, 0f), col)
        pushLine(out, p - Vec3(0f, s, 0f), p + Vec3(0f, s, 0f), col)
        pushLine(out, p - Vec3(0f, 0f, s), p + Vec3(0f, 0f, s), col)
    }
}
