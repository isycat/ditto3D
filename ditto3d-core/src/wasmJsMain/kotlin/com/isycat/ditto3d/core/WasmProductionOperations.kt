@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

private const val WASM_AUDIT_FIELDS = 10
private const val AUDIT_IDX_TRI = 3
private const val AUDIT_IDX_BOUNDARY = 4
private const val AUDIT_IDX_NON_MANIFOLD = 5
private const val AUDIT_IDX_DEGEN = 6
private const val AUDIT_IDX_WATERTIGHT = 7
private const val AUDIT_IDX_AREA = 8
private const val AUDIT_IDX_VOLUME = 9

internal class WasmProductionOperations(private val actor: WasmSceneActor) : SceneProductionOperations {
    private fun payload(items: List<String>): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun auditMesh(meshId: Long): MeshAuditReport? {
        val raw = actor.worker.command("productionAuditMesh", payload(listOf(meshId.toString()))).await<JsArray<JsString>>()
        if (raw.length < WASM_AUDIT_FIELDS) return null
        fun i(idx: Int): Int = raw[idx]?.toString()?.toIntOrNull() ?: 0
        fun f(idx: Int): Float = raw[idx]?.toString()?.toFloatOrNull() ?: 0f
        return MeshAuditReport(
            vertexCount = i(0),
            edgeCount = i(1),
            faceCount = i(2),
            triCount = i(AUDIT_IDX_TRI),
            boundaryEdges = i(AUDIT_IDX_BOUNDARY),
            nonManifoldEdges = i(AUDIT_IDX_NON_MANIFOLD),
            degenerateTris = i(AUDIT_IDX_DEGEN),
            isWatertight = i(AUDIT_IDX_WATERTIGHT) != 0,
            surfaceArea = f(AUDIT_IDX_AREA),
            signedVolume = f(AUDIT_IDX_VOLUME),
        )
    }

    override suspend fun repairManifold(meshId: Long, weldEps: Float): Boolean = actor.worker.command(
        "productionRepairManifold",
        payload(listOf(meshId.toString(), weldEps.toString())),
    ).await<JsNumber>().toInt() != 0

    override suspend fun cadProvenanceOfFace(meshId: Long, meshFace: Int): CadFaceProvenance? {
        val raw = actor.worker.command(
            "productionCadProvenance",
            payload(listOf(meshId.toString(), meshFace.toString())),
        ).await<JsArray<JsString>>()
        if (raw.length < 2) return null
        val bodyId = raw[0]?.toString()?.toLongOrNull() ?: 0L
        if (bodyId == 0L) return null
        return CadFaceProvenance(bodyId, raw[1]?.toString()?.toIntOrNull() ?: 0)
    }

    override suspend fun cadSelectByFace(meshId: Long, bodyId: Long, cadFaceId: Int): Int = actor.worker.command(
        "productionCadSelect",
        payload(listOf(meshId.toString(), bodyId.toString(), cadFaceId.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun weightMirrorGroup(meshId: Long, srcGroup: Int, dstGroup: Int, autoNormalize: Boolean): Int = actor.worker.command(
        "productionWeightMirror",
        payload(listOf(meshId.toString(), srcGroup.toString(), dstGroup.toString(), if (autoNormalize) "1" else "0")),
    ).await<JsNumber>().toInt()

    override suspend fun weightTransfer(srcMeshId: Long, dstMeshId: Long): Int = actor.worker.command(
        "productionWeightTransfer",
        payload(listOf(srcMeshId.toString(), dstMeshId.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun weightNormalizeAll(meshId: Long, lockActiveGroup: Int): Int = actor.worker.command(
        "productionWeightNormalize",
        payload(listOf(meshId.toString(), lockActiveGroup.toString())),
    ).await<JsNumber>().toInt()

    override suspend fun weightLimitTotal(meshId: Long, maxInfluences: Int): Int = actor.worker.command(
        "productionWeightLimit",
        payload(listOf(meshId.toString(), maxInfluences.toString())),
    ).await<JsNumber>().toInt()
}
