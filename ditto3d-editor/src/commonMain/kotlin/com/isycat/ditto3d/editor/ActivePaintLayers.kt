package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

internal suspend fun ScenePaintLayers.unwrap(meshId: Long) {
    doc.primitives.smartProject(meshId, ScenePaintLayers.SMART_ANGLE_RAD, ScenePaintLayers.SMART_MARGIN)
    doc.refreshGeometryAfterEdit(meshId)
}

/**
 * Gives a set its first layers, and its mesh UVs if it has none, and tells whether it has layers now. The unwrap is an undo step, so it
 * waits for the first change of the paint while there is anything to redo.
 */
internal suspend fun ScenePaintLayers.createLayers(set: PaintSet): Boolean {
    val history = doc.history
    if (history.inGesture) return false
    val meshId = set.mesh
    if (lacksUvs(meshId)) {
        if (history.canRedo) return false
        history.run(Ditto3dStrings.uvSmartProject(), EditScope.mesh(meshId)) { if (lacksUvs(meshId)) unwrap(meshId) }
    }
    history.unrecorded { ensureLayers(set) }
    return true
}

/** Shows the layers of the active mesh in the panel. With [create], they are made if there are none yet. */
internal fun ScenePaintLayers.syncActiveMeshLayers(create: Boolean = true) {
    syncLayersJob?.cancel()
    val set = doc.activePaintSet ?: return showLayers(emptyList())
    syncLayersJob = doc.context.scope.launch {
        if (!hasLayers(set) && !(create && createLayers(set))) {
            if (doc.activePaintSet == set) showLayers(emptyList())
            return@launch
        }
        val snapshot = if (isBare(set)) readStack(set) else null
        val layers = snapshot?.first ?: readLayers(set)
        val strength = heightStrength(set)
        if (doc.activePaintSet != set) return@launch
        showLayers(layers)
        doc.heightStrength = strength
        if (snapshot != null && isBare(set)) attachTexture(set, snapshot.second)
    }
}

private fun ScenePaintLayers.isBare(set: PaintSet): Boolean = texturesOf(set)?.hasAny != true

/** Shows [layers]. If the selected layer is not among them, the topmost one that can be painted on is selected. */
private fun ScenePaintLayers.showLayers(layers: List<MaterialLayerItem>) {
    doc.materialLayers = layers
    if (layers.isEmpty()) doc.heightStrength = DEFAULT_HEIGHT_STRENGTH
    if (layers.any { it.id == doc.activePaintLayerId }) return
    doc.activePaintLayerId = (layers.lastOrNull { it.kind == "Paint" } ?: layers.lastOrNull())?.id
}

/** Shows other layers in the panel. Their ids start from 1 in every set, so those of one set would name other layers of the next. */
internal fun SceneEditorDocument.forgetPaintLayers(create: Boolean = false) {
    materialLayers = emptyList()
    heightStrength = DEFAULT_HEIGHT_STRENGTH
    activePaintLayerId = null
    selectedPaintLayerIds = emptySet()
    syncPaintLayers(create)
}

/** Shows the paint layers of a mesh that the user has just made active, which gets its first ones in Paint mode. */
internal fun SceneEditorDocument.showLayersOfSelection() {
    if (state.toolMode == ModelToolMode.Paint) syncPaintLayers()
}

/** Whether the panel can go on showing the same layers when [next] becomes the active object in place of this one. */
internal fun SceneObjectInfo?.showsLayersOf(next: SceneObjectInfo?): Boolean {
    if (this?.id != next?.id) return false
    return this == null || next == null || paintsLike(next)
}
