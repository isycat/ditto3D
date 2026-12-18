@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_boundary_deform
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_box_trim
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_compute_pivot
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_dab_textured_preset
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_dab_vdm_preset
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_lasso_trim
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_line_project
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_line_trim
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_extract
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_mask_slice
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_multi_plane_scrape
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_scene_project
import com.isycat.ditto3d.kernel.cinterop.dm_sculpt_transform
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned

private const val NATIVE_LASSO_MIN = 3
private const val NATIVE_PIVOT_FLOATS = 3

internal class NativeSculptToolkitOperations(private val actor: NativeSceneActor) : SceneSculptToolkitOperations {
    override suspend fun lineTrim(meshId: Long, plane: SculptTrimPlane): Int = actor.runOnKernel { sc ->
        dm_sculpt_line_trim(
            sc,
            meshId.toULong(),
            plane.origin.x,
            plane.origin.y,
            plane.origin.z,
            plane.normal.x,
            plane.normal.y,
            plane.normal.z,
            if (plane.fillCap) 1u else 0u,
        ).useContents { tri_count.toInt() }
    }

    override suspend fun boxTrim(meshId: Long, min: Vec3, max: Vec3): Int = actor.runOnKernel { sc ->
        dm_sculpt_box_trim(sc, meshId.toULong(), min.x, min.y, min.z, max.x, max.y, max.z).useContents {
            tri_count.toInt()
        }
    }

    override suspend fun lassoTrim(meshId: Long, params: SculptLassoTrimParams): Int {
        if (params.polyUv.size < NATIVE_LASSO_MIN) return 0
        val flat = FloatArray(params.polyUv.size * 2)
        params.polyUv.forEachIndexed { idx, (u, v) ->
            flat[idx * 2] = u
            flat[idx * 2 + 1] = v
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_sculpt_lasso_trim(
                    sc,
                    meshId.toULong(),
                    pin.addressOf(0),
                    params.polyUv.size.toUInt(),
                    params.axisU.x,
                    params.axisU.y,
                    params.axisU.z,
                    params.axisV.x,
                    params.axisV.y,
                    params.axisV.z,
                    if (params.invert) 1u else 0u,
                ).useContents { tri_count.toInt() }
            }
        }
    }

    override suspend fun lineProject(meshId: Long, origin: Vec3, normal: Vec3): Int = actor.runOnKernel { sc ->
        dm_sculpt_line_project(sc, meshId.toULong(), origin.x, origin.y, origin.z, normal.x, normal.y, normal.z).toInt()
    }

    override suspend fun maskExtract(meshId: Long, threshold: Float, thickness: Float): Long = actor.runOnKernel { sc ->
        dm_sculpt_mask_extract(sc, meshId.toULong(), threshold, thickness).toLong()
    }

    override suspend fun maskSlice(meshId: Long, threshold: Float): Int = actor.runOnKernel { sc ->
        dm_sculpt_mask_slice(sc, meshId.toULong(), threshold).useContents { tri_count.toInt() }
    }

    override suspend fun computePivot(meshId: Long, mode: SculptPivotModeKind, surfacePoint: Vec3): Vec3? = actor.runOnKernel { sc ->
        val out = FloatArray(NATIVE_PIVOT_FLOATS)
        val ok = out.usePinned { pin ->
            dm_sculpt_compute_pivot(
                sc,
                meshId.toULong(),
                mode.code.toUInt(),
                UInt.MAX_VALUE,
                surfacePoint.x,
                surfacePoint.y,
                surfacePoint.z,
                pin.addressOf(0),
            )
        }
        if (ok != 0) Vec3(out[0], out[1], out[2]) else null
    }

    override suspend fun sculptTransform(meshId: Long, spec: SculptMaskedTransform): Int = actor.runOnKernel { sc ->
        dm_sculpt_transform(
            sc,
            meshId.toULong(),
            spec.pivot.x,
            spec.pivot.y,
            spec.pivot.z,
            spec.translate.x,
            spec.translate.y,
            spec.translate.z,
            spec.rotAxis.x,
            spec.rotAxis.y,
            spec.rotAxis.z,
            spec.rotAngleRad,
            spec.scale.x,
            spec.scale.y,
            spec.scale.z,
        ).toInt()
    }

    override suspend fun applyStampDab(meshId: Long, spec: SculptStampDabSpec): Int = actor.runOnKernel { sc ->
        when (spec) {
            is SculptStampDabSpec.Vdm -> dm_sculpt_dab_vdm_preset(
                sc,
                meshId.toULong(),
                spec.preset.code.toUInt(),
                spec.center.x,
                spec.center.y,
                spec.center.z,
                spec.normal.x,
                spec.normal.y,
                spec.normal.z,
                spec.strokeDir.x,
                spec.strokeDir.y,
                spec.strokeDir.z,
                spec.radius,
                spec.strength,
                spec.angle,
                if (spec.invert) 1u else 0u,
            ).toInt()
            is SculptStampDabSpec.Textured -> dm_sculpt_dab_textured_preset(
                sc,
                meshId.toULong(),
                spec.preset.code.toUInt(),
                spec.mapping.code.toUInt(),
                spec.center.x,
                spec.center.y,
                spec.center.z,
                spec.normal.x,
                spec.normal.y,
                spec.normal.z,
                spec.strokeDir.x,
                spec.strokeDir.y,
                spec.strokeDir.z,
                spec.radius,
                spec.strength,
                spec.angle,
                spec.scale,
                if (spec.invert) 1u else 0u,
            ).toInt()
        }
    }

    override suspend fun applyBrushDab(meshId: Long, spec: SculptAdvancedBrushDabSpec): Int = actor.runOnKernel { sc ->
        when (spec) {
            is SculptAdvancedBrushDabSpec.MultiPlaneScrape -> dm_sculpt_multi_plane_scrape(
                sc,
                meshId.toULong(),
                spec.center.x,
                spec.center.y,
                spec.center.z,
                spec.normal.x,
                spec.normal.y,
                spec.normal.z,
                spec.strokeDir.x,
                spec.strokeDir.y,
                spec.strokeDir.z,
                spec.radius,
                spec.strength,
                spec.planeAngleRad,
                if (spec.invert) 1u else 0u,
            ).toInt()
            is SculptAdvancedBrushDabSpec.Boundary -> dm_sculpt_boundary_deform(
                sc,
                meshId.toULong(),
                spec.center.x,
                spec.center.y,
                spec.center.z,
                spec.normal.x,
                spec.normal.y,
                spec.normal.z,
                spec.dragDelta.x,
                spec.dragDelta.y,
                spec.dragDelta.z,
                spec.radius,
                spec.strength,
                spec.mode.code.toUInt(),
            ).toInt()
            is SculptAdvancedBrushDabSpec.SceneProject -> dm_sculpt_scene_project(
                sc,
                meshId.toULong(),
                spec.targetId.toULong(),
                spec.center.x,
                spec.center.y,
                spec.center.z,
                spec.projectDir.x,
                spec.projectDir.y,
                spec.projectDir.z,
                spec.radius,
                spec.strength,
                spec.maxDist,
            ).toInt()
        }
    }
}
