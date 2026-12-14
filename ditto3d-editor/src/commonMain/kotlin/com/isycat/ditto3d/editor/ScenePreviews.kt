package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit

internal fun SceneEditorDocument.refreshUvPreview() {
    val id = state.activeObjectId ?: return
    val prefs = state.uvPrefs
    val autoUnwrap = state.macroMode == MacroMode.Uv
    context.scope.launch {
        var preview = readUvPreview(id)
        if (autoUnwrap && preview.first.edgeCount == 0) {
            val angle = (prefs.angleLimitDeg * kotlin.math.PI / 180.0).toFloat()
            primitives.smartProject(id, angle, prefs.islandMargin)
            preview = readUvPreview(id)
        }
        if (state.activeObjectId == id) {
            uvOverlaySnapshot = preview.first
            uvBitmap = preview.second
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
