package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.clothFilter
import com.isycat.ditto3d.kernel.dyntopoFloodFill
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.faceSetInitLoose
import com.isycat.ditto3d.kernel.meshFairing
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.multiresAddLevel
import com.isycat.ditto3d.kernel.multiresSwitchLevel
import com.isycat.ditto3d.kernel.revealAll

internal actual suspend fun Ditto3dDocument.clothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int) {
    actor.runOnKernel { it.sculpt.clothFilter(meshId, forceKind, strength, substeps) }
}

internal actual suspend fun Ditto3dDocument.dyntopoFloodFill(meshId: Long, targetEdgeLength: Float, maxPasses: Int) {
    actor.runOnKernel { it.sculpt.dyntopoFloodFill(meshId, targetEdgeLength, maxPasses) }
}

internal actual suspend fun Ditto3dDocument.faceSetFromMasked(meshId: Long, newId: Int) {
    actor.runOnKernel { it.sculpt.faceSetFromMasked(meshId, newId) }
}

internal actual suspend fun Ditto3dDocument.faceSetInitLoose(meshId: Long) {
    actor.runOnKernel { it.sculpt.faceSetInitLoose(meshId) }
}

internal actual suspend fun Ditto3dDocument.meshFairing(meshId: Long, tangencyC1: Boolean, iterations: Int) {
    actor.runOnKernel { it.sculpt.meshFairing(meshId, tangencyC1, iterations) }
}

internal actual suspend fun Ditto3dDocument.meshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int) {
    actor.runOnKernel { it.sculpt.meshFilter(meshId, filterKind, strength, iterations) }
}

internal actual suspend fun Ditto3dDocument.multiresAddLevel(meshId: Long) {
    actor.runOnKernel { it.sculpt.multiresAddLevel(meshId) }
}

internal actual suspend fun Ditto3dDocument.multiresSwitchLevel(meshId: Long, targetLevel: Int) {
    actor.runOnKernel { it.sculpt.multiresSwitchLevel(meshId, targetLevel) }
}

internal actual suspend fun Ditto3dDocument.revealAll(meshId: Long) {
    actor.runOnKernel { it.sculpt.revealAll(meshId) }
}
