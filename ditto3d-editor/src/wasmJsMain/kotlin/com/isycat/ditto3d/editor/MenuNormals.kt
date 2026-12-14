package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.flipNormals(meshId: Long) {
    actor.sceneMenu("flipNormals", meshId)
}

internal actual suspend fun Ditto3dDocument.markSharpByAngle(meshId: Long, angleRad: Float) {
    actor.sceneMenu("markSharpByAngle", meshId, angleRad)
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsInside(meshId: Long) {
    actor.sceneMenu("recalculateNormalsInside", meshId)
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsOutside(meshId: Long) {
    actor.sceneMenu("recalculateNormalsOutside", meshId)
}

internal actual suspend fun Ditto3dDocument.recomputeNormalsFull(meshId: Long) {
    actor.sceneMenu("recomputeNormalsFull", meshId)
}

internal actual suspend fun Ditto3dDocument.shadeAutoSmooth(meshId: Long, angleRad: Float) {
    actor.sceneMenu("shadeAutoSmooth", meshId, angleRad)
}

internal actual suspend fun Ditto3dDocument.shadeFaces(meshId: Long, smooth: Boolean) {
    actor.sceneMenu("shadeFaces", meshId, if (smooth) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.smoothNormals(meshId: Long, factor: Float, iterations: Int) {
    actor.sceneMenu("smoothNormals", meshId, factor, iterations)
}

internal actual suspend fun Ditto3dDocument.spherizeNormals(meshId: Long, cx: Float, cy: Float, cz: Float, factor: Float) {
    actor.sceneMenu("spherizeNormals", meshId, cx, cy, cz, factor)
}
