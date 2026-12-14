package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu
import com.isycat.ditto3d.kernel.SelectionDomain

internal actual suspend fun Ditto3dDocument.selectBoundaryEdges(meshId: Long) {
    actor.sceneMenu("selectBoundaryEdges", meshId)
}

internal actual suspend fun Ditto3dDocument.selectByTrait(meshId: Long, kind: Int, param: Float) {
    actor.sceneMenu("selectByTrait", meshId, kind, param)
}

internal actual suspend fun Ditto3dDocument.selectCheckerDeselect(meshId: Long, domain: SelectionDomain, keepNth: Int, skip: Int) {
    actor.sceneMenu("selectCheckerDeselect", meshId, domain.code, keepNth, skip, 0)
}

internal actual suspend fun Ditto3dDocument.selectCoplanarFaces(meshId: Long, seedFace: Int, maxAngleRad: Float) {
    actor.sceneMenu("selectCoplanarFaces", meshId, seedFace, maxAngleRad)
}

internal actual suspend fun Ditto3dDocument.selectEdgeRing(meshId: Long, startEdge: Int) {
    actor.sceneMenu("selectEdgeRing", meshId, startEdge)
}

internal actual suspend fun Ditto3dDocument.selectFacesBySides(meshId: Long, minSides: Int, maxSides: Int) {
    actor.sceneMenu("selectFacesBySides", meshId, minSides, maxSides)
}

internal actual suspend fun Ditto3dDocument.selectMirror(meshId: Long, domain: SelectionDomain, axis: Int, extend: Boolean) {
    actor.sceneMenu("selectMirror", meshId, domain.code, axis, if (extend) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.weightedNormals(meshId: Long, mode: Int, weightPower: Float) {
    actor.sceneMenu("weightedNormals", meshId, mode, weightPower)
}
