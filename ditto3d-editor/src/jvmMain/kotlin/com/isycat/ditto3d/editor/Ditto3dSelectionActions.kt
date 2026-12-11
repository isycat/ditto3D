package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.collapseSelectedEdges
import com.isycat.ditto3d.kernel.deleteSelectedFaces
import com.isycat.ditto3d.kernel.dissolveSelectedEdges
import com.isycat.ditto3d.kernel.dissolveSelectedFaces
import com.isycat.ditto3d.kernel.dissolveSelectedVertices
import com.isycat.ditto3d.kernel.selectBox
import com.isycat.ditto3d.kernel.selectInvert
import com.isycat.ditto3d.kernel.selectLess
import com.isycat.ditto3d.kernel.selectMore
import com.isycat.ditto3d.viewport.toSnapshot
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit

/** Context-aware Delete: deletes selected Paint layer in Paint Mode, sub-elements in Edit Mode, or objects in Object Mode. */
fun Ditto3dDocumentActions.deleteInContext() {
    if (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint) {
        doc.activePaintLayerId?.let { layerId -> doc.paint.removeLayer(layerId) }
        return
    }
    val ctx = doc.state.editContext
    val id = doc.state.activeObjectId
    if (id != null && ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        runMeshModifier("Delete ${ctx.name}s") { scene, meshId ->
            scene.setMode(meshId, MeshMode.Edit)
            when (ctx) {
                EditContext.Face -> scene.edit.deleteSelectedFaces(meshId)
                EditContext.Edge -> scene.edit.collapseSelectedEdges(meshId)
                else -> scene.edit.dissolveSelectedVertices(meshId)
            }
        }
    } else {
        deleteActive()
    }
}

/** Dissolves selected vertices, edges, or faces cleanly in Edit Mode. */
fun Ditto3dDocumentActions.dissolveActive() {
    val ctx = doc.state.editContext
    if (doc.state.activeObjectId == null) return
    if (ctx !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) return
    runMeshModifier("Dissolve ${ctx.name}s") { scene, meshId ->
        scene.setMode(meshId, MeshMode.Edit)
        when (ctx) {
            EditContext.Vertex -> scene.edit.dissolveSelectedVertices(meshId)
            EditContext.Edge -> scene.edit.dissolveSelectedEdges(meshId)
            else -> scene.edit.dissolveSelectedFaces(meshId)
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
            val snap = doc.actor.runOnKernel { scene ->
                scene.setMode(id, MeshMode.Edit)
                scene.edit.selectAll(id, domain)
                scene.uv.selectBox(
                    id,
                    -UV_SELECT_ALL_BOUND,
                    -UV_SELECT_ALL_BOUND,
                    UV_SELECT_ALL_BOUND,
                    UV_SELECT_ALL_BOUND,
                    SelectionOp.Replace,
                )
                scene.surface.syncUvOverlay(id).toSnapshot()
            }
            doc.uvOverlaySnapshot = snap
            doc.requestRender()
        }
        return
    }
    if (id != null && ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        val domain = editDomainOf(ctx)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.setMode(id, MeshMode.Edit)
                scene.edit.selectAll(id, domain)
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
        doc.actor.runOnKernel { scene ->
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectInvert(id, domain)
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
        doc.actor.runOnKernel { scene ->
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectMore(id, domain)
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
        doc.actor.runOnKernel { scene ->
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectLess(id, domain)
        }
        doc.requestRender()
    }
}

/** Copies selected object(s) to the document clipboard (`Ctrl+C`). */
fun Ditto3dDocumentActions.copyActive() {
    val ids = doc.state.selectedIds.ifEmpty { doc.state.activeObjectId?.let(::setOf).orEmpty() }
    if (ids.isEmpty()) return
    doc.clipboardIds = ids.toList()
    val name = doc.state.objectById(ids.first())?.name ?: "${ids.size} items"
    doc.announce("Copied $name")
}

/** Pastes copied object(s) from the clipboard as new scene meshes with full undo (`Ctrl+V`). */
fun Ditto3dDocumentActions.pasteClipboard() {
    val sources = doc.clipboardIds.mapNotNull { doc.state.objectById(it) }
    if (sources.isEmpty()) return
    doc.context.scope.launch {
        val pasted = doc.actor.runOnKernel { scene ->
            sources.map { src ->
                val newId = scene.duplicateMesh(src.id)
                val summary = doc.actor.summarizeSync(scene, newId)
                src.copy(
                    id = newId,
                    name = "${src.name} Copy",
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
        }
        val label = if (pasted.size == 1) "Paste ${pasted.first().name}" else "Paste ${pasted.size} Objects"
        doc.undo.perform(
            object : Edit {
                override val name: String = label
                override fun apply() {
                    var next = doc.state
                    for (item in pasted) next = next.withAddedObject(item, select = false)
                    doc.state = next.withSelection(pasted.map { it.id }.toSet())
                    doc.requestRender()
                }

                override fun revert() {
                    var next = doc.state
                    for (item in pasted) next = next.withRemovedObject(item.id)
                    doc.state = next
                    doc.requestRender()
                }
            },
        )
        doc.announce(label)
    }
}

private const val UV_SELECT_ALL_BOUND = 1e6f

private fun editDomainOf(ctx: EditContext): SelectionDomain = when (ctx) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}
