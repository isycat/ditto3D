package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.BrushKind

class Ditto3dDocumentActions internal constructor(internal val doc: Ditto3dDocument) {
    fun loadInitialPrimitive(kind: String = "cube") = doc.loadInitialPrimitive(kind)
    fun addPrimitive(kind: String) = doc.addPrimitive(kind)

    fun ingestCadTessellation(input: CadTessellationInput) = doc.ingestCadTessellation(input)

    fun selectObject(id: Long, additive: Boolean = false) = doc.selectObject(id, additive)
    fun toggleVisibility(id: Long) = doc.toggleVisibility(id)
    fun toggleLock(id: Long) = doc.toggleLock(id)

    fun translateActiveTo(targetX: Float, targetY: Float, targetZ: Float) = doc.translateActiveTo(targetX, targetY, targetZ)

    fun duplicateActive() = doc.duplicateActive()
    fun deleteActive() = doc.deleteActive()
}

class Ditto3dStudioActions internal constructor(internal val doc: Ditto3dDocument) {
    fun setToolMode(mode: ModelToolMode) = doc.setSceneToolMode(mode)
    fun setMacroMode(mode: MacroMode) = doc.setSceneMacroMode(mode)

    fun toggleEditSculptMode() {
        val next = if (doc.state.toolMode == ModelToolMode.Sculpt) ModelToolMode.MeshEdit else ModelToolMode.Sculpt
        setToolMode(next)
    }

    fun selectBrush(kind: BrushKind) {
        doc.activeBrush = kind
        if (doc.state.toolMode != ModelToolMode.Sculpt || doc.state.macroMode != MacroMode.Model) {
            setToolMode(ModelToolMode.Sculpt)
        }
    }

    fun runUvAction(action: String) = doc.runUvAction(action)
    fun refreshUvPreview() = doc.refreshUvPreview()
}
