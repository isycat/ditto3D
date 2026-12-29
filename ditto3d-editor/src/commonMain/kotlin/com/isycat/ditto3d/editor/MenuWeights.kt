package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.weightClearGroup(meshId: Long, group: Short, autoNormalize: Boolean = false)

internal expect suspend fun Ditto3dDocument.weightLimitTotal(meshId: Long, maxInfluences: Int = 4)

internal expect suspend fun Ditto3dDocument.weightNormalizeAll(meshId: Long)

internal expect suspend fun Ditto3dDocument.weightSmooth(meshId: Long, group: Short = 0)
