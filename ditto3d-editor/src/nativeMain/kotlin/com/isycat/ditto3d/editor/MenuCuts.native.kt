@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec
import com.isycat.ditto3d.kernel.cinterop.dm_boolean_split
import com.isycat.ditto3d.kernel.cinterop.dm_edit_bisect_plane
import com.isycat.ditto3d.kernel.cinterop.dm_line_drill_hole
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_boolean
import com.isycat.ditto3d.kernel.cinterop.dm_planar_cut
import com.isycat.ditto3d.kernel.cinterop.dm_planar_split
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value

internal actual suspend fun Ditto3dDocument.bisectPlane(meshId: Long, spec: BisectPlaneSpec) {
    actor.runOnKernel { sc ->
        dm_edit_bisect_plane(
            sc,
            meshId.toULong(),
            spec.ox,
            spec.oy,
            spec.oz,
            spec.nx,
            spec.ny,
            spec.nz,
            if (spec.clearInner) 1u else 0u,
            if (spec.clearOuter) 1u else 0u,
            if (spec.fillCap) 1u else 0u,
        )
    }
}

internal actual suspend fun Ditto3dDocument.booleanSplit(meshA: Long, meshB: Long): Pair<Long, Long>? = actor.runOnKernel { sc ->
    memScoped {
        val outOuter = alloc<ULongVar>()
        val outInner = alloc<ULongVar>()
        val ok = dm_boolean_split(sc, meshA.toULong(), meshB.toULong(), outOuter.ptr, outInner.ptr)
        if (ok != 0 && outOuter.value != 0uL && outInner.value != 0uL) {
            outOuter.value.toLong() to outInner.value.toLong()
        } else {
            null
        }
    }
}

internal actual suspend fun Ditto3dDocument.lineDrillHole(meshId: Long, spec: LineDrillSpec): Int = actor.runOnKernel { sc ->
    dm_line_drill_hole(
        sc,
        meshId.toULong(),
        spec.ox,
        spec.oy,
        spec.oz,
        spec.dx,
        spec.dy,
        spec.dz,
        spec.radius,
        spec.segments.toUInt(),
    ).useContents { tri_count.toInt() }
}

internal actual suspend fun Ditto3dDocument.meshBoolean(meshA: Long, meshB: Long, op: Int) {
    actor.runOnKernel { dm_mesh_boolean(it, meshA.toULong(), meshB.toULong(), op.toUInt()) }
}

internal actual suspend fun Ditto3dDocument.planarCut(meshId: Long, plane: PlaneSpec, keepPositive: Boolean, capHoles: Boolean): Int =
    actor.runOnKernel { sc ->
        dm_planar_cut(
            sc,
            meshId.toULong(),
            plane.ox,
            plane.oy,
            plane.oz,
            plane.nx,
            plane.ny,
            plane.nz,
            if (keepPositive) 1u else 0u,
            if (capHoles) 1u else 0u,
        ).useContents { tri_count.toInt() }
    }

internal actual suspend fun Ditto3dDocument.planarSplit(meshId: Long, plane: PlaneSpec, capHoles: Boolean): Pair<Long, Long>? =
    actor.runOnKernel { sc ->
        memScoped {
            val outPos = alloc<ULongVar>()
            val outNeg = alloc<ULongVar>()
            val ok = dm_planar_split(
                sc,
                meshId.toULong(),
                plane.ox,
                plane.oy,
                plane.oz,
                plane.nx,
                plane.ny,
                plane.nz,
                if (capHoles) 1u else 0u,
                outPos.ptr,
                outNeg.ptr,
            )
            if (ok != 0 && outPos.value != 0uL && outNeg.value != 0uL) {
                outPos.value.toLong() to outNeg.value.toLong()
            } else {
                null
            }
        }
    }
