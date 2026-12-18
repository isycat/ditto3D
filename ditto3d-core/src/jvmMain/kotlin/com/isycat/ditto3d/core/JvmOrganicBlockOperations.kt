package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.BezierCurveArgs
import com.isycat.ditto3d.kernel.MetaballFieldArgs
import com.isycat.ditto3d.kernel.NurbsSurfaceArgs
import com.isycat.ditto3d.kernel.evaluateBezierCurve
import com.isycat.ditto3d.kernel.evaluateMetaballField
import com.isycat.ditto3d.kernel.evaluateNurbsSurface

private const val JVM_BEZIER_STRIDE = 5
private const val JVM_BEZIER_RAD = 3
private const val JVM_BEZIER_TILT = 4
private const val JVM_NURBS_STRIDE = 4
private const val JVM_NURBS_W = 3
private const val JVM_META_STRIDE = 10
private const val JVM_META_AZ = 3
private const val JVM_META_BX = 4
private const val JVM_META_BY = 5
private const val JVM_META_BZ = 6
private const val JVM_META_RAD = 7
private const val JVM_META_NEG = 9

internal class JvmOrganicBlockOperations(private val actor: JvmSceneActor) : SceneOrganicBlockOperations {
    override suspend fun evaluateBezierCurve(targetMeshId: Long, spec: BezierCurveSpec): Long {
        if (spec.points.size < 2) return 0L
        val flat = FloatArray(spec.points.size * JVM_BEZIER_STRIDE)
        spec.points.forEachIndexed { idx, p ->
            val o = idx * JVM_BEZIER_STRIDE
            flat[o] = p.pos.x
            flat[o + 1] = p.pos.y
            flat[o + 2] = p.pos.z
            flat[o + JVM_BEZIER_RAD] = p.radius
            flat[o + JVM_BEZIER_TILT] = p.tilt
        }
        return actor.runOnKernel {
            it.evaluateBezierCurve(
                targetMeshId,
                BezierCurveArgs(flat, spec.cyclic, spec.samplesPerSeg, spec.baseRadius, spec.sides, spec.profile.code, spec.fillCaps),
            )
        }
    }

    override suspend fun evaluateNurbsSurface(targetMeshId: Long, spec: NurbsSurfaceSpec): Long {
        if (spec.nu < 2 || spec.nv < 2 || spec.grid.size < spec.nu * spec.nv) return 0L
        val flat = FloatArray(spec.nu * spec.nv * JVM_NURBS_STRIDE)
        for (idx in 0 until spec.nu * spec.nv) {
            val p = spec.grid[idx]
            val o = idx * JVM_NURBS_STRIDE
            flat[o] = p.pos.x
            flat[o + 1] = p.pos.y
            flat[o + 2] = p.pos.z
            flat[o + JVM_NURBS_W] = p.weight
        }
        return actor.runOnKernel {
            it.evaluateNurbsSurface(
                targetMeshId,
                NurbsSurfaceArgs(spec.nu, spec.nv, spec.degreeU, spec.degreeV, flat, spec.resU, spec.resV),
            )
        }
    }

    override suspend fun evaluateMetaballField(targetMeshId: Long, spec: MetaballFieldSpec): Long {
        if (spec.elements.isEmpty()) return 0L
        val flat = FloatArray(spec.elements.size * JVM_META_STRIDE)
        spec.elements.forEachIndexed { idx, el ->
            val o = idx * JVM_META_STRIDE
            flat[o] = el.kind.code.toFloat()
            flat[o + 1] = el.centerOrA.x
            flat[o + 2] = el.centerOrA.y
            flat[o + JVM_META_AZ] = el.centerOrA.z
            flat[o + JVM_META_BX] = el.endOrRadii.x
            flat[o + JVM_META_BY] = el.endOrRadii.y
            flat[o + JVM_META_BZ] = el.endOrRadii.z
            flat[o + JVM_META_RAD] = el.radius
            flat[o + JVM_META_NEG] = if (el.negative) 1f else 0f
        }
        return actor.runOnKernel {
            it.evaluateMetaballField(targetMeshId, MetaballFieldArgs(flat, spec.threshold, spec.voxelSize))
        }
    }
}
