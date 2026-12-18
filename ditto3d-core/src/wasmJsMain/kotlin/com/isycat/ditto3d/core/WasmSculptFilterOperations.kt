@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

internal class WasmSculptFilterOperations(private val actor: WasmSceneActor) : SceneSculptFilterOperations {
    private fun strPayload(vararg items: String): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun setAutoMaskFlags(meshId: Long, flags: Int): Boolean =
        actor.worker.command("sculptSetAutoMask", strPayload(meshId.toString(), flags.toString())).await<JsNumber>().toInt() != 0

    override suspend fun autoMaskFlags(meshId: Long): Int =
        actor.worker.command("sculptGetAutoMask", strPayload(meshId.toString())).await<JsNumber>().toInt()

    override suspend fun applyClothFilter(meshId: Long, forceKind: Int, strength: Float, substeps: Int): Int = actor.worker.command(
        "sculptClothFilter",
        strPayload(meshId.toString(), forceKind.toString(), strength.toString(), substeps.toString()),
    ).await<JsNumber>().toInt()

    override suspend fun applyColorFilter(meshId: Long, filterKind: Int, param: ColorFilterParam, strength: Float): Int =
        actor.worker.command(
            "sculptColorFilter",
            strPayload(
                meshId.toString(),
                filterKind.toString(),
                param.r.toString(),
                param.g.toString(),
                param.b.toString(),
                param.a.toString(),
                strength.toString(),
            ),
        ).await<JsNumber>().toInt()

    override suspend fun transferMeshData(sourceId: Long, targetId: Long, flags: Int, maxDistance: Float): Int = actor.worker.command(
        "meshTransferData",
        strPayload(sourceId.toString(), targetId.toString(), flags.toString(), maxDistance.toString()),
    ).await<JsNumber>().toInt()
}
