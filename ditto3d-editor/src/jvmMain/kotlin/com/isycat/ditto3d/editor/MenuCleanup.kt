package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.deleteLoose
import com.isycat.ditto3d.kernel.fillHoles
import com.isycat.ditto3d.kernel.laplacianSmooth
import com.isycat.ditto3d.kernel.limitedDissolve
import com.isycat.ditto3d.kernel.makePlanarFaces
import com.isycat.ditto3d.kernel.mergeAtCenter
import com.isycat.ditto3d.kernel.mergeByDistance

internal actual suspend fun Ditto3dDocument.deleteLoose(meshId: Long) {
    actor.runOnKernel { it.edit.deleteLoose(meshId) }
}

internal actual suspend fun Ditto3dDocument.fillHoles(meshId: Long, maxSides: Int) {
    actor.runOnKernel { it.edit.fillHoles(meshId, maxSides) }
}

internal actual suspend fun Ditto3dDocument.laplacianSmooth(meshId: Long, lambda: Float, iterations: Int) {
    actor.runOnKernel { it.edit.laplacianSmooth(meshId, lambda, iterations) }
}

internal actual suspend fun Ditto3dDocument.limitedDissolve(meshId: Long, maxAngleRad: Float) {
    actor.runOnKernel { it.edit.limitedDissolve(meshId, maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.makePlanarFaces(meshId: Long, factor: Float, iterations: Int) {
    actor.runOnKernel { it.edit.makePlanarFaces(meshId, factor, iterations) }
}

internal actual suspend fun Ditto3dDocument.mergeAtCenter(meshId: Long) {
    actor.runOnKernel { it.edit.mergeAtCenter(meshId) }
}

internal actual suspend fun Ditto3dDocument.mergeByDistance(meshId: Long, threshold: Float) {
    actor.runOnKernel { it.edit.mergeByDistance(meshId, threshold) }
}
