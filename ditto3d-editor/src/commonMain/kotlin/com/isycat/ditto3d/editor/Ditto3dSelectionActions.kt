package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.UvSelectionBox
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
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
    val id = doc.state.activeObjectId
    if (doc.state.macroMode == MacroMode.Uv && id != null) {
        val uvCtx = ctx.takeIf { it in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) } ?: EditContext.Face
        val domain = editDomainOf(uvCtx)
        doc.context.scope.launch {
            val snap = run {
                doc.primitives.setMode(id, MeshMode.Edit)
                doc.primitives.selectAll(id, domain)
                doc.primitives.uv.selectBox(
                    id,
                    UvSelectionBox(-UV_SELECT_ALL_BOUND, -UV_SELECT_ALL_BOUND, UV_SELECT_ALL_BOUND, UV_SELECT_ALL_BOUND),
                    SelectionOp.Replace,
                )
                doc.platform.readUvOverlay(id)
            }
            doc.uvOverlaySnapshot = snap
            doc.requestRender()
        }
        return
    }
    if (id != null && ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        val domain = editDomainOf(ctx)
        doc.context.scope.launch {
            run {
                doc.primitives.setMode(id, MeshMode.Edit)
                doc.primitives.selectAll(id, domain)
            }
            doc.requestRender()
        }
    } else {
        doc.state = doc.state.withSelection(doc.state.order.toSet())
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.invertSelection() {
    val ctx = doc.state.editContext
    val id = doc.state.activeObjectId ?: return
    if (ctx !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) return
    val domain = editDomainOf(ctx)
    doc.context.scope.launch {
        run {
            doc.primitives.setMode(id, MeshMode.Edit)
            doc.input.selectInvert(id, domain)
        }
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.growSelection() {
    val ctx = doc.state.editContext
    val id = doc.state.activeObjectId ?: return
    if (ctx !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) return
    val domain = editDomainOf(ctx)
    doc.context.scope.launch {
        run {
            doc.primitives.setMode(id, MeshMode.Edit)
            doc.input.selectMore(id, domain)
        }
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.shrinkSelection() {
    val ctx = doc.state.editContext
    val id = doc.state.activeObjectId ?: return
    if (ctx !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) return
    val domain = editDomainOf(ctx)
    doc.context.scope.launch {
        run {
            doc.primitives.setMode(id, MeshMode.Edit)
            doc.input.selectLess(id, domain)
        }
        doc.requestRender()
    }
}

fun Ditto3dDocumentActions.copyActive() = doc.copyActive()
fun Ditto3dDocumentActions.pasteClipboard() = doc.pasteClipboard()

private const val UV_SELECT_ALL_BOUND = 1e6f

private fun editDomainOf(ctx: EditContext): SelectionDomain = when (ctx) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}
