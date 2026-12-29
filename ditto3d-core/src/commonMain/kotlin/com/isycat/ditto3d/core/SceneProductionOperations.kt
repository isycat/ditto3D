package com.isycat.ditto3d.core

/** 3D-Print / Manifold Audit metrics returned by `SceneProductionOperations.auditMesh`. */
data class MeshAuditReport(
    val vertexCount: Int,
    val edgeCount: Int,
    val faceCount: Int,
    val triCount: Int,
    val boundaryEdges: Int,
    val nonManifoldEdges: Int,
    val degenerateTris: Int,
    val isWatertight: Boolean,
    val surfaceArea: Float,
    val signedVolume: Float,
)

/** Originating dittoCAD B-Rep provenance for a mesh face. */
data class CadFaceProvenance(val bodyId: Long, val faceId: Int)

private const val DEFAULT_REPAIR_WELD = 0.001f
private const val GAME_MAX_INFLUENCES = 4

/** Cross-platform 3D-Print Manifold Audit/Repair, dittoCAD Bridge & Game-Asset Weighting (`D3D-39`). */
interface SceneProductionOperations {
    suspend fun auditMesh(meshId: Long): MeshAuditReport? = null
    suspend fun repairManifold(meshId: Long, weldEps: Float = DEFAULT_REPAIR_WELD): Boolean = false
    suspend fun cadProvenanceOfFace(meshId: Long, meshFace: Int): CadFaceProvenance? = null
    suspend fun cadSelectByFace(meshId: Long, bodyId: Long, cadFaceId: Int): Int = 0
    suspend fun weightMirrorGroup(meshId: Long, srcGroup: Int, dstGroup: Int, autoNormalize: Boolean = true): Int = 0
    suspend fun weightTransfer(srcMeshId: Long, dstMeshId: Long): Int = 0
    suspend fun weightNormalizeAll(meshId: Long, lockActiveGroup: Int = -1): Int = 0
    suspend fun weightLimitTotal(meshId: Long, maxInfluences: Int = GAME_MAX_INFLUENCES): Int = 0
}

internal object NoOpProductionOperations : SceneProductionOperations
