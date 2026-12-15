@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_edit_bevel_edges_profile
import com.isycat.ditto3d.kernel.cinterop.dm_edit_bevel_selected_edges
import com.isycat.ditto3d.kernel.cinterop.dm_edit_bevel_selected_vertices
import com.isycat.ditto3d.kernel.cinterop.dm_edit_extrude_individual_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_extrude_manifold
import com.isycat.ditto3d.kernel.cinterop.dm_edit_extrude_selected_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_inset_selected_faces

internal actual suspend fun Ditto3dDocument.bevelEdgesProfile(meshId: Long, width: Float, segments: Int, profile: Float) {
    actor.runOnKernel { dm_edit_bevel_edges_profile(it, meshId.toULong(), width, segments.toUInt(), profile) }
}

internal actual suspend fun Ditto3dDocument.bevelSelectedEdges(meshId: Long, width: Float) {
    actor.runOnKernel { dm_edit_bevel_selected_edges(it, meshId.toULong(), width) }
}

internal actual suspend fun Ditto3dDocument.bevelSelectedVertices(meshId: Long, width: Float) {
    actor.runOnKernel { dm_edit_bevel_selected_vertices(it, meshId.toULong(), width) }
}

internal actual suspend fun Ditto3dDocument.extrudeIndividual(meshId: Long, distance: Float) {
    actor.runOnKernel { dm_edit_extrude_individual_faces(it, meshId.toULong(), distance) }
}

internal actual suspend fun Ditto3dDocument.extrudeManifold(meshId: Long, distance: Float) {
    actor.runOnKernel { dm_edit_extrude_manifold(it, meshId.toULong(), distance) }
}

internal actual suspend fun Ditto3dDocument.extrudeSelectedFaces(meshId: Long, ox: Float, oy: Float, oz: Float, distance: Float) {
    actor.runOnKernel { dm_edit_extrude_selected_faces(it, meshId.toULong(), ox, oy, oz, distance) }
}

internal actual suspend fun Ditto3dDocument.insetSelectedFaces(meshId: Long, thickness: Float, depth: Float) {
    actor.runOnKernel { dm_edit_inset_selected_faces(it, meshId.toULong(), thickness, depth) }
}
