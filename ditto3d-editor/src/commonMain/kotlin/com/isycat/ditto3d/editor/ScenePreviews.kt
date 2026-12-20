package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Texture2dViewMode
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
        if (autoUnwrap && preview.first.edgeCount == 0) {
            val angle = (prefs.angleLimitDeg * kotlin.math.PI / 180.0).toFloat()
            primitives.smartProject(id, angle, prefs.islandMargin)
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
    val meshIds = Ditto3dHierarchyOps.boundMeshIds(this, skelId)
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
