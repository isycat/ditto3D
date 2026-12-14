package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.bevelEdgesProfile
import com.isycat.ditto3d.kernel.bevelSelectedEdges
import com.isycat.ditto3d.kernel.bevelSelectedVertices
import com.isycat.ditto3d.kernel.extrudeIndividual
import com.isycat.ditto3d.kernel.extrudeManifold
import com.isycat.ditto3d.kernel.extrudeSelectedFaces
import com.isycat.ditto3d.kernel.insetSelectedFaces

internal actual suspend fun Ditto3dDocument.bevelEdgesProfile(meshId: Long, width: Float, segments: Int, profile: Float) {
    actor.runOnKernel { it.edit.bevelEdgesProfile(meshId, width, segments, profile) }
}

internal actual suspend fun Ditto3dDocument.bevelSelectedEdges(meshId: Long, width: Float) {
    actor.runOnKernel { it.edit.bevelSelectedEdges(meshId, width) }
}

internal actual suspend fun Ditto3dDocument.bevelSelectedVertices(meshId: Long, width: Float) {
    actor.runOnKernel { it.edit.bevelSelectedVertices(meshId, width) }
}

internal actual suspend fun Ditto3dDocument.extrudeIndividual(meshId: Long, distance: Float) {
    actor.runOnKernel { it.edit.extrudeIndividual(meshId, distance) }
}

internal actual suspend fun Ditto3dDocument.extrudeManifold(meshId: Long, distance: Float) {
    actor.runOnKernel { it.edit.extrudeManifold(meshId, distance) }
}

internal actual suspend fun Ditto3dDocument.extrudeSelectedFaces(meshId: Long, ox: Float, oy: Float, oz: Float, distance: Float) {
    actor.runOnKernel { it.edit.extrudeSelectedFaces(meshId, ox, oy, oz, distance) }
}

internal actual suspend fun Ditto3dDocument.insetSelectedFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.runOnKernel { it.edit.insetSelectedFaces(meshId, thickness, depth) }
}
