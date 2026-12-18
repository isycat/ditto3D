@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_curve_bezier_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_metaball_field_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_nurbs_surface_mesh
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

private const val NATIVE_BEZIER_STRIDE = 5
private const val NATIVE_BEZIER_RAD = 3
private const val NATIVE_BEZIER_TILT = 4
private const val NATIVE_NURBS_STRIDE = 4
private const val NATIVE_NURBS_W = 3
private const val NATIVE_META_STRIDE = 10
private const val NATIVE_META_AZ = 3
private const val NATIVE_META_BX = 4
private const val NATIVE_META_BY = 5
private const val NATIVE_META_BZ = 6
private const val NATIVE_META_RAD = 7
private const val NATIVE_META_NEG = 9

internal class NativeOrganicBlockOperations(private val actor: NativeSceneActor) : SceneOrganicBlockOperations {
    override suspend fun evaluateBezierCurve(targetMeshId: Long, spec: BezierCurveSpec): Long {
        if (spec.points.size < 2) return 0L
        val flat = FloatArray(spec.points.size * NATIVE_BEZIER_STRIDE)
        spec.points.forEachIndexed { idx, p ->
            val o = idx * NATIVE_BEZIER_STRIDE
            flat[o] = p.pos.x
            flat[o + 1] = p.pos.y
            flat[o + 2] = p.pos.z
            flat[o + NATIVE_BEZIER_RAD] = p.radius
            flat[o + NATIVE_BEZIER_TILT] = p.tilt
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_curve_bezier_mesh(
                    sc,
                    targetMeshId.toULong(),
                    pin.addressOf(0),
                    spec.points.size.toUInt(),
                    if (spec.cyclic) 1u else 0u,
                    spec.samplesPerSeg.toUInt(),
                    spec.baseRadius,
                    spec.sides.toUInt(),
                    spec.profile.code.toUInt(),
                    if (spec.fillCaps) 1u else 0u,
                ).toLong()
            }
        }
    }

    override suspend fun evaluateNurbsSurface(targetMeshId: Long, spec: NurbsSurfaceSpec): Long {
        if (spec.nu < 2 || spec.nv < 2 || spec.grid.size < spec.nu * spec.nv) return 0L
        val flat = FloatArray(spec.nu * spec.nv * NATIVE_NURBS_STRIDE)
        for (idx in 0 until spec.nu * spec.nv) {
            val p = spec.grid[idx]
            val o = idx * NATIVE_NURBS_STRIDE
            flat[o] = p.pos.x
            flat[o + 1] = p.pos.y
            flat[o + 2] = p.pos.z
            flat[o + NATIVE_NURBS_W] = p.weight
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_nurbs_surface_mesh(
                    sc,
                    targetMeshId.toULong(),
                    spec.nu.toUInt(),
                    spec.nv.toUInt(),
                    spec.degreeU.toUInt(),
                    spec.degreeV.toUInt(),
                    pin.addressOf(0),
                    spec.resU.toUInt(),
                    spec.resV.toUInt(),
                ).toLong()
            }
        }
    }

    override suspend fun evaluateMetaballField(targetMeshId: Long, spec: MetaballFieldSpec): Long {
        if (spec.elements.isEmpty()) return 0L
        val flat = FloatArray(spec.elements.size * NATIVE_META_STRIDE)
        spec.elements.forEachIndexed { idx, el ->
            val o = idx * NATIVE_META_STRIDE
            flat[o] = el.kind.code.toFloat()
            flat[o + 1] = el.centerOrA.x
            flat[o + 2] = el.centerOrA.y
            flat[o + NATIVE_META_AZ] = el.centerOrA.z
            flat[o + NATIVE_META_BX] = el.endOrRadii.x
            flat[o + NATIVE_META_BY] = el.endOrRadii.y
            flat[o + NATIVE_META_BZ] = el.endOrRadii.z
            flat[o + NATIVE_META_RAD] = el.radius
            flat[o + NATIVE_META_NEG] = if (el.negative) 1f else 0f
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_metaball_field_mesh(
                    sc,
                    targetMeshId.toULong(),
                    pin.addressOf(0),
                    spec.elements.size.toUInt(),
                    spec.threshold,
                    spec.voxelSize,
                ).toLong()
            }
        }
    }
}
