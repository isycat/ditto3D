package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

/**
 * Adds a modifier and opens its settings, whose Cancel leaves it out again. A Shrinkwrap that is added while quads are
 * drawn on the mesh follows their reference surface.
 */
internal fun Ditto3dDocument.addAndEditModifier(meshId: Long, kind: ObjectModifierKind) {
    val drawnOver = if (retopoSession.meshId == meshId) Ditto3dRetopoTool.resolveTargetId(this, meshId) else 0L
    val item = newObjectModifier(meshId, kind, targetMeshId = drawnOver)
    val edit = ModifierEdit(meshId, item.uid, before = null)
    openEditTool(edit)
    editModifiers(EditScope.liveMesh(meshId, edit), Ditto3dStrings.modAdd(), change = { it + item }) { appendModifier(meshId, item) }
}

/** Opens the settings of a modifier, or with null closes those that are open. What was set there stays. */
internal fun Ditto3dDocument.editModifier(meshId: Long, uid: Long?) {
    val item = objectModifiers[meshId].orEmpty().firstOrNull { it.uid == uid }
    if (item == null) closeEditTool() else openEditTool(ModifierEdit(meshId, item.uid, before = item))
}

internal fun SceneEditorDocument.editedModifier(edit: ModifierEdit): ObjectModifierItem? =
    objectModifiers[edit.meshId].orEmpty().firstOrNull { it.uid == edit.uid }

/** Closes the settings of a modifier and puts back what they were. One that was only being added goes. */
internal fun SceneEditorDocument.cancelModifierEdit(edit: ModifierEdit) {
    editTool = null
    context.scope.launch {
        if (history.discard(edit)) return@launch
        // Something else was done since, which keeps the step.
        val now = editedModifier(edit) ?: return@launch
        when (edit.before) {
            null -> removeObjectModifier(edit.meshId, edit.uid)
            now -> Unit
            else -> updateObjectModifier(edit.meshId, edit.uid) { edit.before }
        }
    }
}
