package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.weightClearGroup
import com.isycat.ditto3d.kernel.weightLimitTotal
import com.isycat.ditto3d.kernel.weightNormalizeAll
import com.isycat.ditto3d.kernel.weightSmooth

internal actual suspend fun Ditto3dDocument.weightClearGroup(meshId: Long, group: Short, autoNormalize: Boolean) {
    actor.runOnKernel { it.edit.weightClearGroup(meshId, group, autoNormalize) }
}

internal actual suspend fun Ditto3dDocument.weightLimitTotal(meshId: Long, maxInfluences: Int) {
    actor.runOnKernel { it.edit.weightLimitTotal(meshId, maxInfluences) }
}

internal actual suspend fun Ditto3dDocument.weightNormalizeAll(meshId: Long) {
    actor.runOnKernel { it.edit.weightNormalizeAll(meshId) }
}

internal actual suspend fun Ditto3dDocument.weightSmooth(meshId: Long, group: Short) {
    actor.runOnKernel { it.edit.weightSmooth(meshId, group) }
}
