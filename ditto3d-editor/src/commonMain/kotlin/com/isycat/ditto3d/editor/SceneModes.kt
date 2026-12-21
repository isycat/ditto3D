package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.ActiveToolState
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.isSubElement
import com.isycat.ditto3d.kernel.MeshMode
import kotlinx.coroutines.launch

internal fun SceneEditorDocument.setSceneMacroMode(mode: MacroMode) {
    val leavingRigWeight = state.macroMode == MacroMode.Rig && mode != MacroMode.Rig && rigSubMode == RigSubMode.WeightPaint
    activeActionTool = null
    clearHoverCursor()
    val nextEditCtx = if (mode == MacroMode.Uv && !state.editContext.isSubElement && state.canSubEdit) {
        EditContext.Edge
    } else {
        state.editContext
    }
    state = state.copy(macroMode = mode, editContext = nextEditCtx)
    navigation.recordCurrent()
    if (leavingRigWeight) {
        clearWeightHeatmap()
    } else if (mode == MacroMode.Rig && rigSubMode == RigSubMode.WeightPaint) {
        syncWeightHeatmap()
    }
    val meshMode = resolveMeshModeFor(mode, state.toolMode, state.editContext)
    syncSceneModesAndRender(meshMode, refreshUv = mode == MacroMode.Uv)
}

internal fun SceneEditorDocument.setSceneToolMode(mode: ModelToolMode) {
    activeActionTool = null
    clearHoverCursor()
    val tool = when (mode) {
        ModelToolMode.Sculpt -> ActiveToolState(kind = ActiveToolKind.SculptDraw)
        ModelToolMode.Paint -> ActiveToolState(kind = ActiveToolKind.PaintBrush)
        ModelToolMode.MeshEdit -> ActiveToolState()
    }
    state = state.copy(macroMode = MacroMode.Model, toolMode = mode, activeTool = tool)
    navigation.recordCurrent()
    if (mode == ModelToolMode.Paint) {
        syncPaintLayers()
    }
    val meshMode = resolveMeshModeFor(MacroMode.Model, mode, state.editContext)
    syncSceneModesAndRender(meshMode, refreshUv = false)
}

private const val MAX_UV_EDIT_TOPO_TRIS = 100_000

private fun SceneEditorDocument.resolveMeshModeFor(macro: MacroMode, tool: ModelToolMode, ctx: EditContext): MeshMode = when {
    macro == MacroMode.Uv -> {
        val heavy = (state.activeObject()?.triangleCount ?: 0) > MAX_UV_EDIT_TOPO_TRIS
        if (heavy || !state.canSubEdit) MeshMode.Object else MeshMode.Edit
    }
    macro != MacroMode.Model -> MeshMode.Object
    tool == ModelToolMode.Sculpt -> MeshMode.Sculpt
    tool == ModelToolMode.Paint -> MeshMode.Paint
    ctx.isSubElement -> MeshMode.Edit
    else -> MeshMode.Object
}

private fun SceneEditorDocument.syncSceneModesAndRender(meshMode: MeshMode, refreshUv: Boolean) {
    val ids = state.order.filter { state.objectById(it)?.isMesh == true }
    if (ids.isEmpty()) {
        requestRender()
        return
    }
    val selectedMeshes = state.selectedMeshIds.toSet()
    context.scope.launch {
        for (id in ids) {
            val targetMode = if (meshMode == MeshMode.Edit && id !in selectedMeshes) MeshMode.Object else meshMode
            primitives.setMode(id, targetMode)
        }
        enforceKernelSelectionInvariant()
        if (refreshUv) refreshUvPreview()
        requestRender()
    }
}
