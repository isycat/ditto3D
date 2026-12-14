package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

private const val MASK_THRESHOLD = 0.5f

internal actual suspend fun Ditto3dDocument.clothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int) {
    actor.sceneMenu("clothFilter", meshId, forceKind, strength, substeps)
}

internal actual suspend fun Ditto3dDocument.dyntopoFloodFill(meshId: Long, targetEdgeLength: Float, maxPasses: Int) {
    actor.sceneMenu("dyntopoFloodFill", meshId, targetEdgeLength, maxPasses)
}

internal actual suspend fun Ditto3dDocument.faceSetFromMasked(meshId: Long, newId: Int) {
    actor.sceneMenu("faceSetFromMasked", meshId, MASK_THRESHOLD, newId)
}

internal actual suspend fun Ditto3dDocument.faceSetInitLoose(meshId: Long) {
    actor.sceneMenu("faceSetInitLoose", meshId)
}

internal actual suspend fun Ditto3dDocument.meshFairing(meshId: Long, tangencyC1: Boolean, iterations: Int) {
    actor.sceneMenu("meshFairing", meshId, if (tangencyC1) 1 else 0, iterations)
}

internal actual suspend fun Ditto3dDocument.meshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int) {
    actor.sceneMenu("meshFilter", meshId, filterKind, strength, iterations)
}

internal actual suspend fun Ditto3dDocument.multiresAddLevel(meshId: Long) {
    actor.sceneMenu("multiresAddLevel", meshId)
}

internal actual suspend fun Ditto3dDocument.multiresSwitchLevel(meshId: Long, targetLevel: Int) {
    actor.sceneMenu("multiresSwitchLevel", meshId, targetLevel)
}

internal actual suspend fun Ditto3dDocument.revealAll(meshId: Long) {
    actor.sceneMenu("revealAll", meshId)
}
