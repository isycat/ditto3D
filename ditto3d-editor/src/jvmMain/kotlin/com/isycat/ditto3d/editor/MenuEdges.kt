package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.connectVertexPairs
import com.isycat.ditto3d.kernel.edgeSlide
import com.isycat.ditto3d.kernel.edgeSplitSelected
import com.isycat.ditto3d.kernel.loopCutMulti
import com.isycat.ditto3d.kernel.offsetEdgeLoopSlide
import com.isycat.ditto3d.kernel.ripSelectedVertices
import com.isycat.ditto3d.kernel.shrinkFatten
import com.isycat.ditto3d.kernel.splitSelection

internal actual suspend fun Ditto3dDocument.connectVertexPairs(meshId: Long) {
    actor.runOnKernel { it.edit.connectVertexPairs(meshId) }
}

internal actual suspend fun Ditto3dDocument.edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean) {
    actor.runOnKernel { it.edit.edgeSlide(meshId, factor, clamp, even) }
}

internal actual suspend fun Ditto3dDocument.edgeSplitSelected(meshId: Long) {
    actor.runOnKernel { it.edit.edgeSplitSelected(meshId) }
}

internal actual suspend fun Ditto3dDocument.loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float) {
    actor.runOnKernel { it.edit.loopCutMulti(meshId, startEdge, cuts, offset) }
}

internal actual suspend fun Ditto3dDocument.offsetEdgeLoopSlide(meshId: Long, factor: Float) {
    actor.runOnKernel { it.edit.offsetEdgeLoopSlide(meshId, factor) }
}

internal actual suspend fun Ditto3dDocument.ripSelectedVertices(meshId: Long, ox: Float, oy: Float, oz: Float, fill: Boolean) {
    actor.runOnKernel { it.edit.ripSelectedVertices(meshId, ox, oy, oz, fill) }
}

internal actual suspend fun Ditto3dDocument.shrinkFatten(meshId: Long, distance: Float) {
    actor.runOnKernel { it.edit.shrinkFatten(meshId, distance) }
}

internal actual suspend fun Ditto3dDocument.splitSelection(meshId: Long) {
    actor.runOnKernel { it.edit.splitSelection(meshId) }
}
