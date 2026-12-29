package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import com.isycat.ditto3d.core.Vec3
import kotlin.math.abs

private const val ON_PLANE_EPS = 1e-5f

/** A plane that shows where it crosses the models: the one mesh [meshId], or all of them. */
data class PlaneCut(val origin: Vec3, val normal: Vec3, val color: Color, val meshId: Long? = null) {
    internal fun crosses(id: Long): Boolean = meshId == null || meshId == id

    internal val ink: Rgba get() = Rgba(color.red, color.green, color.blue, color.alpha)

    /** Where the plane crosses the triangle. One that lies in the plane counts as in front of it. */
    internal fun through(a: Vec3, b: Vec3, c: Vec3): Pair<Vec3, Vec3>? {
        val ha = heightOf(a.x, a.y, a.z)
        val hb = heightOf(b.x, b.y, b.z)
        val hc = heightOf(c.x, c.y, c.z)
        val na = ha < 0f
        val nb = hb < 0f
        val nc = hc < 0f
        if (na == nb && nb == nc) return null
        val ab = na != nb
        val bc = nb != nc
        val first = if (ab) lerpEdge(a, ha, b, hb) else lerpEdge(b, hb, c, hc)
        val second = if (ab && bc) lerpEdge(b, hb, c, hc) else lerpEdge(c, hc, a, ha)
        return first to second
    }

    internal fun heightOf(x: Float, y: Float, z: Float): Float {
        val d = (x - origin.x) * normal.x + (y - origin.y) * normal.y + (z - origin.z) * normal.z
        return if (abs(d) < ON_PLANE_EPS) 0f else d
    }

    private fun lerpEdge(p0: Vec3, h0: Float, p1: Vec3, h1: Float): Vec3 {
        val part = h0 / (h0 - h1)
        return Vec3(
            p0.x + (p1.x - p0.x) * part,
            p0.y + (p1.y - p0.y) * part,
            p0.z + (p1.z - p0.z) * part,
        )
    }
}
