@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_by_cavity
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_by_normal
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_clear
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_extract
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_grow_shrink
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_invert
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_sharpen
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_slice
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_smooth
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_set_mask_enabled

internal actual suspend fun Ditto3dDocument.maskByCavity(meshId: Long, factor: Float, invert: Boolean) {
    actor.runOnKernel { dm_sculpt_mask_by_cavity(it, meshId.toULong(), factor, if (invert) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.maskByNormal(meshId: Long, nx: Float, ny: Float, nz: Float, power: Float) {
    actor.runOnKernel { dm_sculpt_mask_by_normal(it, meshId.toULong(), nx, ny, nz, power) }
}

internal actual suspend fun Ditto3dDocument.maskClear(meshId: Long) {
    actor.runOnKernel { dm_sculpt_mask_clear(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.maskExtract(meshId: Long, threshold: Float, thickness: Float): Long =
    actor.runOnKernel { dm_sculpt_mask_extract(it, meshId.toULong(), threshold, thickness).toLong() }

internal actual suspend fun Ditto3dDocument.maskInvert(meshId: Long) {
    actor.runOnKernel { dm_sculpt_mask_invert(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.maskSharpen(meshId: Long, contrast: Float) {
    actor.runOnKernel { dm_sculpt_mask_sharpen(it, meshId.toULong(), contrast) }
}

internal actual suspend fun Ditto3dDocument.maskSlice(meshId: Long, threshold: Float) {
    actor.runOnKernel { dm_sculpt_mask_slice(it, meshId.toULong(), threshold) }
}

internal actual suspend fun Ditto3dDocument.maskSmooth(meshId: Long, iterations: Int) {
    actor.runOnKernel { dm_sculpt_mask_smooth(it, meshId.toULong(), iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.maskGrowShrink(meshId: Long, grow: Boolean, iterations: Int) {
    actor.runOnKernel { dm_sculpt_mask_grow_shrink(it, meshId.toULong(), if (grow) 1u else 0u, iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.setMaskEnabled(meshId: Long, enabled: Boolean) {
    actor.runOnKernel { dm_sculpt_set_mask_enabled(it, meshId.toULong(), if (enabled) 1u else 0u) }
}
