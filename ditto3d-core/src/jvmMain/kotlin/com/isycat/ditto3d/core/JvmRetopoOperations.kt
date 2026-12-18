package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.RetopoSnapRelaxArgs
import com.isycat.ditto3d.kernel.createEmptyMesh
import com.isycat.ditto3d.kernel.retopoAddQuad
import com.isycat.ditto3d.kernel.retopoExtrudeEdge
import com.isycat.ditto3d.kernel.retopoSnapPoint
import com.isycat.ditto3d.kernel.retopoSnapRelax

private const val QUAD_CORNERS = 4
private const val FLOATS_PER_VEC3 = 3
private const val SNAP_NX_IDX = 3
private const val SNAP_NY_IDX = 4
private const val SNAP_NZ_IDX = 5

internal class JvmRetopoOperations(private val actor: JvmSceneActor) : SceneRetopoOperations {
    override suspend fun createEmptyMesh(): Long = actor.runOnKernel { it.createEmptyMesh() }

    override suspend fun snapPoint(targetId: Long, point: Vec3, offset: Float): RetopoSnapHit? = actor.runOnKernel {
        it.retopoSnapPoint(targetId, point.x, point.y, point.z, offset)?.let { arr ->
            RetopoSnapHit(
                position = Vec3(arr[0], arr[1], arr[2]),
                normal = Vec3(arr[SNAP_NX_IDX], arr[SNAP_NY_IDX], arr[SNAP_NZ_IDX]),
            )
        }
    }

    override suspend fun addQuad(meshId: Long, targetId: Long, corners: List<Vec3>, weldRadius: Float, offset: Float): Int {
        if (corners.size < QUAD_CORNERS) return 0
        val flat = FloatArray(QUAD_CORNERS * FLOATS_PER_VEC3)
        for (i in 0 until QUAD_CORNERS) {
            flat[i * FLOATS_PER_VEC3] = corners[i].x
            flat[i * FLOATS_PER_VEC3 + 1] = corners[i].y
            flat[i * FLOATS_PER_VEC3 + 2] = corners[i].z
        }
        return actor.runOnKernel { it.retopoAddQuad(meshId, targetId, flat, weldRadius, offset).faceCount }
    }

    override suspend fun extrudeEdge(meshId: Long, targetId: Long, point: Vec3, weldRadius: Float, offset: Float): Int = actor.runOnKernel {
        it.retopoExtrudeEdge(meshId, targetId, floatArrayOf(point.x, point.y, point.z), weldRadius, offset).faceCount
    }

    override suspend fun snapAndRelax(meshId: Long, targetId: Long, params: RetopoRelaxParams): Int = actor.runOnKernel {
        it.retopoSnapRelax(
            meshId,
            targetId,
            RetopoSnapRelaxArgs(params.offset, params.relaxStrength, params.iterations, params.selectedOnly),
        )
    }
}
