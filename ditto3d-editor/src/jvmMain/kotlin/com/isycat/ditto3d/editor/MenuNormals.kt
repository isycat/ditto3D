package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.flipNormals
import com.isycat.ditto3d.kernel.markSharpByAngle
import com.isycat.ditto3d.kernel.recalculateNormalsInside
import com.isycat.ditto3d.kernel.recalculateNormalsOutside
import com.isycat.ditto3d.kernel.recomputeNormalsFull
import com.isycat.ditto3d.kernel.shadeAutoSmooth
import com.isycat.ditto3d.kernel.shadeFaces
import com.isycat.ditto3d.kernel.smoothNormals
import com.isycat.ditto3d.kernel.spherizeNormals

internal actual suspend fun Ditto3dDocument.flipNormals(meshId: Long) {
    actor.runOnKernel { it.edit.flipNormals(meshId) }
}

internal actual suspend fun Ditto3dDocument.markSharpByAngle(meshId: Long, angleRad: Float) {
    actor.runOnKernel { it.edit.markSharpByAngle(meshId, angleRad) }
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsInside(meshId: Long) {
    actor.runOnKernel { it.edit.recalculateNormalsInside(meshId) }
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsOutside(meshId: Long) {
    actor.runOnKernel { it.edit.recalculateNormalsOutside(meshId) }
}

internal actual suspend fun Ditto3dDocument.recomputeNormalsFull(meshId: Long) {
    actor.runOnKernel { it.edit.recomputeNormalsFull(meshId) }
}

internal actual suspend fun Ditto3dDocument.shadeAutoSmooth(meshId: Long, angleRad: Float) {
    actor.runOnKernel { it.edit.shadeAutoSmooth(meshId, angleRad) }
}

internal actual suspend fun Ditto3dDocument.shadeFaces(meshId: Long, smooth: Boolean) {
    actor.runOnKernel { it.edit.shadeFaces(meshId, smooth) }
}

internal actual suspend fun Ditto3dDocument.smoothNormals(meshId: Long, factor: Float, iterations: Int) {
    actor.runOnKernel { it.edit.smoothNormals(meshId, factor, iterations) }
}

internal actual suspend fun Ditto3dDocument.spherizeNormals(meshId: Long, cx: Float, cy: Float, cz: Float, factor: Float) {
    actor.runOnKernel { it.edit.spherizeNormals(meshId, cx, cy, cz, factor) }
}
