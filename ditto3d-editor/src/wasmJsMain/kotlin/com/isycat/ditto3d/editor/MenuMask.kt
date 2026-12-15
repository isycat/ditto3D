package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

internal actual suspend fun Ditto3dDocument.maskByCavity(meshId: Long, factor: Float, invert: Boolean) {
    actor.sceneMenu("maskByCavity", meshId, factor, if (invert) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.maskByNormal(meshId: Long, nx: Float, ny: Float, nz: Float, power: Float) {
    actor.sceneMenu("maskByNormal", meshId, nx, ny, nz, power)
}

internal actual suspend fun Ditto3dDocument.maskClear(meshId: Long) {
    actor.sceneMenu("maskClear", meshId)
}

internal actual suspend fun Ditto3dDocument.maskExtract(meshId: Long, threshold: Float, thickness: Float): Long =
    actor.sceneMenu("maskExtract", meshId, threshold, thickness).toLong()

internal actual suspend fun Ditto3dDocument.maskInvert(meshId: Long) {
    actor.sceneMenu("maskInvert", meshId)
}

internal actual suspend fun Ditto3dDocument.maskSharpen(meshId: Long, contrast: Float) {
    actor.sceneMenu("maskSharpen", meshId, contrast)
}

internal actual suspend fun Ditto3dDocument.maskSlice(meshId: Long, threshold: Float) {
    actor.sceneMenu("maskSlice", meshId, threshold)
}

internal actual suspend fun Ditto3dDocument.maskSmooth(meshId: Long, iterations: Int) {
    actor.sceneMenu("maskSmooth", meshId, iterations)
}

internal actual suspend fun Ditto3dDocument.maskGrowShrink(meshId: Long, grow: Boolean, iterations: Int) {
    actor.sceneMenu("maskGrowShrink", meshId, if (grow) 1 else 0, iterations)
}

internal actual suspend fun Ditto3dDocument.setMaskEnabled(meshId: Long, enabled: Boolean) {
    actor.sceneMenu("setMaskEnabled", meshId, if (enabled) 1 else 0)
}
