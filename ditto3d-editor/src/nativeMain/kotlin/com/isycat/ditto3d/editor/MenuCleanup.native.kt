@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_clean_delete_loose
import com.isycat.ditto3d.kernel.cinterop.dm_clean_make_planar_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_fill_holes
import com.isycat.ditto3d.kernel.cinterop.dm_edit_laplacian_smooth
import com.isycat.ditto3d.kernel.cinterop.dm_edit_limited_dissolve
import com.isycat.ditto3d.kernel.cinterop.dm_edit_merge_vertices_by_distance
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_merge_at_center

internal actual suspend fun Ditto3dDocument.deleteLoose(meshId: Long) {
    actor.runOnKernel { dm_clean_delete_loose(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.fillHoles(meshId: Long, maxSides: Int) {
    actor.runOnKernel { dm_edit_fill_holes(it, meshId.toULong(), maxSides.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.laplacianSmooth(meshId: Long, lambda: Float, iterations: Int) {
    actor.runOnKernel { dm_edit_laplacian_smooth(it, meshId.toULong(), lambda, iterations.toUInt(), 1u) }
}

internal actual suspend fun Ditto3dDocument.limitedDissolve(meshId: Long, maxAngleRad: Float) {
    actor.runOnKernel { dm_edit_limited_dissolve(it, meshId.toULong(), maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.makePlanarFaces(meshId: Long, factor: Float, iterations: Int) {
    actor.runOnKernel { dm_clean_make_planar_faces(it, meshId.toULong(), factor, iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.mergeAtCenter(meshId: Long) {
    actor.runOnKernel { dm_mesh_merge_at_center(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.mergeByDistance(meshId: Long, threshold: Float) {
    actor.runOnKernel { dm_edit_merge_vertices_by_distance(it, meshId.toULong(), threshold) }
}
