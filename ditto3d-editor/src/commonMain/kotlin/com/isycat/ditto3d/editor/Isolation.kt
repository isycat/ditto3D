package com.isycat.ditto3d.editor

/** Whether everything but what was isolated is still hidden. */
internal val SceneEditorDocument.isIsolating: Boolean
    get() = hiddenByIsolation.isNotEmpty() && hiddenByIsolation.all { state.objectById(it)?.visible != true }

/** Hides everything but the selection, or shows again what that hid. */
internal fun SceneEditorDocument.toggleIsolation() {
    if (isIsolating) {
        val back = hiddenByIsolation
        hiddenByIsolation = emptySet()
        setHidden(back, hidden = false)
        return
    }
    val others = state.order.filter { it !in state.selectedIds && state.objectById(it)?.visible == true }.toSet()
    if (state.selectedIds.isEmpty() || others.isEmpty()) return
    hiddenByIsolation = others
    setHidden(others, hidden = true)
}
