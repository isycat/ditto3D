package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.clothFilter(meshId: Long, forceKind: Int, strength: Float = 0.12f, substeps: Int = 2)

internal expect suspend fun Ditto3dDocument.dyntopoFloodFill(meshId: Long, targetEdgeLength: Float, maxPasses: Int = 6)

internal expect suspend fun Ditto3dDocument.faceSetFromMasked(meshId: Long, newId: Int = 1)

internal expect suspend fun Ditto3dDocument.faceSetInitLoose(meshId: Long)

internal expect suspend fun Ditto3dDocument.meshFairing(meshId: Long, tangencyC1: Boolean = true, iterations: Int = 4)

internal expect suspend fun Ditto3dDocument.meshFilter(meshId: Long, filterKind: Int, strength: Float = 0.35f, iterations: Int = 3)

internal expect suspend fun Ditto3dDocument.multiresAddLevel(meshId: Long)

internal expect suspend fun Ditto3dDocument.multiresSwitchLevel(meshId: Long, targetLevel: Int)

internal expect suspend fun Ditto3dDocument.revealAll(meshId: Long)
