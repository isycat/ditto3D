package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.connectVertexPairs(meshId: Long)

internal expect suspend fun Ditto3dDocument.edgeSlide(meshId: Long, factor: Float = 0.25f, clamp: Boolean = true, even: Boolean = false)

internal expect suspend fun Ditto3dDocument.edgeSplitSelected(meshId: Long)

internal expect suspend fun Ditto3dDocument.loopCutMulti(meshId: Long, startEdge: Int = 0, cuts: Int = 1, offset: Float = 0f)

internal expect suspend fun Ditto3dDocument.offsetEdgeLoopSlide(meshId: Long, factor: Float = 0.2f)

internal expect suspend fun Ditto3dDocument.ripSelectedVertices(
    meshId: Long,
    ox: Float = 0f,
    oy: Float = 0.1f,
    oz: Float = 0f,
    fill: Boolean = false,
)

internal expect suspend fun Ditto3dDocument.shrinkFatten(meshId: Long, distance: Float = 0.08f)

internal expect suspend fun Ditto3dDocument.splitSelection(meshId: Long)
