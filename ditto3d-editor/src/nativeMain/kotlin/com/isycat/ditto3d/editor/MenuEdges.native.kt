@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_edit_edge_slide
import com.isycat.ditto3d.kernel.cinterop.dm_edit_edge_split_selected
import com.isycat.ditto3d.kernel.cinterop.dm_edit_loop_cut_multi
import com.isycat.ditto3d.kernel.cinterop.dm_edit_offset_edge_loop_slide
import com.isycat.ditto3d.kernel.cinterop.dm_edit_rip_selected_vertices
import com.isycat.ditto3d.kernel.cinterop.dm_edit_shrink_fatten
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_connect_vertex_pairs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_split_selection

internal actual suspend fun Ditto3dDocument.connectVertexPairs(meshId: Long) {
    actor.runOnKernel { dm_mesh_connect_vertex_pairs(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean) {
    actor.runOnKernel { dm_edit_edge_slide(it, meshId.toULong(), factor, if (clamp) 1u else 0u, if (even) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.edgeSplitSelected(meshId: Long) {
    actor.runOnKernel { dm_edit_edge_split_selected(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float) {
    actor.runOnKernel { dm_edit_loop_cut_multi(it, meshId.toULong(), startEdge.toUInt(), cuts.toUInt(), offset) }
}

internal actual suspend fun Ditto3dDocument.offsetEdgeLoopSlide(meshId: Long, factor: Float) {
    actor.runOnKernel { dm_edit_offset_edge_loop_slide(it, meshId.toULong(), factor) }
}

internal actual suspend fun Ditto3dDocument.ripSelectedVertices(meshId: Long, ox: Float, oy: Float, oz: Float, fill: Boolean) {
    actor.runOnKernel { dm_edit_rip_selected_vertices(it, meshId.toULong(), ox, oy, oz, if (fill) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.shrinkFatten(meshId: Long, distance: Float) {
    actor.runOnKernel { dm_edit_shrink_fatten(it, meshId.toULong(), distance) }
}

internal actual suspend fun Ditto3dDocument.splitSelection(meshId: Long) {
    actor.runOnKernel { dm_mesh_split_selection(it, meshId.toULong()) }
}
