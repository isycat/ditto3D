package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.isSubElement
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Context-aware Delete: deletes selected Paint layer in Paint Mode, sub-elements in Edit Mode, or objects in Object Mode. */
fun Ditto3dDocumentActions.deleteInContext() {
    if (doc.state.macroMode == MacroMode.Uv) {
        doc.runUvAction("clear-seam")
        return
    }
    if (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint) {
        doc.activePaintLayerId?.let { layerId -> doc.paint.removeLayer(layerId) }
        return
    }
    val ctx = doc.state.editContext
    val meshId = doc.state.activeObjectId
    if (meshId != null && ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        val label = when (ctx) {
            EditContext.Vertex -> Labels.inputDeleteVertices()
            EditContext.Edge -> Labels.inputDeleteEdges()
            else -> Labels.inputDeleteFaces()
        }
        doc.editGeometry(meshId, label) {
            doc.primitives.setMode(meshId, MeshMode.Edit)
            when (ctx) {
                EditContext.Face -> doc.input.deleteSelectedFaces(meshId)
                EditContext.Edge -> doc.input.collapseSelectedEdges(meshId)
                else -> doc.input.dissolveSelectedVertices(meshId)
            }
        }
    } else {
        deleteActive()
    }
}

/** Dissolves selected vertices, edges, or faces cleanly in Edit Mode. */
fun Ditto3dDocumentActions.dissolveActive() {
    if (doc.state.macroMode == MacroMode.Uv) return
    val ctx = doc.state.editContext
    val meshId = doc.state.activeObjectId ?: return
    if (ctx !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) return
    val label = when (ctx) {
        EditContext.Vertex -> Labels.meshDissolveVertices()
        EditContext.Edge -> Labels.meshDissolveEdges()
        else -> Labels.inputDissolveFaces()
    }
    doc.editGeometry(meshId, label) {
        doc.primitives.setMode(meshId, MeshMode.Edit)
        when (ctx) {
            EditContext.Vertex -> doc.input.dissolveSelectedVertices(meshId)
            EditContext.Edge -> doc.input.dissolveSelectedEdges(meshId)
            else -> doc.input.dissolveSelectedFaces(meshId)
        }
    }
}

/** Context-aware Select All (`Ctrl+A`). */
fun Ditto3dDocumentActions.selectAllInContext() {
    val ctx = doc.state.editContext
    val activeMeshId = doc.state.activeObjectId?.takeIf { doc.state.objectById(it)?.isMesh == true }
    if (doc.state.macroMode == MacroMode.Uv && activeMeshId != null) {
        val uvCtx = ctx.takeIf { it.isSubElement } ?: EditContext.Edge
        if (uvCtx != ctx) doc.state = doc.state.withEditContext(uvCtx)
        val domain = editDomainOf(uvCtx)
        doc.context.scope.launch {
            doc.primitives.setMode(activeMeshId, MeshMode.Edit)
            clearOtherDomains(doc, activeMeshId, domain)
            doc.primitives.selectAll(activeMeshId, domain)
            doc.uvOverlaySnapshot = doc.platform.readUvOverlay(activeMeshId)
            doc.requestRender()
        }
        return
    }
    if (doc.state.isInMeshSubEdit) {
        val meshIds = selectedMeshIds(doc)
        val domain = editDomainOf(ctx)
        doc.context.scope.launch {
            for (meshId in meshIds) {
                doc.primitives.setMode(meshId, MeshMode.Edit)
                clearOtherDomains(doc, meshId, domain)
                doc.primitives.selectAll(meshId, domain)
            }
            doc.requestRender()
        }
        return
    }
    doc.state = doc.state.withSelection(doc.state.order.toSet())
    doc.requestRender()
}

fun Ditto3dDocumentActions.invertSelection() = runSubSelectionOp { id, domain ->
    clearOtherDomains(doc, id, domain)
    doc.input.selectInvert(id, domain)
}

fun Ditto3dDocumentActions.growSelection() = runSubSelectionOp { id, domain ->
    clearOtherDomains(doc, id, domain)
    doc.input.selectMore(id, domain)
}

fun Ditto3dDocumentActions.shrinkSelection() = runSubSelectionOp { id, domain ->
    clearOtherDomains(doc, id, domain)
    doc.input.selectLess(id, domain)
}

fun Ditto3dDocumentActions.copyActive() = doc.copyActive()
fun Ditto3dDocumentActions.pasteClipboard() = doc.pasteClipboard()

private fun Ditto3dDocumentActions.runSubSelectionOp(op: suspend (Long, SelectionDomain) -> Unit) {
    if (!doc.state.isInMeshSubEdit) return
    val meshIds = selectedMeshIds(doc)
    if (meshIds.isEmpty()) return
    val domain = editDomainOf(doc.state.editContext)
    val inUv = doc.state.macroMode == MacroMode.Uv
    val activeId = doc.state.activeObjectId
    doc.context.scope.launch {
        for (meshId in meshIds) {
            doc.primitives.setMode(meshId, MeshMode.Edit)
            op(meshId, domain)
        }
        if (inUv && activeId != null && activeId in meshIds) {
            doc.uvOverlaySnapshot = doc.platform.readUvOverlay(activeId)
        }
        doc.requestRender()
    }
}

private suspend fun clearOtherDomains(doc: Ditto3dDocument, meshId: Long, activeDomain: SelectionDomain) {
    for (domain in SelectionDomain.entries) {
        if (domain != activeDomain) doc.primitives.clearSelection(meshId, domain)
    }
}

private fun selectedMeshIds(doc: Ditto3dDocument): List<Long> = doc.state.selectedIds
    .ifEmpty { setOfNotNull(doc.state.activeObjectId) }
    .filter { doc.state.objectById(it)?.isMesh == true }

private fun editDomainOf(ctx: EditContext): SelectionDomain = when (ctx) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}
