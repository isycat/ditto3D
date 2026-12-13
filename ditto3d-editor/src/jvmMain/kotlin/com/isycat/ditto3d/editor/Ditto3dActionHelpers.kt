package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MeshSummary
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit

internal fun Ditto3dDocument.attachMeshTexture(meshId: Long, tex: PbrTextureSet) {
    val existing = texturesByMesh[meshId]
    val alreadyAttached = existing != null && existing.size == 1 && existing[0] === tex &&
        directMeshInputs.any { it.id == meshId && it.materialTextures.size == 1 && it.materialTextures[0] === tex }
    if (!alreadyAttached) {
        val list = listOf(tex)
        texturesByMesh = texturesByMesh + (meshId to list)
        textureRevision++
        val cur = directMeshInputs
        if (cur.isNotEmpty()) {
            directMeshInputs = cur.map { input ->
                if (input.id == meshId) input.copy(materialTextures = list) else input
            }
        }
    }
    requestFastRender()
}

internal fun Ditto3dDocumentActions.recordKernelUndo(label: String, id: Long) {
    doc.undo.record(
        object : Edit {
            override val name: String = label
            override fun apply() {
                doc.context.scope.launch {
                    val next = doc.actor.runOnKernel { scene ->
                        scene.history.redo(id)
                        doc.actor.summarizeSync(scene, id)
                    }
                    applySummary(id, "Redo $label", next, announceOp = true)
                }
            }

            override fun revert() {
                doc.context.scope.launch {
                    val prev = doc.actor.runOnKernel { scene ->
                        scene.history.undo(id)
                        doc.actor.summarizeSync(scene, id)
                    }
                    applySummary(id, "Undo $label", prev, announceOp = true)
                }
            }
        },
    )
}

internal fun Ditto3dDocumentActions.applySummary(id: Long, label: String, summary: MeshSummary, announceOp: Boolean) {
    doc.state = doc.state.withUpdatedObject(id) {
        it.copy(
            location = summary.bounds.center,
            vertexCount = summary.vertexCount,
            triangleCount = summary.triangleCount,
            edgeCount = summary.edgeCount,
            bounds = summary.bounds,
        )
    }
    if (announceOp) doc.announce(label)
    doc.requestRender()
    doc.studio.refreshUvPreview()
}

fun Ditto3dViewActions.toggleShowFps() {
    doc.state = doc.state.copy(
        viewportPrefs = doc.state.viewportPrefs.copy(showFps = !doc.state.viewportPrefs.showFps),
    )
}
