@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_boundary_edges
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_coplanar_faces
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_edge_ring
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_faces_by_sides
import com.isycat.ditto3d.kernel.cinterop.dm_normals_weighted
import com.isycat.ditto3d.kernel.cinterop.dm_select_by_trait
import com.isycat.ditto3d.kernel.cinterop.dm_select_checker_deselect
import com.isycat.ditto3d.kernel.cinterop.dm_select_mirror

internal actual suspend fun Ditto3dDocument.selectBoundaryEdges(meshId: Long) {
    actor.runOnKernel { dm_edit_select_boundary_edges(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.selectByTrait(meshId: Long, kind: Int, param: Float) {
    actor.runOnKernel { dm_select_by_trait(it, meshId.toULong(), kind.toUInt(), param) }
}

internal actual suspend fun Ditto3dDocument.selectCheckerDeselect(meshId: Long, domain: SelectionDomain, keepNth: Int, skip: Int) {
    actor.runOnKernel { dm_select_checker_deselect(it, meshId.toULong(), domain.code.toUInt(), keepNth.toUInt(), skip.toUInt(), 0u) }
}

internal actual suspend fun Ditto3dDocument.selectCoplanarFaces(meshId: Long, seedFace: Int, maxAngleRad: Float) {
    actor.runOnKernel { dm_edit_select_coplanar_faces(it, meshId.toULong(), seedFace.toUInt(), maxAngleRad) }
}

internal actual suspend fun Ditto3dDocument.selectEdgeRing(meshId: Long, startEdge: Int) {
    actor.runOnKernel { dm_edit_select_edge_ring(it, meshId.toULong(), startEdge.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.selectFacesBySides(meshId: Long, minSides: Int, maxSides: Int) {
    actor.runOnKernel { dm_edit_select_faces_by_sides(it, meshId.toULong(), minSides.toUInt(), maxSides.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.selectMirror(meshId: Long, domain: SelectionDomain, axis: Int, extend: Boolean) {
    actor.runOnKernel { dm_select_mirror(it, meshId.toULong(), domain.code.toUInt(), axis.toUInt(), if (extend) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.weightedNormals(meshId: Long, mode: Int, weightPower: Float) {
    actor.runOnKernel { dm_normals_weighted(it, meshId.toULong(), mode.toUInt(), weightPower) }
}
