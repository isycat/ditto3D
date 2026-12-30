package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

internal fun SceneEditorDocument.selectObjectWithModifiers(hitId: Long, shift: Boolean, ctrl: Boolean) {
    when {
        ctrl -> {
            if (hitId in state.selectedIds) {
                state = state.withSelection(state.selectedIds - hitId)
                clearSubSelectionsForRemoved(setOf(hitId))
                navigation.recordCurrent()
                refreshFaceGroups()
                showLayersOfSelection()
                requestRender()
            } else {
                lastObjectPickAnchor = hitId
                selectObject(hitId, additive = true)
            }
        }
        shift -> {
            val anchor = lastObjectPickAnchor
            val order = state.order.filter { state.objectById(it)?.visible == true }
            val iA = anchor?.let(order::indexOf) ?: -1
            val iB = order.indexOf(hitId)
            val range = if (iA >= 0 && iB >= 0) {
                order.subList(min(iA, iB), max(iA, iB) + 1).toSet()
            } else {
                setOf(hitId)
            }
            lastObjectPickAnchor = hitId
            state = state.withSelection(state.selectedIds + range, activeId = hitId)
            navigation.recordCurrent()
            refreshFaceGroups()
            showLayersOfSelection()
            requestRender()
        }
        else -> {
            lastObjectPickAnchor = hitId
            selectObject(hitId, additive = false)
        }
    }
}

internal fun SceneEditorDocument.pickObjectByRay(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
    val ray = camera.screenRay(normX, normY, viewportAspect())
    context.scope.launch {
        val mesh = raycaster.raycastScene(ray.toQuery())?.meshId?.takeIf { it in state.objectsById }
        val picked = objectForClick(ray, mesh, adds = shift || ctrl)
        if (picked != null) {
            selectObjectWithModifiers(picked, shift, ctrl)
        } else if (!shift && !ctrl) {
            val prev = state.selectedIds
            lastObjectPickAnchor = null
            state = state.withSelection(emptySet())
            clearSubSelectionsForRemoved(prev)
            navigation.recordCurrent()
            requestRender()
        }
    }
}

/**
 * What a click along [ray] takes, where [mesh] is the nearest one there. Bones lie inside their mesh, so a click takes the
 * mesh first and the skeleton with the next one.
 */
internal fun SceneEditorDocument.objectForClick(ray: Ray3, mesh: Long?, adds: Boolean): Long? {
    val meshIsChosen = !adds && mesh != null && state.selectedIds == setOf(mesh)
    return (if (mesh == null || meshIsChosen) skeletonAtRay(ray) else null) ?: mesh
}

internal data class SubPickAnchor(val meshId: Long, val domain: SelectionDomain, val index: Int) {
    fun canChainTo(meshId: Long, domain: SelectionDomain, idx: Int): Boolean =
        this.meshId == meshId && this.domain == domain && this.index != idx
}
