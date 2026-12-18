@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_mesh_transfer_data
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_cloth_step
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_color_filter
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_get_auto_mask
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_set_auto_mask

internal class NativeSculptFilterOperations(private val actor: NativeSceneActor) : SceneSculptFilterOperations {
    override suspend fun setAutoMaskFlags(meshId: Long, flags: Int): Boolean =
        actor.runOnKernel { dm_sculpt_set_auto_mask(it, meshId.toULong(), flags.toUInt()) != 0 }

    override suspend fun autoMaskFlags(meshId: Long): Int = actor.runOnKernel { dm_sculpt_get_auto_mask(it, meshId.toULong()).toInt() }

    override suspend fun applyClothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int): Int = actor.runOnKernel {
        dm_sculpt_cloth_step(
            it,
            meshId.toULong(),
            forceKind.toUInt(),
            0f,
            0f,
            0f,
            0f,
            -1f,
            0f,
            0f,
            strength,
            substeps.toUInt(),
        ).toInt()
    }

    override suspend fun applyColorFilter(meshId: Long, filterKind: Int, param: ColorFilterParam, strength: Float): Int =
        actor.runOnKernel {
            dm_sculpt_color_filter(
                it,
                meshId.toULong(),
                filterKind.toUInt(),
                param.r,
                param.g,
                param.b,
                param.a,
                strength,
            ).toInt()
        }

    override suspend fun transferMeshData(sourceId: Long, targetId: Long, flags: Int, maxDistance: Float): Int = actor.runOnKernel {
        dm_mesh_transfer_data(it, sourceId.toULong(), targetId.toULong(), flags.toUInt(), maxDistance).toInt()
    }
}
