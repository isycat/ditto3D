@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.UvSelectionBox
import com.isycat.ditto3d.kernel.cinterop.dm_uv_auto_seams
import com.isycat.ditto3d.kernel.cinterop.dm_uv_average_islands_scale
import com.isycat.ditto3d.kernel.cinterop.dm_uv_mark_selected_seams
import com.isycat.ditto3d.kernel.cinterop.dm_uv_orient_selected
import com.isycat.ditto3d.kernel.cinterop.dm_uv_pack_udim
import com.isycat.ditto3d.kernel.cinterop.dm_uv_project_box
import com.isycat.ditto3d.kernel.cinterop.dm_uv_project_cylindrical
import com.isycat.ditto3d.kernel.cinterop.dm_uv_project_spherical
import com.isycat.ditto3d.kernel.cinterop.dm_uv_relax
import com.isycat.ditto3d.kernel.cinterop.dm_uv_reset
import com.isycat.ditto3d.kernel.cinterop.dm_uv_sculpt_dab
import com.isycat.ditto3d.kernel.cinterop.dm_uv_select_elements_box
import com.isycat.ditto3d.kernel.cinterop.dm_uv_select_island_elements
import com.isycat.ditto3d.kernel.cinterop.dm_uv_transform_selected
import com.isycat.ditto3d.kernel.cinterop.dm_uv_unwrap_lscm
import com.isycat.ditto3d.kernel.cinterop.dm_uv_unwrap_pelt
import com.isycat.ditto3d.kernel.cinterop.dm_uv_unwrap_slim

internal class NativeSceneUvOperations(private val actor: NativeSceneActor) : SceneUvOperations {
    override suspend fun autoSeams(meshId: Long, angleDeg: Float) {
        actor.runOnKernel { dm_uv_auto_seams(it, meshId.toULong(), angleDeg) }
    }

    override suspend fun markSelectedSeams(meshId: Long, seam: Boolean) {
        actor.runOnKernel { dm_uv_mark_selected_seams(it, meshId.toULong(), if (seam) 1 else 0) }
    }

    override suspend fun unwrapSlim(meshId: Long, iterations: Int, margin: Float) {
        actor.runOnKernel { dm_uv_unwrap_slim(it, meshId.toULong(), iterations.toUInt(), margin) }
    }

    override suspend fun unwrapPelt(meshId: Long, iterations: Int, margin: Float, stretcherTension: Float) {
        actor.runOnKernel { dm_uv_unwrap_pelt(it, meshId.toULong(), iterations.toUInt(), margin, stretcherTension) }
    }

    override suspend fun unwrapLscm(meshId: Long, margin: Float, relaxIters: Int) {
        actor.runOnKernel { dm_uv_unwrap_lscm(it, meshId.toULong(), margin, relaxIters.toUInt()) }
    }

    override suspend fun projectBox(meshId: Long, scale: Float) {
        actor.runOnKernel { dm_uv_project_box(it, meshId.toULong(), scale) }
    }

    override suspend fun projectCylindrical(meshId: Long) {
        actor.runOnKernel { dm_uv_project_cylindrical(it, meshId.toULong()) }
    }

    override suspend fun projectSpherical(meshId: Long) {
        actor.runOnKernel { dm_uv_project_spherical(it, meshId.toULong()) }
    }

    override suspend fun resetUvs(meshId: Long) {
        actor.runOnKernel { dm_uv_reset(it, meshId.toULong()) }
    }

    override suspend fun orientSelected(meshId: Long) {
        actor.runOnKernel { dm_uv_orient_selected(it, meshId.toULong()) }
    }

    override suspend fun averageIslandsScale(meshId: Long) {
        actor.runOnKernel { dm_uv_average_islands_scale(it, meshId.toULong()) }
    }

    override suspend fun relaxUvs(meshId: Long, iterations: Int) {
        actor.runOnKernel { dm_uv_relax(it, meshId.toULong(), iterations.toUInt()) }
    }

    override suspend fun packUdim(meshId: Long, tileCount: Int, margin: Float) {
        actor.runOnKernel { dm_uv_pack_udim(it, meshId.toULong(), tileCount.toUInt(), margin) }
    }

    override suspend fun selectIslandAt(meshId: Long, domain: SelectionDomain, u: Float, v: Float, additive: Boolean) {
        actor.runOnKernel { dm_uv_select_island_elements(it, meshId.toULong(), domain.code.toUInt(), u, v, if (additive) 1 else 0) }
    }

    override suspend fun selectBox(meshId: Long, domain: SelectionDomain, box: UvSelectionBox, op: SelectionOp) {
        actor.runOnKernel {
            dm_uv_select_elements_box(
                it,
                meshId.toULong(),
                domain.code.toUInt(),
                box.minU,
                box.minV,
                box.maxU,
                box.maxV,
                op.code.toUInt(),
            )
        }
    }

    override suspend fun transformSelected(meshId: Long, step: UvTransformStep) {
        actor.runOnKernel {
            dm_uv_transform_selected(
                it,
                meshId.toULong(),
                step.du,
                step.dv,
                step.rotRad,
                step.scaleU,
                step.scaleV,
                if (step.recordUndo) 1 else 0,
            )
        }
    }

    override suspend fun sculptDab(meshId: Long, spec: UvSculptDabSpec) {
        actor.runOnKernel {
            dm_uv_sculpt_dab(
                it,
                meshId.toULong(),
                spec.brushKind.toUInt(),
                spec.cu,
                spec.cv,
                spec.du,
                spec.dv,
                spec.radius,
                spec.strength,
                spec.falloff.code.toUInt(),
                if (spec.lockBorders) 1u else 0u,
            )
        }
    }
}
