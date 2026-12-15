@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_uv_follow_active_quads
import com.isycat.ditto3d.kernel.cinterop.dm_uv_lightmap_pack
import com.isycat.ditto3d.kernel.cinterop.dm_uv_mirror_selected
import com.isycat.ditto3d.kernel.cinterop.dm_uv_randomize_islands
import com.isycat.ditto3d.kernel.cinterop.dm_uv_seams_from_islands

private const val ISLAND_SHIFT = 0.1f
private const val ISLAND_ROTATION = 0.5f
private const val MIN_ISLAND_SCALE = 0.9f
private const val MAX_ISLAND_SCALE = 1.1f

internal actual suspend fun Ditto3dDocument.followActiveQuads(meshId: Long, activeFace: Int) {
    actor.runOnKernel { dm_uv_follow_active_quads(it, meshId.toULong(), activeFace.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.lightmapPack(meshId: Long, margin: Float) {
    actor.runOnKernel { dm_uv_lightmap_pack(it, meshId.toULong(), margin) }
}

internal actual suspend fun Ditto3dDocument.mirrorSelected(meshId: Long, axis: Int) {
    actor.runOnKernel { dm_uv_mirror_selected(it, meshId.toULong(), axis.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.randomizeIslands(meshId: Long, seed: Int) {
    actor.runOnKernel {
        dm_uv_randomize_islands(
            it,
            meshId.toULong(),
            ISLAND_SHIFT,
            ISLAND_SHIFT,
            ISLAND_ROTATION,
            MIN_ISLAND_SCALE,
            MAX_ISLAND_SCALE,
            seed.toUInt(),
        )
    }
}

internal actual suspend fun Ditto3dDocument.seamsFromIslands(meshId: Long) {
    actor.runOnKernel { dm_uv_seams_from_islands(it, meshId.toULong()) }
}
