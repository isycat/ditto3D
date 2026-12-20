package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneMultiresOperations
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

internal const val REBUILD_MAX_LEVELS = 6

internal fun SceneEditorDocument.subdivideMultires(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnSubdivide()) { addLevel(meshId) }
}

internal fun SceneEditorDocument.rebuildMultires(meshId: Long) {
    context.scope.launch {
        val rebuilt = primitives.multires.rebuildSubdivisions(meshId, REBUILD_MAX_LEVELS)
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId)
        val msg = if (rebuilt > 0) {
            "Rebuilt $rebuilt subdivision level${if (rebuilt == 1) "" else "s"}"
        } else {
            "No quad subdivision levels to rebuild"
        }
        announce(msg)
    }
}

internal fun SceneEditorDocument.conformMultiresBase(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnConformBase()) { conformBase(meshId) }
}

internal fun SceneEditorDocument.applyMultiresBase(meshId: Long) {
    runMultiresAction(meshId, Ditto3dStrings.multiresBtnApplyBase()) { applyBase(meshId) }
}

internal fun SceneEditorDocument.switchMultiresLevel(meshId: Long, targetLevel: Int) {
    val info = activeMultiresInfo
    val clamped = targetLevel.coerceIn(0, info.maxLevel)
    if (clamped == info.activeLevel) return
    activeMultiresInfo = info.copy(activeLevel = clamped)
    val label = if (clamped == 0) Ditto3dStrings.multiresLevelBase() else Ditto3dStrings.multiresLevelItem(level = clamped)
    context.scope.launch {
        primitives.multires.switchLevel(meshId, clamped)
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId, label)
    }
}

internal fun SceneEditorDocument.runMultiresAction(meshId: Long, label: String, op: suspend SceneMultiresOperations.() -> Unit) {
    context.scope.launch {
        primitives.multires.op()
        activeMultiresInfo = primitives.multires.info(meshId)
        refreshGeometryAfterEdit(meshId)
        announce(label)
    }
}
