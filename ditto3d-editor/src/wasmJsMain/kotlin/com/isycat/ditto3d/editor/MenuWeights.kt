package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu

private const val WEIGHT_SMOOTH_FACTOR = 0.5f

internal actual suspend fun Ditto3dDocument.weightClearGroup(meshId: Long, group: Short, autoNormalize: Boolean) {
    actor.sceneMenu("weightClearGroup", meshId, group, if (autoNormalize) 1 else 0)
}

internal actual suspend fun Ditto3dDocument.weightLimitTotal(meshId: Long, maxInfluences: Int) {
    actor.sceneMenu("weightLimitTotal", meshId, maxInfluences)
}

internal actual suspend fun Ditto3dDocument.weightNormalizeAll(meshId: Long) {
    actor.sceneMenu("weightNormalizeAll", meshId, -1)
}

internal actual suspend fun Ditto3dDocument.weightSmooth(meshId: Long, group: Short) {
    actor.sceneMenu("weightSmooth", meshId, group, WEIGHT_SMOOTH_FACTOR, 2, 0f)
}
