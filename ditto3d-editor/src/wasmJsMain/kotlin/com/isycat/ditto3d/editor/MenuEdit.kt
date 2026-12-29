package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.applyTransform(meshId: Long) {
    actor.sceneMenu("applyTransform", meshId)
}

internal actual suspend fun Ditto3dDocument.convexHull(meshId: Long) {
    actor.sceneMenu("convexHull", meshId)
}

internal actual suspend fun Ditto3dDocument.setOrigin(meshId: Long, mode: Int) {
    actor.sceneMenu("setOrigin", meshId, mode)
}

internal actual suspend fun Ditto3dDocument.snapToSymmetry(meshId: Long, axis: Int, threshold: Float) {
    actor.sceneMenu("snapToSymmetry", meshId, axis, threshold, 1.0f, 1)
}

internal actual suspend fun Ditto3dDocument.snapToSymmetryWithSymmetry(meshId: Long, symmetry: SymmetrySettings, threshold: Float) {
    actor.sceneMenu(
        "snapToSymmetryEx",
        meshId,
        symmetry.axisMask,
        symmetry.radialAxis,
        symmetry.effectiveRadialCount,
        symmetry.origin.x,
        symmetry.origin.y,
        symmetry.origin.z,
        threshold,
        1.0f,
        1,
    )
}

internal actual suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int) {
    actor.sceneMenu("subdivideSimple", meshId, levels)
}

internal actual suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int, weldThreshold: Float) {
    actor.sceneMenu("symmetrize", meshId, axis, weldThreshold)
}

internal actual suspend fun Ditto3dDocument.symmetrizeWithSymmetry(meshId: Long, symmetry: SymmetrySettings, weldThreshold: Float) {
    actor.sceneMenu(
        "symmetrizeEx",
        meshId,
        symmetry.axisMask,
        symmetry.radialAxis,
        symmetry.effectiveRadialCount,
        symmetry.origin.x,
        symmetry.origin.y,
        symmetry.origin.z,
        weldThreshold,
    )
}

internal actual suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int) {
    actor.sceneMenu("unsubdivide", meshId, iterations)
}
