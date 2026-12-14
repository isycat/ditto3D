package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.applyTransform(meshId: Long)

internal expect suspend fun Ditto3dDocument.convexHull(meshId: Long)

internal expect suspend fun Ditto3dDocument.setOrigin(meshId: Long, mode: Int)

internal expect suspend fun Ditto3dDocument.snapToSymmetry(meshId: Long, axis: Int = 0, threshold: Float = 0.05f)

internal expect suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int = 1)

internal expect suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int = 0, weldThreshold: Float = 0.001f)

internal expect suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int = 2)
