package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.auditMesh
import com.isycat.ditto3d.kernel.cadProvenanceOfFace
import com.isycat.ditto3d.kernel.cadSelectByFace
import com.isycat.ditto3d.kernel.repairManifold
import com.isycat.ditto3d.kernel.weightLimitTotal
import com.isycat.ditto3d.kernel.weightMirrorGroup
import com.isycat.ditto3d.kernel.weightNormalizeAll
import com.isycat.ditto3d.kernel.weightTransfer

internal class JvmProductionOperations(private val actor: JvmSceneActor) : SceneProductionOperations {
    override suspend fun auditMesh(meshId: Long): MeshAuditReport? = actor.runOnKernel { sc ->
        sc.auditMesh(meshId)?.let { a ->
            MeshAuditReport(
                vertexCount = a.vertexCount,
                edgeCount = a.edgeCount,
                faceCount = a.faceCount,
                triCount = a.triCount,
                boundaryEdges = a.boundaryEdges,
                nonManifoldEdges = a.nonManifoldEdges,
                degenerateTris = a.degenerateTris,
                isWatertight = a.isWatertight,
                surfaceArea = a.surfaceArea,
                signedVolume = a.signedVolume,
            )
        }
    }

    override suspend fun repairManifold(meshId: Long, weldEps: Float): Boolean = actor.runOnKernel {
        it.repairManifold(meshId, weldEps)
    }

    override suspend fun cadProvenanceOfFace(meshId: Long, meshFace: Int): CadFaceProvenance? = actor.runOnKernel { sc ->
        sc.cadProvenanceOfFace(meshId, meshFace)?.let { CadFaceProvenance(it.bodyId, it.faceId) }
    }

    override suspend fun cadSelectByFace(meshId: Long, bodyId: Long, cadFaceId: Int): Int = actor.runOnKernel {
        it.cadSelectByFace(meshId, bodyId, cadFaceId)
    }

    override suspend fun weightMirrorGroup(meshId: Long, srcGroup: Int, dstGroup: Int, autoNormalize: Boolean): Int = actor.runOnKernel {
        it.weightMirrorGroup(meshId, srcGroup, dstGroup, autoNormalize)
    }

    override suspend fun weightTransfer(srcMeshId: Long, dstMeshId: Long): Int = actor.runOnKernel {
        it.weightTransfer(srcMeshId, dstMeshId)
    }

    override suspend fun weightNormalizeAll(meshId: Long, lockActiveGroup: Int): Int = actor.runOnKernel {
        it.weightNormalizeAll(meshId, lockActiveGroup)
    }

    override suspend fun weightLimitTotal(meshId: Long, maxInfluences: Int): Int = actor.runOnKernel {
        it.weightLimitTotal(meshId, maxInfluences)
    }
}
