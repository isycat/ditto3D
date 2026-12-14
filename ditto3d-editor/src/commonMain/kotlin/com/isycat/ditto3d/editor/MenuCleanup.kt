package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.deleteLoose(meshId: Long)

internal expect suspend fun Ditto3dDocument.fillHoles(meshId: Long, maxSides: Int = 16)

internal expect suspend fun Ditto3dDocument.laplacianSmooth(meshId: Long, lambda: Float = 0.35f, iterations: Int = 3)

internal expect suspend fun Ditto3dDocument.limitedDissolve(meshId: Long, maxAngleRad: Float = 0.087f)

internal expect suspend fun Ditto3dDocument.makePlanarFaces(meshId: Long, factor: Float = 0.7f, iterations: Int = 3)

internal expect suspend fun Ditto3dDocument.mergeAtCenter(meshId: Long)

internal expect suspend fun Ditto3dDocument.mergeByDistance(meshId: Long, threshold: Float = 0.001f)
