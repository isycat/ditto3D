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
        val heights = floatArrayOf(heightOf(a), heightOf(b), heightOf(c))
        if (heights.all { it >= 0f } || heights.all { it < 0f }) return null
        val corners = arrayOf(a, b, c)
        val ends = corners.indices.mapNotNull { at ->
            val next = (at + 1) % corners.size
            if ((heights[at] < 0f) == (heights[next] < 0f)) return@mapNotNull null
            val part = heights[at] / (heights[at] - heights[next])
            corners[at] + (corners[next] - corners[at]) * part
        }
        return ends[0] to ends[1]
    }

    private fun heightOf(point: Vec3): Float = (point - origin).dot(normal).let { if (abs(it) < ON_PLANE_EPS) 0f else it }
}
