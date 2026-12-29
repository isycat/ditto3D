package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneDocumentState

private const val VIRTUAL_ID_BASE = 1_000_000L

/** Ids for the objects of a scene that are no meshes. None is given out twice, as undo and the bones of a skeleton go by the id. */
internal class VirtualIds {
    private var last = VIRTUAL_ID_BASE

    fun next(state: SceneDocumentState): Long {
        last = maxOf(last, state.objectsById.keys.maxOrNull() ?: 0L) + 1L
        return last
    }
}

internal fun Ditto3dHierarchyOps.commitVirtualState(
    doc: SceneEditorDocument,
    label: String,
    prev: SceneDocumentState,
    next: SceneDocumentState,
) {
    doc.history.commit(label, prev, next)
    doc.announce(label)
    doc.requestRender()
}
