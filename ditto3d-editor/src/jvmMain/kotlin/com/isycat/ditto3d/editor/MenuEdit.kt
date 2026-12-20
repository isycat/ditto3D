@file:JvmName("MenuEditJvmKt")

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SymmetrySettings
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
    val mask = 1 shl axis.coerceIn(0, 2)
    actor.runOnKernel { it.edit.snapToSymmetry(meshId, axisMask = mask, threshold = threshold) }
}

internal actual suspend fun Ditto3dDocument.snapToSymmetryWithSymmetry(meshId: Long, symmetry: SymmetrySettings, threshold: Float) {
    actor.runOnKernel {
        it.edit.snapToSymmetry(
            meshId = meshId,
            axisMask = symmetry.axisMask,
            radialAxis = symmetry.radialAxis,
            radialCount = symmetry.effectiveRadialCount,
            originX = symmetry.origin.x,
            originY = symmetry.origin.y,
            originZ = symmetry.origin.z,
            threshold = threshold,
        )
    }
}

internal actual suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int) {
    actor.runOnKernel { it.edit.subdivideSimple(meshId, levels) }
}

internal actual suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int, weldThreshold: Float) {
    val mask = 1 shl axis.coerceIn(0, 2)
    actor.runOnKernel { it.edit.symmetrize(meshId, axisMask = mask, weldThreshold = weldThreshold) }
}

internal actual suspend fun Ditto3dDocument.symmetrizeWithSymmetry(meshId: Long, symmetry: SymmetrySettings, weldThreshold: Float) {
    actor.runOnKernel {
        it.edit.symmetrize(
            meshId = meshId,
            axisMask = symmetry.axisMask,
            radialAxis = symmetry.radialAxis,
            radialCount = symmetry.effectiveRadialCount,
            originX = symmetry.origin.x,
            originY = symmetry.origin.y,
            originZ = symmetry.origin.z,
            weldThreshold = weldThreshold,
        )
    }
}

internal actual suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int) {
    actor.runOnKernel { it.edit.unsubdivide(meshId, iterations) }
}
