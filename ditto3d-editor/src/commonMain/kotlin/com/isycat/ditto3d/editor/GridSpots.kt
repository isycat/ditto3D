package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.isEffectivelyVisible
import kotlin.math.hypot

/**
 * The circles on the ground that the grid shows in: one around each visible mesh, sized by that mesh alone. They are gathered again only when an
 * object changes, so frames in which only the camera moves get the same array and cost nothing.
 */
internal class GridSpots(private val doc: SceneEditorDocument) {
    private class Gathered(val objects: Map<Long, SceneObjectInfo>, val order: List<Long>, val moved: Vec3?, val circles: FloatArray) {
        fun isFrom(state: SceneDocumentState, moved: Vec3?) = objects === state.objectsById && order === state.order && this.moved == moved
    }

    private var last: Gathered? = null

    /** Three numbers a circle, x, z and radius, or null if the grid is not to keep to the objects. */
    fun of(state: SceneDocumentState): FloatArray? {
        if (!Ditto3dPreferencesPages.viewportPrefs.dynamicGrid) return null
        val moved = draggedBy(state)
        val before = last
        if (before?.isFrom(state, moved) == true) return before.circles
        val circles = gather(state, moved).let { if (before != null && it.contentEquals(before.circles)) before.circles else it }
        last = Gathered(state.objectsById, state.order, moved, circles)
        return circles
    }

    /** How far a handle has moved the active object and what goes with it so far. Its bounds follow when the drag ends. */
    private fun draggedBy(state: SceneDocumentState): Vec3? {
        val at = doc.liveGizmoOrigin
        if (at == null || state.gizmoMode != GizmoMode.Move || state.handlesMoveParts) return null
        return state.middleOfSelection(doc.bonesBySkeletonId)?.let { at - it }
    }

    private fun gather(state: SceneDocumentState, moved: Vec3?): FloatArray {
        val shown = state.order.mapNotNull { id -> state.objectsById[id]?.takeIf { it.isMesh && state.isEffectivelyVisible(id) } }
        if (shown.isEmpty()) return floatArrayOf(0f, 0f, SPOT_PER_RADIUS)
        val circles = FloatArray(shown.size * NUMBERS)
        val dragged = doc.handleDrag?.rig?.meshes ?: listOfNotNull(state.activeObjectId)
        shown.forEachIndexed { index, obj ->
            val shift = moved?.takeIf { obj.id in dragged } ?: Vec3.ZERO
            val size = obj.bounds.size
            // What stands upright on a point takes no ground, but still gets a grid to stand on.
            val radius = (hypot(size.x, size.z) / 2).takeIf { it > 0f } ?: (size.y / 2).takeIf { it > 0f } ?: 1f
            circles[index * NUMBERS] = obj.bounds.center.x + shift.x
            circles[index * NUMBERS + 1] = obj.bounds.center.z + shift.z
            circles[index * NUMBERS + 2] = radius * SPOT_PER_RADIUS
        }
        return circles
    }

    private companion object {
        const val NUMBERS = 3

        /** How much wider the grid is than the object it is around. */
        const val SPOT_PER_RADIUS = 4f
    }
}
