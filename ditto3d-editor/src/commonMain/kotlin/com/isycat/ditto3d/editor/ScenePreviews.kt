package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

internal fun SceneEditorDocument.refreshUvPreview() {
    val id = state.activeObjectId ?: return
    val uvVisible = state.macroMode == MacroMode.Uv || texture2dViewMode != Texture2dViewMode.Hidden
    if (!uvVisible) return
    val prefs = state.uvPrefs
    val autoUnwrap = state.macroMode == MacroMode.Uv
    uvPreviewJob?.cancel()
    uvPreviewJob = context.scope.launch {
        var preview = readUvPreview(id)
        // The unwrap is a step, and a new step would drop what can still be redone.
        if (autoUnwrap && preview.first.edgeCount == 0 && !history.canRedo) {
            val angle = (prefs.angleLimitDeg * kotlin.math.PI / 180.0).toFloat()
            history.edit(Ditto3dStrings.uvSmartProject(), EditScope.mesh(id)) {
                if (projectLayers.lacksUvs(id)) primitives.smartProject(id, angle, prefs.islandMargin)
            }.join()
            preview = readUvPreview(id)
        }
        if (state.activeObjectId == id) {
            uvOverlaySnapshot = preview.first
            if (preview.second != null) uvBitmap = preview.second
        }
    }
}
internal fun SceneEditorDocument.syncWeightHeatmap() {
    val skelId = Ditto3dHierarchyOps.activeSkeletonId(this)
    val meshIds = rigMeshIds(skelId)
    val boneId = skeletonBones.getOrNull(selectedBoneIndex)?.id ?: return
    if (meshIds.isEmpty()) return
    context.scope.launch {
        for (mid in meshIds) primitives.setWeightPreview(mid, boneId)
        requestRender()
    }
}

internal fun SceneEditorDocument.clearWeightHeatmap() {
    val allMeshes = state.order.filter { state.objectById(it)?.isMesh == true }
    if (allMeshes.isEmpty()) return
    context.scope.launch {
        for (mid in allMeshes) primitives.setWeightPreview(mid, -1)
        requestRender()
    }
}
