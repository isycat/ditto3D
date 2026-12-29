package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.withAddedObjects
import com.isycat.ditto3d.core.withUpdatedObjects
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

internal fun SceneEditorDocument.selectObject(id: Long, additive: Boolean = false) {
    val next = if (additive) state.selectedIds + id else setOf(id)
    state = state.withSelection(next, activeId = id)
    navigation.recordCurrent()
    refreshFaceGroups()
    showLayersOfSelection()
    requestRender()
    refreshUvPreview()
}

internal fun SceneEditorDocument.toggleVisibility(id: Long) {
    val obj = state.objectById(id) ?: return
    val shows = !obj.visible
    history.edit(if (shows) Labels.actionShow() else Labels.actionHide(), EditScope()) {
        state = state.withUpdatedObject(id) { it.copy(visible = shows) }
        if (obj.isMesh) primitives.setVisible(id, shows)
        requestRender()
    }
}

/** Hides or shows objects as one step. */
internal fun SceneEditorDocument.setHidden(ids: Set<Long>, hidden: Boolean) {
    val changed = ids.mapNotNull(state::objectById).filter { it.visible == hidden }
    if (changed.isEmpty()) return
    history.edit(if (hidden) Labels.actionHide() else Labels.actionShow(), EditScope()) {
        state = state.withUpdatedObjects(changed.map { it.id }) { it.copy(visible = !hidden) }
        for (obj in changed) {
            if (obj.isMesh) primitives.setVisible(obj.id, !hidden)
        }
        requestRender()
    }
}

internal fun SceneEditorDocument.duplicateActive() {
    val src = state.activeObject() ?: return
    val label = Labels.objectDuplicate(src.name)
    history.edit(label, EditScope()) { addCopies(listOf(src), label) }
}

/** Shows new objects and selects those of [select], from within an edit. */
internal fun SceneEditorDocument.addObjects(
    added: List<SceneObjectInfo>,
    label: String,
    select: Set<Long> = added.mapTo(LinkedHashSet()) { it.id },
) {
    state = state.withAddedObjects(added).withSelection(select)
    announce(label)
    requestRender()
    refreshUvPreview()
}

internal fun SceneEditorDocument.deleteActive() {
    val existing = state.activeObject() ?: return
    if (refusesEdits(existing)) return
    val label = Labels.objectDelete(existing.name)
    history.edit(label, EditScope()) {
        state = state.withRemovedObject(existing.id)
        if (existing.isMesh) primitives.setVisible(existing.id, false)
        announce(label)
        requestRender()
    }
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
    announceBriefly(Labels.objectCopied(name))
}

/** Pastes copied object(s) from the clipboard as new scene meshes with full undo (`Ctrl+V`). */
internal fun SceneEditorDocument.pasteClipboard() {
    val sources = clipboardIds.mapNotNull { state.objectById(it) }
    if (sources.isEmpty()) return
    val label = if (sources.size ==
        1
    ) {
        Labels.objectPaste(Labels.objectCopyName(sources.first().name))
    } else {
        Labels.objectPasteCount(sources.size)
    }
    history.edit(label, EditScope()) { addCopies(sources, label) }
}

internal fun SceneEditorDocument.refreshFaceGroups() {
    val meshId = state.activeObjectId?.takeIf { state.objectById(it)?.isMesh == true } ?: run {
        faceGroups = emptyList()
        return
    }
    context.scope.launch {
        val groups = primitives.listFaceGroups(meshId)
        if (state.activeObjectId == meshId) faceGroups = groups
    }
}
