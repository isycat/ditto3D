package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.viewport.SymmetryPlaneOverlay

internal fun symmetryPlane(snap: SceneDocumentState): SymmetryPlaneOverlay? {
    val activeSym = when (snap.toolMode) {
        ModelToolMode.Sculpt -> snap.brushPrefs.effectiveSymmetry(snap.sceneSymmetry)
        ModelToolMode.Paint -> snap.paintBrush.effectiveSymmetry(snap.sceneSymmetry)
        ModelToolMode.MeshEdit -> snap.sceneSymmetry
    }
    val symExtent = (snap.activeObject()?.bounds?.radius ?: 1.2f).coerceIn(0.6f, 8f) * 1.35f
    return if (snap.macroMode == MacroMode.Model && activeSym.showPlane && activeSym.anyActive) {
        SymmetryPlaneOverlay(
            kind = activeSym.kind,
            mirrorX = activeSym.mirrorX,
            mirrorY = activeSym.mirrorY,
            mirrorZ = activeSym.mirrorZ,
            radialCount = activeSym.radialCount,
            radialAxis = activeSym.radialAxis,
            origin = activeSym.origin,
            extent = symExtent,
            showPlane = true,
        )
    } else {
        null
    }
}
