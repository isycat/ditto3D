package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch

internal const val PICK_NDC_DIST = 0.08f

internal data class SubPickSpec(val meshId: Long, val domain: SelectionDomain, val shift: Boolean, val ctrl: Boolean)

internal fun primarySelectedMeshId(doc: Ditto3dDocument): Long? =
    doc.state.activeObjectId?.takeIf { it in doc.state.selectedIds && doc.state.objectById(it)?.isMesh == true }
        ?: doc.state.selectedMeshIds.firstOrNull()

internal suspend fun applySubPick(controller: Ditto3dInteractionController, spec: SubPickSpec, idx: Int) {
    val snap = controller.doc.state
    if (spec.meshId !in snap.selectedIds || snap.activeFeatureDomain != spec.domain) return
    val wasSelected = spec.ctrl && idx >= 0 && controller.doc.input.isSelected(spec.meshId, spec.domain, idx)
    val keepExisting = spec.ctrl || spec.shift
    for (d in SelectionDomain.entries) {
        if (!keepExisting || d != spec.domain) controller.doc.primitives.clearSelection(spec.meshId, d)
    }
    if (idx < 0) {
        if (!keepExisting) controller.lastSubPickAnchor = null
    } else {
        applySubPickSelection(controller, spec, idx, wasSelected)
    }
    controller.doc.enforceKernelSelectionInvariant()
}

private suspend fun applySubPickSelection(controller: Ditto3dInteractionController, spec: SubPickSpec, idx: Int, wasSelected: Boolean) {
    val scene = controller.doc.input
    when {
        spec.ctrl -> {
            val selectNow = !wasSelected
            scene.setSelected(spec.meshId, spec.domain, idx, selectNow)
            if (selectNow) controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        spec.shift -> {
            val anchor = controller.lastSubPickAnchor
            val chained = if (anchor != null && anchor.canChainTo(spec.meshId, spec.domain, idx)) {
                scene.selectShortestPath(spec.meshId, spec.domain, anchor.index, idx)
            } else {
                0
            }
            if (chained <= 0) scene.setSelected(spec.meshId, spec.domain, idx, true)
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        else -> {
            scene.setSelected(spec.meshId, spec.domain, idx, true)
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
    }
}

internal data class SubPickRequest(
    val meshId: Long,
    val domain: SelectionDomain,
    val normX: Float,
    val normY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
    val uvSeamAction: Boolean? = null,
)

internal fun pickSubElement(controller: Ditto3dInteractionController, req: SubPickRequest) {
    val doc = controller.doc
    doc.context.scope.launch {
        if (req.meshId !in doc.state.selectedIds || doc.state.activeFeatureDomain != req.domain) return@launch
        doc.primitives.setMode(req.meshId, MeshMode.Edit)
        val idx = doc.elementForClick(req.meshId, req.domain, req.normX, req.normY)
        applySubPick(controller, SubPickSpec(req.meshId, req.domain, req.shift, req.ctrl), idx)
        if (idx >= 0 && req.uvSeamAction != null) {
            val label = if (req.uvSeamAction) {
                Ditto3dStrings.uvMarkSeam()
            } else {
                Ditto3dStrings.uvClearSeam()
            }
            doc.history.run(label, EditScope.meshAndPaint(req.meshId)) {
                doc.primitives.uv.markSelectedSeams(req.meshId, seam = req.uvSeamAction)
                if (!req.uvSeamAction) doc.syncPaintAfterUvChange(req.meshId)
            }
            doc.announce(label)
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
        doc.requestRender()
    }
}

/** The vertex, edge or face of a mesh that a click takes, or -1. */
internal suspend fun Ditto3dDocument.elementForClick(meshId: Long, domain: SelectionDomain, normX: Float, normY: Float): Int {
    val aspect = viewportAspect()
    if (domain == SelectionDomain.Face) {
        val hit = raycaster.raycastScene(camera.screenRay(normX, normY, aspect).query())
        return hit?.takeIf { it.meshId == meshId }?.hit?.faceIndex ?: -1
    }
    val matrix = camera.viewProjectionMatrix(aspect)
    val near = ElementPick(matrix, normX * 2f - 1f, 1f - normY * 2f, PICK_NDC_DIST, edge = domain == SelectionDomain.Edge)
    return input.pickElementNdc(meshId, near)
}
