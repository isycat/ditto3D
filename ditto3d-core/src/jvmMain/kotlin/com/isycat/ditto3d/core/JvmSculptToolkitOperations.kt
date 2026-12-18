package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.SculptBoundaryArgs
import com.isycat.ditto3d.kernel.SculptLassoTrimArgs
import com.isycat.ditto3d.kernel.SculptLineTrimArgs
import com.isycat.ditto3d.kernel.SculptMultiScrapeArgs
import com.isycat.ditto3d.kernel.SculptSceneProjectArgs
import com.isycat.ditto3d.kernel.SculptTexturedArgs
import com.isycat.ditto3d.kernel.SculptTransformArgs
import com.isycat.ditto3d.kernel.SculptVdmArgs
import com.isycat.ditto3d.kernel.sculptBoundaryDeform
import com.isycat.ditto3d.kernel.sculptBoxTrim
import com.isycat.ditto3d.kernel.sculptComputePivot
import com.isycat.ditto3d.kernel.sculptDabTexturedPreset
import com.isycat.ditto3d.kernel.sculptDabVdmPreset
import com.isycat.ditto3d.kernel.sculptLassoTrim
import com.isycat.ditto3d.kernel.sculptLineProject
import com.isycat.ditto3d.kernel.sculptLineTrim
import com.isycat.ditto3d.kernel.sculptMaskExtract
import com.isycat.ditto3d.kernel.sculptMaskSlice
import com.isycat.ditto3d.kernel.sculptMultiPlaneScrape
import com.isycat.ditto3d.kernel.sculptSceneProject
import com.isycat.ditto3d.kernel.sculptTransform

private const val JVM_LASSO_MIN_PTS = 3
private const val JVM_NO_ACTIVE_VERT = -1

internal class JvmSculptToolkitOperations(private val actor: JvmSceneActor) : SceneSculptToolkitOperations {
    override suspend fun lineTrim(meshId: Long, plane: SculptTrimPlane): Int = actor.runOnKernel {
        it.sculptLineTrim(
            meshId,
            SculptLineTrimArgs(
                plane.origin.x,
                plane.origin.y,
                plane.origin.z,
                plane.normal.x,
                plane.normal.y,
                plane.normal.z,
                plane.fillCap,
            ),
        ).triCount
    }

    override suspend fun boxTrim(meshId: Long, min: Vec3, max: Vec3): Int = actor.runOnKernel {
        it.sculptBoxTrim(meshId, floatArrayOf(min.x, min.y, min.z), floatArrayOf(max.x, max.y, max.z)).triCount
    }

    override suspend fun lassoTrim(meshId: Long, params: SculptLassoTrimParams): Int {
        if (params.polyUv.size < JVM_LASSO_MIN_PTS) return 0
        val flat = FloatArray(params.polyUv.size * 2)
        params.polyUv.forEachIndexed { idx, (u, v) ->
            flat[idx * 2] = u
            flat[idx * 2 + 1] = v
        }
        return actor.runOnKernel {
            it.sculptLassoTrim(
                meshId,
                SculptLassoTrimArgs(
                    flat,
                    params.axisU.x,
                    params.axisU.y,
                    params.axisU.z,
                    params.axisV.x,
                    params.axisV.y,
                    params.axisV.z,
                    params.invert,
                ),
            ).triCount
        }
    }

    override suspend fun lineProject(meshId: Long, origin: Vec3, normal: Vec3): Int = actor.runOnKernel {
        it.sculptLineProject(meshId, floatArrayOf(origin.x, origin.y, origin.z), floatArrayOf(normal.x, normal.y, normal.z))
    }

    override suspend fun maskExtract(meshId: Long, threshold: Float, thickness: Float): Long = actor.runOnKernel {
        it.sculptMaskExtract(meshId, threshold, thickness)
    }

    override suspend fun maskSlice(meshId: Long, threshold: Float): Int = actor.runOnKernel {
        it.sculptMaskSlice(meshId, threshold).triCount
    }

    override suspend fun computePivot(meshId: Long, mode: SculptPivotModeKind, surfacePoint: Vec3): Vec3? = actor.runOnKernel {
        it.sculptComputePivot(
            meshId,
            mode.code,
            JVM_NO_ACTIVE_VERT,
            floatArrayOf(surfacePoint.x, surfacePoint.y, surfacePoint.z),
        )?.let { arr -> Vec3(arr[0], arr[1], arr[2]) }
    }

    override suspend fun sculptTransform(meshId: Long, spec: SculptMaskedTransform): Int = actor.runOnKernel {
        it.sculptTransform(
            meshId,
            SculptTransformArgs(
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
            ),
        )
    }

    override suspend fun applyStampDab(meshId: Long, spec: SculptStampDabSpec): Int = actor.runOnKernel {
        when (spec) {
            is SculptStampDabSpec.Vdm -> it.sculptDabVdmPreset(
                meshId,
                SculptVdmArgs(
                    spec.preset.code,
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
                    spec.invert,
                ),
            )
            is SculptStampDabSpec.Textured -> it.sculptDabTexturedPreset(
                meshId,
                SculptTexturedArgs(
                    spec.preset.code,
                    spec.mapping.code,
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
                    spec.invert,
                ),
            )
        }
    }

    override suspend fun applyBrushDab(meshId: Long, spec: SculptAdvancedBrushDabSpec): Int = actor.runOnKernel {
        when (spec) {
            is SculptAdvancedBrushDabSpec.MultiPlaneScrape -> it.sculptMultiPlaneScrape(
                meshId,
                SculptMultiScrapeArgs(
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
                    spec.invert,
                ),
            )
            is SculptAdvancedBrushDabSpec.Boundary -> it.sculptBoundaryDeform(
                meshId,
                SculptBoundaryArgs(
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
                    spec.mode.code,
                ),
            )
            is SculptAdvancedBrushDabSpec.SceneProject -> it.sculptSceneProject(
                meshId,
                SculptSceneProjectArgs(
                    spec.targetId,
                    spec.center.x,
                    spec.center.y,
                    spec.center.z,
                    spec.projectDir.x,
                    spec.projectDir.y,
                    spec.projectDir.z,
                    spec.radius,
                    spec.strength,
                    spec.maxDist,
                ),
            )
        }
    }
}
