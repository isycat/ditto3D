@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_weight_clear_group
import com.isycat.ditto3d.kernel.cinterop.dm_weight_limit_total
import com.isycat.ditto3d.kernel.cinterop.dm_weight_normalize_all
import com.isycat.ditto3d.kernel.cinterop.dm_weight_smooth

private const val WEIGHT_SMOOTH_FACTOR = 0.5f
private const val WEIGHT_SMOOTH_ITERS = 2u

internal actual suspend fun Ditto3dDocument.weightClearGroup(meshId: Long, group: Short, autoNormalize: Boolean) {
    actor.runOnKernel { dm_weight_clear_group(it, meshId.toULong(), group.toUShort(), if (autoNormalize) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.weightLimitTotal(meshId: Long, maxInfluences: Int) {
    actor.runOnKernel { dm_weight_limit_total(it, meshId.toULong(), maxInfluences.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.weightNormalizeAll(meshId: Long) {
    actor.runOnKernel { dm_weight_normalize_all(it, meshId.toULong(), -1) }
}

internal actual suspend fun Ditto3dDocument.weightSmooth(meshId: Long, group: Short) {
    actor.runOnKernel { dm_weight_smooth(it, meshId.toULong(), group.toUShort(), WEIGHT_SMOOTH_FACTOR, WEIGHT_SMOOTH_ITERS, 0f) }
}
