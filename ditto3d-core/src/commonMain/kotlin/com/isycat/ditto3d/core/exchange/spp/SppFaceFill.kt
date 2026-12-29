package com.isycat.ditto3d.core.exchange.spp

/**
 * One use of the tool that fills whole faces: everything that is seen in a rectangle of the view, or at a click, gets one value. Which
 * faces that are is worked out when they are asked for.
 */
internal class SppFaceFill private constructor(private val hit: SppObject, val color: FloatArray) {
    /** Whether whole connected parts of the model are filled, and not only the triangles themselves. */
    private val fillsParts = hit.int("granularity") == WHOLE_PARTS

    /** Tells for each triangle whether it is filled. */
    fun facesOf(surface: SppSurface): BooleanArray {
        val found = BooleanArray(surface.triangles.count)
        val toModel = hit.floats("projViewInvMatrix")?.takeIf { it.size == MATRIX && it.all(Float::isFinite) } ?: return found
        val copy = hit.floats("duplicateMatrix")
            ?.takeIf { it.size == MATRIX && it.all(Float::isFinite) && (hit.int("duplicateCount") ?: 0) > 0 }
        listOfNotNull(
            StrokeCamera.ofInverse(toModel),
            copy?.let {
                StrokeCamera.ofInverse(toModel, it)
            },
        ).forEach { mark(surface, it, found) }
        if (fillsParts) {
            val parts = surface.triangles.parts
            val filled = found.indices.filter { found[it] }.mapTo(HashSet()) { parts[it] }
            for (triangle in found.indices) found[triangle] = parts[triangle] in filled
        }
        return found
    }

    private fun mark(surface: SppSurface, camera: StrokeCamera, found: BooleanArray) {
        val click = corner("position")
        if (click != null && hit.flag("paintThrough") != true) {
            camera.hit(surface, click.first, click.second)?.let { found[it.triangle] = true }
            return
        }
        val one = click ?: corner("position0") ?: return
        val other = click ?: corner("position1") ?: return
        val rectangle = ViewRectangle(
            minOf(one.first, other.first),
            minOf(one.second, other.second),
            maxOf(one.first, other.first),
            maxOf(one.second, other.second),
        )
        val clipper = camera.clipper(rectangle)
        val triangles = surface.triangles
        val positions = triangles.positions
        val corners = triangles.corners
        for (triangle in found.indices) {
            if (!found[triangle]) {
                val base = triangle * CORNERS
                if (clipper.seesTriangle(positions, corners[base], corners[base + 1], corners[base + 2])) {
                    found[triangle] = true
                }
            }
        }
    }

    private fun corner(field: String): Pair<Float, Float>? =
        hit.floats(field)?.takeIf { it.size >= 2 && it.all(Float::isFinite) }?.let { it[0] to it[1] }

    companion object {
        private const val WHOLE_PARTS = 2
        private const val MATRIX = 16
        private const val CORNERS = 3

        /** All that the step [action] fills, where a later one takes the place of an earlier one. */
        fun allOf(action: SppObject): List<SppFaceFill> = action.children("hits").filter { it.isInView }.map { hit ->
            SppFaceFill(hit, hit.floats("color")?.takeIf { it.isNotEmpty() && it.all(Float::isFinite) } ?: floatArrayOf(0f))
        }
    }
}
