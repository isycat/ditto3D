package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SymmetrySettings

private const val DEFAULT_SYMMETRY_SNAP_THRESHOLD = 0.05f
private const val DEFAULT_SYMMETRY_WELD_THRESHOLD = 0.001f

internal expect suspend fun Ditto3dDocument.applyTransform(meshId: Long)

internal expect suspend fun Ditto3dDocument.convexHull(meshId: Long)

internal expect suspend fun Ditto3dDocument.setOrigin(meshId: Long, mode: Int)

internal expect suspend fun Ditto3dDocument.snapToSymmetry(meshId: Long, axis: Int = 0, threshold: Float = DEFAULT_SYMMETRY_SNAP_THRESHOLD)

internal expect suspend fun Ditto3dDocument.snapToSymmetryWithSymmetry(
    meshId: Long,
    symmetry: SymmetrySettings,
    threshold: Float = DEFAULT_SYMMETRY_SNAP_THRESHOLD,
)

internal expect suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int = 1)

internal expect suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int = 0, weldThreshold: Float = DEFAULT_SYMMETRY_WELD_THRESHOLD)

internal expect suspend fun Ditto3dDocument.symmetrizeWithSymmetry(
    meshId: Long,
    symmetry: SymmetrySettings,
    weldThreshold: Float = DEFAULT_SYMMETRY_WELD_THRESHOLD,
)

internal expect suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int = 2)
