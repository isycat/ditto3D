package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.ModelingBisectArgs
import com.isycat.ditto3d.kernel.ModelingSnapArgs
import com.isycat.ditto3d.kernel.ModelingVertexSlideArgs
import com.isycat.ditto3d.kernel.modelingBisectPlane
import com.isycat.ditto3d.kernel.modelingBridgeSelectedLoops
import com.isycat.ditto3d.kernel.modelingEdgeSlide
import com.isycat.ditto3d.kernel.modelingGridFill
import com.isycat.ditto3d.kernel.modelingKnifeCut
import com.isycat.ditto3d.kernel.modelingLoopCutMulti
import com.isycat.ditto3d.kernel.modelingSnapQuery
import com.isycat.ditto3d.kernel.modelingVertexSlide

private const val JVM_VEC3_FLOATS = 3
private const val JVM_SNAP_NX = 3
private const val JVM_SNAP_NY = 4
private const val JVM_SNAP_NZ = 5

internal class JvmModelingOperations(private val actor: JvmSceneActor) : SceneModelingOperations {
    override suspend fun loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float): Int = actor.runOnKernel {
        it.modelingLoopCutMulti(meshId, startEdge, cuts, offset).faceCount
    }

    override suspend fun edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): Int = actor.runOnKernel {
        it.modelingEdgeSlide(meshId, factor, clamp, even)
    }

    override suspend fun vertexSlide(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): Int = actor.runOnKernel {
        it.modelingVertexSlide(meshId, ModelingVertexSlideArgs(factor, guideDir.x, guideDir.y, guideDir.z, clamp))
    }

    override suspend fun knifeCutPolyline(meshId: Long, points: List<Vec3>, viewDir: Vec3): Int {
        if (points.size < 2) return 0
        val flat = FloatArray(points.size * JVM_VEC3_FLOATS)
        points.forEachIndexed { idx, p ->
            flat[idx * JVM_VEC3_FLOATS] = p.x
            flat[idx * JVM_VEC3_FLOATS + 1] = p.y
            flat[idx * JVM_VEC3_FLOATS + 2] = p.z
        }
        val vd = floatArrayOf(viewDir.x, viewDir.y, viewDir.z)
        return actor.runOnKernel { it.modelingKnifeCut(meshId, flat, vd).faceCount }
    }

    override suspend fun bisectPlane(meshId: Long, params: BisectToolParams): Int = actor.runOnKernel {
        it.modelingBisectPlane(
            meshId,
            ModelingBisectArgs(
                ox = params.origin.x,
                oy = params.origin.y,
                oz = params.origin.z,
                nx = params.normal.x,
                ny = params.normal.y,
                nz = params.normal.z,
                clearInner = params.clearInner,
                clearOuter = params.clearOuter,
                fillCap = params.fillCap,
            ),
        ).faceCount
    }

    override suspend fun bridgeEdgeLoops(meshId: Long, segments: Int): Int = actor.runOnKernel {
        it.modelingBridgeSelectedLoops(meshId, segments).faceCount
    }

    override suspend fun gridFill(meshId: Long, span: Int, offset: Int): Int = actor.runOnKernel {
        it.modelingGridFill(meshId, span, offset).faceCount
    }

    override suspend fun snapQuery(ignoreMeshId: Long, point: Vec3, target: SnapTargetKind, maxDist: Float): SnapQueryHit? {
        if (target.mask == 0) return null
        return actor.runOnKernel {
            val hit = it.modelingSnapQuery(ModelingSnapArgs(ignoreMeshId, point.x, point.y, point.z, target.mask, maxDist))
                ?: return@runOnKernel null
            val arr = hit.posNrm6
            SnapQueryHit(
                position = Vec3(arr[0], arr[1], arr[2]),
                normal = Vec3(arr[JVM_SNAP_NX], arr[JVM_SNAP_NY], arr[JVM_SNAP_NZ]),
                kind = SnapTargetKind.fromMask(hit.kind),
            )
        }
    }
}
