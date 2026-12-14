package com.isycat.ditto3d.editor

internal expect suspend fun Ditto3dDocument.bevelEdgesProfile(meshId: Long, width: Float = 0.08f, segments: Int = 3, profile: Float = 0.5f)

internal expect suspend fun Ditto3dDocument.bevelSelectedEdges(meshId: Long, width: Float = 0.08f)

internal expect suspend fun Ditto3dDocument.bevelSelectedVertices(meshId: Long, width: Float = 0.08f)

internal expect suspend fun Ditto3dDocument.extrudeIndividual(meshId: Long, distance: Float = 0.2f)

internal expect suspend fun Ditto3dDocument.extrudeManifold(meshId: Long, distance: Float = 0.2f)

internal expect suspend fun Ditto3dDocument.extrudeSelectedFaces(meshId: Long, ox: Float, oy: Float, oz: Float, distance: Float)

internal expect suspend fun Ditto3dDocument.insetSelectedFaces(meshId: Long, thickness: Float = 0.12f, depth: Float = 0f)
