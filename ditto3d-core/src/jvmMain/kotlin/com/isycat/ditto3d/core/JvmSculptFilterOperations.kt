package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.autoMaskFlags
import com.isycat.ditto3d.kernel.clothFilter
import com.isycat.ditto3d.kernel.colorFilter
import com.isycat.ditto3d.kernel.setAutoMaskFlags
import com.isycat.ditto3d.kernel.transferMeshData

internal class JvmSculptFilterOperations(private val actor: JvmSceneActor) : SceneSculptFilterOperations {
    override suspend fun setAutoMaskFlags(meshId: Long, flags: Int): Boolean =
        actor.runOnKernel { it.sculpt.setAutoMaskFlags(meshId, flags) }

    override suspend fun autoMaskFlags(meshId: Long): Int = actor.runOnKernel { it.sculpt.autoMaskFlags(meshId) }

    override suspend fun applyClothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int): Int =
        actor.runOnKernel { it.sculpt.clothFilter(meshId, forceKind, strength, substeps) }

    override suspend fun applyColorFilter(meshId: Long, filterKind: Int, param: ColorFilterParam, strength: Float): Int =
        actor.runOnKernel {
            it.sculpt.colorFilter(meshId, filterKind, floatArrayOf(param.r, param.g, param.b, param.a), strength)
        }

    override suspend fun transferMeshData(sourceId: Long, targetId: Long, flags: Int, maxDistance: Float): Int =
        actor.runOnKernel { it.sculpt.transferMeshData(sourceId, targetId, flags, maxDistance) }
}
