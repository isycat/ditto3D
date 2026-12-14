package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.applyTransform
import com.isycat.ditto3d.kernel.convexHull
import com.isycat.ditto3d.kernel.setOrigin
import com.isycat.ditto3d.kernel.snapToSymmetry
import com.isycat.ditto3d.kernel.subdivideSimple
import com.isycat.ditto3d.kernel.symmetrize
import com.isycat.ditto3d.kernel.unsubdivide

internal actual suspend fun Ditto3dDocument.applyTransform(meshId: Long) {
    actor.runOnKernel { it.edit.applyTransform(meshId) }
}

internal actual suspend fun Ditto3dDocument.convexHull(meshId: Long) {
    actor.runOnKernel { it.edit.convexHull(meshId) }
}

internal actual suspend fun Ditto3dDocument.setOrigin(meshId: Long, mode: Int) {
    actor.runOnKernel { it.edit.setOrigin(meshId, mode) }
}

internal actual suspend fun Ditto3dDocument.snapToSymmetry(meshId: Long, axis: Int, threshold: Float) {
    actor.runOnKernel { it.edit.snapToSymmetry(meshId, axis, threshold) }
}

internal actual suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int) {
    actor.runOnKernel { it.edit.subdivideSimple(meshId, levels) }
}

internal actual suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int, weldThreshold: Float) {
    actor.runOnKernel { it.edit.symmetrize(meshId, axis, weldThreshold) }
}

internal actual suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int) {
    actor.runOnKernel { it.edit.unsubdivide(meshId, iterations) }
}
