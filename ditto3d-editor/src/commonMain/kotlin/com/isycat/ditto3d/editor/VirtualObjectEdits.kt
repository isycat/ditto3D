package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneDocumentState
import toolkit.ui.model.Edit

private const val VIRTUAL_ID_BASE = 1_000_000L

internal fun Ditto3dHierarchyOps.nextVirtualObjectId(state: SceneDocumentState): Long =
    (state.objectsById.keys.maxOrNull() ?: 0L).coerceAtLeast(VIRTUAL_ID_BASE) + 1L

internal fun Ditto3dHierarchyOps.commitVirtualState(
    doc: SceneEditorDocument,
    label: String,
    prev: SceneDocumentState,
    next: SceneDocumentState,
) {
    doc.state = next
    doc.undo.record(
        object : Edit {
            override val name: String = label
            override fun apply() {
                doc.state = next
                doc.requestRender()
            }

            override fun revert() {
                doc.state = prev
                doc.requestRender()
            }
        },
    )
    doc.announce(label)
    doc.requestRender()
}
