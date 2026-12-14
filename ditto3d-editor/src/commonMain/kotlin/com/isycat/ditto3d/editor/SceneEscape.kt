package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode

/** Strict single-level Escape stack: cancel drag -> return to Select gizmo -> clear selection -> exit sub-edit. */
fun Ditto3dDocument.handleEscape(): Boolean {
    if (interaction.cancelActiveDrag()) return true
    if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit && state.gizmoMode != GizmoMode.Select) {
        view.setGizmoMode(GizmoMode.Select)
        return true
    }
    if (state.selectedIds.isNotEmpty() && state.editContext in setOf(EditContext.Object, EditContext.Scene)) {
        state = state.withSelection(emptySet())
        requestRender()
        return true
    }
    if (state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        view.setEditContext(EditContext.Object)
        return true
    }
    return false
}

fun Ditto3dDocumentActions.renameObject(id: Long, newName: String) = doc.renameObject(id, newName)
