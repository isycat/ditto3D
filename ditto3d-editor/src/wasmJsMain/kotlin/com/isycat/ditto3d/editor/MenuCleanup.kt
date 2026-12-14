package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.deleteLoose(meshId: Long) {
    actor.sceneMenu("deleteLoose", meshId)
}

internal actual suspend fun Ditto3dDocument.fillHoles(meshId: Long, maxSides: Int) {
    actor.sceneMenu("fillHoles", meshId, maxSides)
}

internal actual suspend fun Ditto3dDocument.laplacianSmooth(meshId: Long, lambda: Float, iterations: Int) {
    actor.sceneMenu("laplacianSmooth", meshId, lambda, iterations, 1)
}

internal actual suspend fun Ditto3dDocument.limitedDissolve(meshId: Long, maxAngleRad: Float) {
    actor.sceneMenu("limitedDissolve", meshId, maxAngleRad)
}

internal actual suspend fun Ditto3dDocument.makePlanarFaces(meshId: Long, factor: Float, iterations: Int) {
    actor.sceneMenu("makePlanarFaces", meshId, factor, iterations)
}

internal actual suspend fun Ditto3dDocument.mergeAtCenter(meshId: Long) {
    actor.sceneMenu("mergeAtCenter", meshId)
}

internal actual suspend fun Ditto3dDocument.mergeByDistance(meshId: Long, threshold: Float) {
    actor.sceneMenu("mergeByDistance", meshId, threshold)
}
