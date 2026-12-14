package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.flipNormals(meshId: Long)

internal expect suspend fun Ditto3dDocument.markSharpByAngle(meshId: Long, angleRad: Float)

internal expect suspend fun Ditto3dDocument.recalculateNormalsInside(meshId: Long)

internal expect suspend fun Ditto3dDocument.recalculateNormalsOutside(meshId: Long)

internal expect suspend fun Ditto3dDocument.recomputeNormalsFull(meshId: Long)

internal expect suspend fun Ditto3dDocument.shadeAutoSmooth(meshId: Long, angleRad: Float)

internal expect suspend fun Ditto3dDocument.shadeFaces(meshId: Long, smooth: Boolean)

internal expect suspend fun Ditto3dDocument.smoothNormals(meshId: Long, factor: Float = 0.5f, iterations: Int = 2)

internal expect suspend fun Ditto3dDocument.spherizeNormals(meshId: Long, cx: Float, cy: Float, cz: Float, factor: Float = 1.0f)
