package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Whether an object is locked. Says so if it is, for an edit that somebody has just tried. */
internal fun SceneEditorDocument.refusesEdits(obj: SceneObjectInfo): Boolean {
    if (obj.locked) notice(Labels.objectLocked(obj.name))
    return obj.locked
}

internal fun SceneEditorDocument.toggleLock(id: Long) {
    val locks = state.objectById(id)?.locked == false
    history.commit(
        if (locks) Labels.actionLock() else Labels.actionUnlock(),
        state,
        state.withUpdatedObject(id) { it.copy(locked = locks) },
    )
}

/** Why commands that work on the active mesh can't run now. Empty where that isn't known. */
internal fun SceneEditorDocument.whyMenusAreOff(): String = when {
    state.macroMode != MacroMode.Rig -> state.whyMeshMenusAreOff()
    skeletonBones.isEmpty() -> Labels.offNoBones()
    else -> Labels.offNoMesh()
}

private fun SceneDocumentState.whyMeshMenusAreOff(): String {
    val active = activeObject()
    return when {
        active == null || !active.isMesh -> Labels.offNoMesh()
        active.locked -> Labels.offLocked()
        !isInMeshSubEdit -> Labels.offNoParts()
        else -> ""
    }
}

/** Why a [command] of the Boolean menu can't run now. */
internal fun SceneDocumentState.whyBooleanIsOff(command: MenuItem): String {
    val active = activeObject()
    return when {
        active == null || !active.isMesh || active.locked -> whyMeshMenusAreOff()
        command.label in listOf(Labels.meshPlaneSplitBothHalves(), Labels.meshKeepPositive(), Labels.meshKeepNegative()) ->
            Labels.meshAddOrSelectAConstructionPlaneFirst()
        command.label == Labels.meshDrillHoleAlongLine() -> Labels.meshAddOrSelectAConstructionLineFirst()
        else -> Labels.offOneMesh()
    }
}
