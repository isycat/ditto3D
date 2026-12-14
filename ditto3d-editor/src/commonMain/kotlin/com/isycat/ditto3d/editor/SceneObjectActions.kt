package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

internal fun SceneEditorDocument.selectObject(id: Long, additive: Boolean = false) {
    val prev = state.selectedIds
    val next = if (additive) prev + id else setOf(id)
    state = state.withSelection(next, activeId = id)
    clearSubSelectionsForRemoved(prev - next)
    navigation.recordCurrent()
    refreshFaceGroups()
    if (state.toolMode == ModelToolMode.Paint) {
        syncPaintLayers()
    }
    requestRender()
    refreshUvPreview()
}

internal fun SceneEditorDocument.toggleVisibility(id: Long) {
    val obj = state.objectById(id) ?: return
    val nextVisible = !obj.visible
    state = state.withUpdatedObject(id) { it.copy(visible = nextVisible) }
    context.scope.launch {
        if (obj.isMesh) primitives.setVisible(id, nextVisible)
        requestRender()
    }
}

internal fun SceneEditorDocument.toggleLock(id: Long) {
    state = state.withUpdatedObject(id) { it.copy(locked = !it.locked) }
}

internal fun SceneEditorDocument.duplicateActive() {
    val id = state.activeObjectId ?: return
    val src = state.objectById(id) ?: return
    context.scope.launch {
        val copyInfo = duplicateInfo(src)
        undo.perform(
            object : Edit {
                override val name: String = Labels.objectDuplicate(src.name)
                override fun apply() {
                    state = state.withAddedObject(copyInfo, select = true)
                    requestRender()
                }

                override fun revert() {
                    state = state.withRemovedObject(copyInfo.id)
                    requestRender()
                }
            },
        )
        announce(Labels.objectDuplicate(src.name))
    }
}

internal fun SceneEditorDocument.deleteActive() {
    val id = state.activeObjectId ?: return
    val existing = state.objectById(id) ?: return
    undo.perform(
        object : Edit {
            override val name: String = Labels.objectDelete(existing.name)
            override fun apply() {
                state = state.withRemovedObject(id)
                context.scope.launch {
                    if (existing.isMesh) {
                        primitives.setVisible(id, false)
                    }
                    requestRender()
                }
            }

            override fun revert() {
                state = state.withAddedObject(existing, select = true)
                context.scope.launch {
                    if (existing.isMesh) {
                        primitives.setVisible(id, existing.visible)
                    }
                    requestRender()
                }
            }
        },
    )
    announce(Labels.objectDelete(existing.name))
}

internal fun SceneEditorDocument.clearSubSelectionsForRemoved(removedIds: Set<Long>) {
    val meshIds = removedIds.filter { state.objectById(it)?.isMesh == true }
    if (meshIds.isEmpty()) return
    context.scope.launch {
        for (meshId in meshIds) {
            for (domain in SelectionDomain.entries) primitives.clearSelection(meshId, domain)
        }
        requestRender()
    }
}

/** Copies selected object(s) to the document clipboard (`Ctrl+C`). */
internal fun SceneEditorDocument.copyActive() {
    val ids = state.selectedIds.ifEmpty { state.activeObjectId?.let(::setOf).orEmpty() }
    if (ids.isEmpty()) return
    clipboardIds = ids.toList()
    val name = state.objectById(ids.first())?.name ?: Labels.objectItemCount(ids.size)
    announce(Labels.objectCopied(name))
}

/** Pastes copied object(s) from the clipboard as new scene meshes with full undo (`Ctrl+V`). */
internal fun SceneEditorDocument.pasteClipboard() {
    val sources = clipboardIds.mapNotNull { state.objectById(it) }
    if (sources.isEmpty()) return
    context.scope.launch {
        val pasted = sources.map { duplicateInfo(it) }
        val label = if (pasted.size == 1) Labels.objectPaste(pasted.first().name) else Labels.objectPasteCount(pasted.size)
        undo.perform(
            object : Edit {
                override val name: String = label
                override fun apply() {
                    var next = state
                    for (item in pasted) next = next.withAddedObject(item, select = false)
                    state = next.withSelection(pasted.map { it.id }.toSet())
                    requestRender()
                }

                override fun revert() {
                    var next = state
                    for (item in pasted) next = next.withRemovedObject(item.id)
                    state = next
                    requestRender()
                }
            },
        )
        announce(label)
    }
}

private suspend fun SceneEditorDocument.duplicateInfo(src: SceneObjectInfo): SceneObjectInfo {
    val id = primitives.duplicate(src.id)
    val geometry = primitives.objectInfo(id, src.name)
    return src.copy(
        id = id,
        name = Labels.objectCopyName(src.name),
        location = geometry.bounds.center,
        vertexCount = geometry.vertexCount,
        triangleCount = geometry.triangleCount,
        edgeCount = geometry.edgeCount,
        bounds = geometry.bounds,
    )
}

internal fun SceneEditorDocument.refreshFaceGroups() {
    val meshId = state.activeObjectId ?: run {
        faceGroups = emptyList()
        return
    }
    context.scope.launch {
        val groups = primitives.listFaceGroups(meshId)
        if (state.activeObjectId == meshId) faceGroups = groups
    }
}
