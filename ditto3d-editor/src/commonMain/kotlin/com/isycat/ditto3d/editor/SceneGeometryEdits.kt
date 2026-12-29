package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal fun SceneEditorDocument.renameObject(id: Long, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    val existing = state.objectById(id) ?: return
    if (existing.name == trimmed) return
    history.commit("Rename ${existing.name}", state, state.withUpdatedObject(id) { it.copy(name = trimmed) })
}

/** Has the name of the active object typed in the hierarchy, whose groups open to show it. */
internal fun SceneEditorDocument.renameActiveObject() {
    val id = state.activeObjectId ?: return
    generateSequence(state.objectById(id)?.parentId) { state.objectById(it)?.parentId }
        .take(state.order.size)
        .filter { state.objectById(it)?.collapsed == true }
        .toList()
        .forEach { Ditto3dHierarchyOps.toggleCollapsed(this, it) }
    renamedObject = id
}

/** The active object if it can be moved, turned and scaled, which takes a mesh or a skeleton that is not locked. */
private fun SceneEditorDocument.movableObject(): SceneObjectInfo? = state.activeObject()?.takeIf { it.isMovable && !refusesEdits(it) }

/** Sets exact numeric Rotation (degrees X, Y, Z) on the active object around its center. */
internal fun SceneEditorDocument.rotateActiveTo(rxDeg: Float, ryDeg: Float, rzDeg: Float, step: Any? = null) {
    val obj = movableObject() ?: return
    rotateTo(listOf(obj.id), step) { Vec3(rxDeg, ryDeg, rzDeg) }
}

/** Sets exact numeric Scale (X, Y, Z) on the active object around its center. */
internal fun SceneEditorDocument.scaleActiveTo(sx: Float, sy: Float, sz: Float, step: Any? = null) {
    val obj = movableObject() ?: return
    scaleTo(listOf(obj.id), step) { Vec3(sx, sy, sz) }
}

internal fun SceneEditorDocument.translateActiveTo(targetX: Float, targetY: Float, targetZ: Float, step: Any? = null) {
    val obj = movableObject() ?: return
    translateTo(listOf(obj.id), step) { Vec3(targetX, targetY, targetZ) }
}

/** Changes the geometry of a mesh as one undo step, unless the mesh is locked. */
internal fun SceneEditorDocument.editGeometry(
    id: Long,
    label: String,
    announce: Boolean = true,
    merge: Any? = null,
    change: suspend ScenePrimitives.() -> Unit,
) {
    if (state.objectById(id)?.let(::refusesEdits) == true) return
    history.edit(label, EditScope.mesh(id, merge)) {
        primitives.change()
        refreshGeometryAfterEdit(id, if (announce) label else null)
    }
}

/** Reads what follows from the shape of a mesh from the kernel again. Other objects have nothing there. */
internal suspend fun SceneEditorDocument.refreshGeometryAfterEdit(id: Long, label: String? = null) {
    val current = state.objectById(id)?.takeIf { it.isMesh } ?: return
    val info = primitives.objectInfo(id, current.name)
    state = state.withUpdatedObject(id) { it.withShapeOf(info) }
    projectLayers.syncMeshUvGutter(id)
    if (label != null) announce(label)
    if (id == state.activeObjectId && info.triangleCount != current.triangleCount) refreshFaceGroups()
    enforceKernelSelectionInvariant()
    requestRender()
    refreshUvPreview()
}

/** Chooses whether the faces of one material of a mesh show where they are seen from behind. */
internal fun SceneEditorDocument.setHidesBacks(id: Long, slot: Int, hides: Boolean) {
    val label = if (hides) Ditto3dStrings.actionHideBackFaces() else Ditto3dStrings.actionShowBackFaces()
    editGeometry(id, label) { setMaterialHidesBacks(id, slot, hides) }
}
