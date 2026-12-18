package com.isycat.ditto3d.core

private val ENV_NEUTRAL_TOP = floatArrayOf(0.18f, 0.20f, 0.24f)
private val ENV_NEUTRAL_BOT = floatArrayOf(0.08f, 0.09f, 0.11f)
private val ENV_WARM_TOP = floatArrayOf(0.28f, 0.23f, 0.18f)
private val ENV_WARM_BOT = floatArrayOf(0.11f, 0.09f, 0.08f)
private val ENV_OUTDOOR_TOP = floatArrayOf(0.32f, 0.46f, 0.68f)
private val ENV_OUTDOOR_BOT = floatArrayOf(0.18f, 0.19f, 0.20f)
private val ENV_SUNSET_TOP = floatArrayOf(0.42f, 0.25f, 0.18f)
private val ENV_SUNSET_BOT = floatArrayOf(0.14f, 0.10f, 0.16f)
private val ENV_DARK_TOP = floatArrayOf(0.07f, 0.08f, 0.11f)
private val ENV_DARK_BOT = floatArrayOf(0.03f, 0.03f, 0.04f)

/** HDRI / IBL Studio Lookdev lighting environment preset (`D3D-39`). */
enum class EnvironmentLookdevPreset(val topRgb: FloatArray, val bottomRgb: FloatArray) {
    StudioNeutral(ENV_NEUTRAL_TOP, ENV_NEUTRAL_BOT),
    StudioWarm(ENV_WARM_TOP, ENV_WARM_BOT),
    OutdoorDay(ENV_OUTDOOR_TOP, ENV_OUTDOOR_BOT),
    SunsetGolden(ENV_SUNSET_TOP, ENV_SUNSET_BOT),
    DarkRim(ENV_DARK_TOP, ENV_DARK_BOT),
}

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
