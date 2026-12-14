package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.selectBoundaryEdges
import com.isycat.ditto3d.kernel.selectByTrait
import com.isycat.ditto3d.kernel.selectCheckerDeselect
import com.isycat.ditto3d.kernel.selectCoplanarFaces
import com.isycat.ditto3d.kernel.selectEdgeRing
import com.isycat.ditto3d.kernel.selectFacesBySides
import com.isycat.ditto3d.kernel.selectMirror
import com.isycat.ditto3d.kernel.weightedNormals

internal actual suspend fun Ditto3dDocument.selectBoundaryEdges(meshId: Long) {
    actor.runOnKernel { it.edit.selectBoundaryEdges(meshId) }
}

internal actual suspend fun Ditto3dDocument.selectByTrait(meshId: Long, kind: Int, param: Float) {
    actor.runOnKernel { it.edit.selectByTrait(meshId, kind, param) }
}

internal actual suspend fun Ditto3dDocument.selectCheckerDeselect(meshId: Long, domain: SelectionDomain, keepNth: Int, skip: Int) {
    actor.runOnKernel { it.edit.selectCheckerDeselect(meshId, domain, keepNth, skip) }
}

internal actual suspend fun Ditto3dDocument.selectCoplanarFaces(meshId: Long, seedFace: Int, maxAngleRad: Float) {
    actor.runOnKernel { it.edit.selectCoplanarFaces(meshId, seedFace, maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.selectEdgeRing(meshId: Long, startEdge: Int) {
    actor.runOnKernel { it.edit.selectEdgeRing(meshId, startEdge) }
}

internal actual suspend fun Ditto3dDocument.selectFacesBySides(meshId: Long, minSides: Int, maxSides: Int) {
    actor.runOnKernel { it.edit.selectFacesBySides(meshId, minSides, maxSides) }
}

internal actual suspend fun Ditto3dDocument.selectMirror(meshId: Long, domain: SelectionDomain, axis: Int, extend: Boolean) {
    actor.runOnKernel { it.edit.selectMirror(meshId, domain, axis, extend) }
}

internal actual suspend fun Ditto3dDocument.weightedNormals(meshId: Long, mode: Int, weightPower: Float) {
    actor.runOnKernel { it.edit.weightedNormals(meshId, mode, weightPower) }
}
