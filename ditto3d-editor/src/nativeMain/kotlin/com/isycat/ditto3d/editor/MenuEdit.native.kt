@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.kernel.cinterop.dm_edge_unsubdivide
import com.isycat.ditto3d.kernel.cinterop.dm_edit_convex_hull
import com.isycat.ditto3d.kernel.cinterop.dm_edit_subdivide_simple
import com.isycat.ditto3d.kernel.cinterop.dm_edit_symmetrize
import com.isycat.ditto3d.kernel.cinterop.dm_edit_symmetrize_ex
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_apply_transform
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_origin
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_snap_to_symmetry
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_snap_to_symmetry_ex

internal actual suspend fun Ditto3dDocument.applyTransform(meshId: Long) {
    actor.runOnKernel { dm_mesh_apply_transform(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.convexHull(meshId: Long) {
    actor.runOnKernel { dm_edit_convex_hull(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.setOrigin(meshId: Long, mode: Int) {
    actor.runOnKernel { dm_mesh_set_origin(it, meshId.toULong(), mode.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.snapToSymmetry(meshId: Long, axis: Int, threshold: Float) {
    actor.runOnKernel { dm_mesh_snap_to_symmetry(it, meshId.toULong(), axis.toUInt(), threshold, 1.0f, 1u) }
}

internal actual suspend fun Ditto3dDocument.snapToSymmetryWithSymmetry(meshId: Long, symmetry: SymmetrySettings, threshold: Float) {
    actor.runOnKernel {
        dm_mesh_snap_to_symmetry_ex(
            it,
            meshId.toULong(),
            symmetry.axisMask.toUInt(),
            symmetry.radialAxis.toUInt(),
            symmetry.effectiveRadialCount.toUInt(),
            symmetry.origin.x,
            symmetry.origin.y,
            symmetry.origin.z,
            threshold,
            1.0f,
            1u,
        )
    }
}

internal actual suspend fun Ditto3dDocument.subdivideSimple(meshId: Long, levels: Int) {
    actor.runOnKernel { dm_edit_subdivide_simple(it, meshId.toULong(), levels.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.symmetrize(meshId: Long, axis: Int, weldThreshold: Float) {
    actor.runOnKernel { dm_edit_symmetrize(it, meshId.toULong(), axis.toUInt(), weldThreshold) }
}

internal actual suspend fun Ditto3dDocument.symmetrizeWithSymmetry(meshId: Long, symmetry: SymmetrySettings, weldThreshold: Float) {
    actor.runOnKernel {
        dm_edit_symmetrize_ex(
            it,
            meshId.toULong(),
            symmetry.axisMask.toUInt(),
            symmetry.radialAxis.toUInt(),
            symmetry.effectiveRadialCount.toUInt(),
            symmetry.origin.x,
            symmetry.origin.y,
            symmetry.origin.z,
            weldThreshold,
        )
    }
}

internal actual suspend fun Ditto3dDocument.unsubdivide(meshId: Long, iterations: Int) {
    actor.runOnKernel { dm_edge_unsubdivide(it, meshId.toULong(), iterations.toUInt()) }
}
