package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.maskByCavity
import com.isycat.ditto3d.kernel.maskByNormal
import com.isycat.ditto3d.kernel.maskClear
import com.isycat.ditto3d.kernel.maskExtract
import com.isycat.ditto3d.kernel.maskGrowShrink
import com.isycat.ditto3d.kernel.maskInvert
import com.isycat.ditto3d.kernel.maskSharpen
import com.isycat.ditto3d.kernel.maskSlice
import com.isycat.ditto3d.kernel.maskSmooth
import com.isycat.ditto3d.kernel.setMaskEnabled

internal actual suspend fun Ditto3dDocument.maskByCavity(meshId: Long, factor: Float, invert: Boolean) {
    actor.runOnKernel { it.sculpt.maskByCavity(meshId, factor, invert) }
}

internal actual suspend fun Ditto3dDocument.maskByNormal(meshId: Long, nx: Float, ny: Float, nz: Float, power: Float) {
    actor.runOnKernel { it.sculpt.maskByNormal(meshId, nx, ny, nz, power) }
}

internal actual suspend fun Ditto3dDocument.maskClear(meshId: Long) {
    actor.runOnKernel { it.sculpt.maskClear(meshId) }
}

internal actual suspend fun Ditto3dDocument.maskExtract(meshId: Long, threshold: Float, thickness: Float): Long =
    actor.runOnKernel { it.sculpt.maskExtract(meshId, threshold, thickness) }

internal actual suspend fun Ditto3dDocument.maskInvert(meshId: Long) {
    actor.runOnKernel { it.sculpt.maskInvert(meshId) }
}

internal actual suspend fun Ditto3dDocument.maskSharpen(meshId: Long, contrast: Float) {
    actor.runOnKernel { it.sculpt.maskSharpen(meshId, contrast) }
}

internal actual suspend fun Ditto3dDocument.maskSlice(meshId: Long, threshold: Float) {
    actor.runOnKernel { it.sculpt.maskSlice(meshId, threshold) }
}

internal actual suspend fun Ditto3dDocument.maskSmooth(meshId: Long, iterations: Int) {
    actor.runOnKernel { it.sculpt.maskSmooth(meshId, iterations) }
}

internal actual suspend fun Ditto3dDocument.maskGrowShrink(meshId: Long, grow: Boolean, iterations: Int) {
    actor.runOnKernel { it.sculpt.maskGrowShrink(meshId, grow, iterations) }
}

internal actual suspend fun Ditto3dDocument.setMaskEnabled(meshId: Long, enabled: Boolean) {
    actor.runOnKernel { it.sculpt.setMaskEnabled(meshId, enabled) }
}
