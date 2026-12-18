@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_retopo_add_quad
import com.isycat.ditto3d.kernel.cinterop.dm_retopo_extrude_edge
import com.isycat.ditto3d.kernel.cinterop.dm_retopo_snap_point
import com.isycat.ditto3d.kernel.cinterop.dm_retopo_snap_relax
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create_empty_mesh
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned

private const val NATIVE_QUAD_CORNERS = 4
private const val NATIVE_VEC3_FLOATS = 3
private const val NATIVE_SNAP_OUT = 6
private const val NATIVE_SNAP_NX = 3
private const val NATIVE_SNAP_NY = 4
private const val NATIVE_SNAP_NZ = 5

internal class NativeRetopoOperations(private val actor: NativeSceneActor) : SceneRetopoOperations {
    override suspend fun createEmptyMesh(): Long = actor.runOnKernel { dm_scene_create_empty_mesh(it).toLong() }

    override suspend fun snapPoint(targetId: Long, point: Vec3, offset: Float): RetopoSnapHit? = actor.runOnKernel { sc ->
        val out = FloatArray(NATIVE_SNAP_OUT)
        val ok = out.usePinned { pin ->
            dm_retopo_snap_point(sc, targetId.toULong(), point.x, point.y, point.z, offset, pin.addressOf(0))
        }
        if (ok != 0) {
            RetopoSnapHit(
                position = Vec3(out[0], out[1], out[2]),
                normal = Vec3(out[NATIVE_SNAP_NX], out[NATIVE_SNAP_NY], out[NATIVE_SNAP_NZ]),
            )
        } else {
            null
        }
    }

    override suspend fun addQuad(meshId: Long, targetId: Long, corners: List<Vec3>, weldRadius: Float, offset: Float): Int {
        if (corners.size < NATIVE_QUAD_CORNERS) return 0
        val flat = FloatArray(NATIVE_QUAD_CORNERS * NATIVE_VEC3_FLOATS)
        for (i in 0 until NATIVE_QUAD_CORNERS) {
            flat[i * NATIVE_VEC3_FLOATS] = corners[i].x
            flat[i * NATIVE_VEC3_FLOATS + 1] = corners[i].y
            flat[i * NATIVE_VEC3_FLOATS + 2] = corners[i].z
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_retopo_add_quad(sc, meshId.toULong(), targetId.toULong(), pin.addressOf(0), weldRadius, offset).useContents {
                    face_count.toInt()
                }
            }
        }
    }

    override suspend fun extrudeEdge(meshId: Long, targetId: Long, point: Vec3, weldRadius: Float, offset: Float): Int =
        actor.runOnKernel { sc ->
            dm_retopo_extrude_edge(sc, meshId.toULong(), targetId.toULong(), point.x, point.y, point.z, weldRadius, offset).useContents {
                face_count.toInt()
            }
        }

    override suspend fun snapAndRelax(meshId: Long, targetId: Long, params: RetopoRelaxParams): Int = actor.runOnKernel { sc ->
        dm_retopo_snap_relax(
            sc,
            meshId.toULong(),
            targetId.toULong(),
            params.offset,
            params.relaxStrength,
            params.iterations.toUInt(),
            if (params.selectedOnly) 1u else 0u,
        ).toInt()
    }
}
