package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.connectVertexPairs(meshId: Long) {
    actor.sceneMenu("connectVertexPairs", meshId)
}

internal actual suspend fun Ditto3dDocument.edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean) {
    actor.sceneMenu("edgeSlide", meshId, factor, if (clamp) 1 else 0, if (even) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.edgeSplitSelected(meshId: Long) {
    actor.sceneMenu("edgeSplitSelected", meshId)
}

internal actual suspend fun Ditto3dDocument.loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float) {
    actor.sceneMenu("loopCutMulti", meshId, startEdge, cuts, offset)
}

internal actual suspend fun Ditto3dDocument.offsetEdgeLoopSlide(meshId: Long, factor: Float) {
    actor.sceneMenu("offsetEdgeLoopSlide", meshId, factor)
}

internal actual suspend fun Ditto3dDocument.ripSelectedVertices(meshId: Long, ox: Float, oy: Float, oz: Float, fill: Boolean) {
    actor.sceneMenu("ripSelectedVertices", meshId, ox, oy, oz, if (fill) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.shrinkFatten(meshId: Long, distance: Float) {
    actor.sceneMenu("shrinkFatten", meshId, distance)
}

internal actual suspend fun Ditto3dDocument.splitSelection(meshId: Long) {
    actor.sceneMenu("splitSelection", meshId)
}
