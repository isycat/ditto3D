package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.SelectionDomain

internal expect suspend fun Ditto3dDocument.selectBoundaryEdges(meshId: Long)

internal expect suspend fun Ditto3dDocument.selectByTrait(meshId: Long, kind: Int, param: Float = 0f)

internal expect suspend fun Ditto3dDocument.selectCheckerDeselect(meshId: Long, domain: SelectionDomain, keepNth: Int = 1, skip: Int = 1)

internal expect suspend fun Ditto3dDocument.selectCoplanarFaces(meshId: Long, seedFace: Int = 0, maxAngleRad: Float = 0.15f)

internal expect suspend fun Ditto3dDocument.selectEdgeRing(meshId: Long, startEdge: Int = 0)

internal expect suspend fun Ditto3dDocument.selectFacesBySides(meshId: Long, minSides: Int, maxSides: Int)

internal expect suspend fun Ditto3dDocument.selectMirror(meshId: Long, domain: SelectionDomain, axis: Int = 0, extend: Boolean = true)

internal expect suspend fun Ditto3dDocument.weightedNormals(meshId: Long, mode: Int = 2, weightPower: Float = 1.0f)
