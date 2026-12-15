package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.maskByCavity(meshId: Long, factor: Float = 1.5f, invert: Boolean = false)

internal expect suspend fun Ditto3dDocument.maskByNormal(meshId: Long, nx: Float = 0f, ny: Float = 1f, nz: Float = 0f, power: Float = 2f)

internal expect suspend fun Ditto3dDocument.maskClear(meshId: Long)

internal expect suspend fun Ditto3dDocument.maskExtract(meshId: Long, threshold: Float = 0.5f, thickness: Float = 0.06f): Long

internal expect suspend fun Ditto3dDocument.maskInvert(meshId: Long)

internal expect suspend fun Ditto3dDocument.maskSharpen(meshId: Long, contrast: Float = 1.5f)

internal expect suspend fun Ditto3dDocument.maskSlice(meshId: Long, threshold: Float = 0.5f)

internal expect suspend fun Ditto3dDocument.maskSmooth(meshId: Long, iterations: Int = 3)

internal expect suspend fun Ditto3dDocument.maskGrowShrink(meshId: Long, grow: Boolean, iterations: Int = 1)

internal expect suspend fun Ditto3dDocument.setMaskEnabled(meshId: Long, enabled: Boolean)
