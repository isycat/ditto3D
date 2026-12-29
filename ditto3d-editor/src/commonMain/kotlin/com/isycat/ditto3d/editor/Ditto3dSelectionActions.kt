package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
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
    val domain = doc.state.activeFeatureDomain
    val meshId = doc.state.activeObjectId?.takeIf { it in doc.state.selectedIds && doc.state.objectById(it)?.isMesh == true }
        ?: doc.state.selectedMeshIds.firstOrNull()
    if (meshId != null && domain != null) {
        val label = when (domain) {
            SelectionDomain.Vertex -> Labels.inputDeleteVertices()
            SelectionDomain.Edge -> Labels.inputDeleteEdges()
            SelectionDomain.Face -> Labels.inputDeleteFaces()
        }
        doc.editGeometry(meshId, label) {
            doc.primitives.setMode(meshId, MeshMode.Edit)
            when (domain) {
                SelectionDomain.Face -> doc.input.deleteSelectedFaces(meshId)
                SelectionDomain.Edge -> doc.input.collapseSelectedEdges(meshId)
                SelectionDomain.Vertex -> doc.input.dissolveSelectedVertices(meshId)
            }
        }
    } else {
        deleteActive()
    }
}

/** Dissolves selected vertices, edges, or faces cleanly in Edit Mode. */
fun Ditto3dDocumentActions.dissolveActive() {
    if (doc.state.macroMode == MacroMode.Uv) return
    val domain = doc.state.activeFeatureDomain ?: return
    val meshId = doc.state.activeObjectId?.takeIf { it in doc.state.selectedIds && doc.state.objectById(it)?.isMesh == true }
        ?: doc.state.selectedMeshIds.firstOrNull()
        ?: return
    val label = when (domain) {
        SelectionDomain.Vertex -> Labels.meshDissolveVertices()
        SelectionDomain.Edge -> Labels.meshDissolveEdges()
        SelectionDomain.Face -> Labels.inputDissolveFaces()
    }
    doc.editGeometry(meshId, label) {
        doc.primitives.setMode(meshId, MeshMode.Edit)
        when (domain) {
            SelectionDomain.Vertex -> doc.input.dissolveSelectedVertices(meshId)
            SelectionDomain.Edge -> doc.input.dissolveSelectedEdges(meshId)
            SelectionDomain.Face -> doc.input.dissolveSelectedFaces(meshId)
        }
    }
}

/** Context-aware Select All (`Ctrl+A`). */
fun Ditto3dDocumentActions.selectAllInContext() {
    val domain = doc.state.activeFeatureDomain
    val meshIds = doc.state.selectedMeshIds
    if (domain != null && meshIds.isNotEmpty()) {
        val inUv = doc.state.macroMode == MacroMode.Uv
        val activeId = doc.state.activeObjectId
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain) return@launch
            val targets = doc.state.selectedMeshIds
            for (meshId in targets) {
                doc.primitives.setMode(meshId, MeshMode.Edit)
                doc.primitives.selectAll(meshId, domain)
            }
            doc.enforceKernelSelectionInvariant()
            if (inUv && activeId != null && activeId in targets) {
                doc.uvOverlaySnapshot = doc.platform.readUvOverlay(activeId)
            }
            doc.requestRender()
        }
        return
    }
    doc.state = doc.state.withSelection(doc.state.order.toSet())
    doc.requestRender()
}

fun Ditto3dDocumentActions.invertSelection() = runSubSelectionOp { id, domain -> doc.input.selectInvert(id, domain) }

fun Ditto3dDocumentActions.growSelection() = runSubSelectionOp { id, domain -> doc.input.selectMore(id, domain) }

fun Ditto3dDocumentActions.shrinkSelection() = runSubSelectionOp { id, domain -> doc.input.selectLess(id, domain) }

fun Ditto3dDocumentActions.copyActive() = doc.copyActive()
fun Ditto3dDocumentActions.pasteClipboard() = doc.pasteClipboard()

private fun Ditto3dDocumentActions.runSubSelectionOp(op: suspend (Long, SelectionDomain) -> Unit) {
    val domain = doc.state.activeFeatureDomain ?: return
    val meshIds = doc.state.selectedMeshIds
    if (meshIds.isEmpty()) return
    val inUv = doc.state.macroMode == MacroMode.Uv
    val activeId = doc.state.activeObjectId
    doc.context.scope.launch {
        if (doc.state.activeFeatureDomain != domain) return@launch
        val targets = doc.state.selectedMeshIds
        for (meshId in targets) {
            doc.primitives.setMode(meshId, MeshMode.Edit)
            op(meshId, domain)
        }
        doc.enforceKernelSelectionInvariant()
        if (inUv && activeId != null && activeId in targets) {
            doc.uvOverlaySnapshot = doc.platform.readUvOverlay(activeId)
        }
        doc.requestRender()
    }
}
