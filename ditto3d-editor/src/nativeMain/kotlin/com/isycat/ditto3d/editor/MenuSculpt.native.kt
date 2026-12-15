@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_mesh_cloth_filter
import com.isycat.ditto3d.kernel.cinterop.dm_multires_add_level
import com.isycat.ditto3d.kernel.cinterop.dm_multires_switch_level
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_dyntopo_flood_fill
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_face_set_from_masked
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_face_set_init_loose
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mesh_fairing
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mesh_filter
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_visibility_reveal_all

private const val MASK_THRESHOLD = 0.5f

internal actual suspend fun Ditto3dDocument.clothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int) {
    actor.runOnKernel { dm_mesh_cloth_filter(it, meshId.toULong(), forceKind.toUInt(), strength, substeps.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.dyntopoFloodFill(meshId: Long, targetEdgeLength: Float, maxPasses: Int) {
    actor.runOnKernel { dm_sculpt_dyntopo_flood_fill(it, meshId.toULong(), targetEdgeLength, maxPasses.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.faceSetFromMasked(meshId: Long, newId: Int) {
    actor.runOnKernel { dm_sculpt_face_set_from_masked(it, meshId.toULong(), MASK_THRESHOLD, newId) }
}

internal actual suspend fun Ditto3dDocument.faceSetInitLoose(meshId: Long) {
    actor.runOnKernel { dm_sculpt_face_set_init_loose(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.meshFairing(meshId: Long, tangencyC1: Boolean, iterations: Int) {
    actor.runOnKernel { dm_sculpt_mesh_fairing(it, meshId.toULong(), if (tangencyC1) 1u else 0u, iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.meshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int) {
    actor.runOnKernel { dm_sculpt_mesh_filter(it, meshId.toULong(), filterKind.toUInt(), strength, iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.multiresAddLevel(meshId: Long) {
    actor.runOnKernel { dm_multires_add_level(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.multiresSwitchLevel(meshId: Long, targetLevel: Int) {
    actor.runOnKernel { dm_multires_switch_level(it, meshId.toULong(), targetLevel.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.revealAll(meshId: Long) {
    actor.runOnKernel { dm_sculpt_visibility_reveal_all(it, meshId.toULong()) }
}
