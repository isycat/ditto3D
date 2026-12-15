@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.cinterop.dm_edit_flip_normals
import com.isycat.ditto3d.kernel.cinterop.dm_edit_mark_sharp_by_angle
import com.isycat.ditto3d.kernel.cinterop.dm_edit_recalculate_normals_outside
import com.isycat.ditto3d.kernel.cinterop.dm_normals_recalculate_inside
import com.isycat.ditto3d.kernel.cinterop.dm_normals_recompute_full
import com.isycat.ditto3d.kernel.cinterop.dm_normals_smooth
import com.isycat.ditto3d.kernel.cinterop.dm_normals_spherize
import com.isycat.ditto3d.kernel.cinterop.dm_shade_auto_smooth
import com.isycat.ditto3d.kernel.cinterop.dm_shade_faces

internal actual suspend fun Ditto3dDocument.flipNormals(meshId: Long) {
    actor.runOnKernel { dm_edit_flip_normals(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.markSharpByAngle(meshId: Long, angleRad: Float) {
    actor.runOnKernel { dm_edit_mark_sharp_by_angle(it, meshId.toULong(), angleRad) }
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsInside(meshId: Long) {
    actor.runOnKernel { dm_normals_recalculate_inside(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.recalculateNormalsOutside(meshId: Long) {
    actor.runOnKernel { dm_edit_recalculate_normals_outside(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.recomputeNormalsFull(meshId: Long) {
    actor.runOnKernel { dm_normals_recompute_full(it, meshId.toULong()) }
}

internal actual suspend fun Ditto3dDocument.shadeAutoSmooth(meshId: Long, angleRad: Float) {
    actor.runOnKernel { dm_shade_auto_smooth(it, meshId.toULong(), angleRad) }
}

internal actual suspend fun Ditto3dDocument.shadeFaces(meshId: Long, smooth: Boolean) {
    actor.runOnKernel { dm_shade_faces(it, meshId.toULong(), if (smooth) 1u else 0u) }
}

internal actual suspend fun Ditto3dDocument.smoothNormals(meshId: Long, factor: Float, iterations: Int) {
    actor.runOnKernel { dm_normals_smooth(it, meshId.toULong(), factor, iterations.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.spherizeNormals(meshId: Long, cx: Float, cy: Float, cz: Float, factor: Float) {
    actor.runOnKernel { dm_normals_spherize(it, meshId.toULong(), cx, cy, cz, factor) }
}
