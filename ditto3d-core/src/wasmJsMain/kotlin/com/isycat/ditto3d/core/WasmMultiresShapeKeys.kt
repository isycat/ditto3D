@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

internal class WasmMultiresOperations(private val actor: WasmSceneActor) : SceneMultiresOperations {
    private fun strPayload(vararg items: String): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun info(meshId: Long): MultiresInfo {
        val res = actor.worker.command("multiresInfo", strPayload(meshId.toString())).await<JsArray<JsNumber>>()
        return MultiresInfo(
            levelCount = res[0]?.toInt() ?: 0,
            activeLevel = res[1]?.toInt() ?: 0,
        )
    }

    override suspend fun addLevel(meshId: Long): Int =
        actor.worker.command("multiresOp", strPayload(meshId.toString(), "add")).await<JsNumber>().toInt()

    override suspend fun switchLevel(meshId: Long, targetLevel: Int): Boolean =
        actor.worker.command("multiresOp", strPayload(meshId.toString(), "switch", targetLevel.toString())).await<JsNumber>().toInt() != 0

    override suspend fun conformBase(meshId: Long): Boolean =
        actor.worker.command("multiresOp", strPayload(meshId.toString(), "conform")).await<JsNumber>().toInt() != 0

    override suspend fun applyBase(meshId: Long): Boolean =
        actor.worker.command("multiresOp", strPayload(meshId.toString(), "apply")).await<JsNumber>().toInt() != 0

    override suspend fun rebuildSubdivisions(meshId: Long, maxLevels: Int): Int =
        actor.worker.command("multiresOp", strPayload(meshId.toString(), "rebuild", maxLevels.toString())).await<JsNumber>().toInt()

    override suspend fun applyMeshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int): Int = actor.worker.command(
        "sculptMeshFilter",
        strPayload(meshId.toString(), filterKind.toString(), strength.toString(), iterations.toString()),
    ).await<JsNumber>().toInt()
}

internal class WasmShapeKeyOperations(private val actor: WasmSceneActor) : SceneShapeKeyOperations {
    private fun strPayload(vararg items: String): JsArray<JsString> {
        val arr = JsArray<JsString>()
        items.forEachIndexed { idx, s -> arr[idx] = s.toJsString() }
        return arr
    }

    override suspend fun list(meshId: Long): List<ShapeKeyInfo> {
        val rows = actor.worker.command("shapeKeysList", strPayload(meshId.toString())).await<JsArray<JsString>>()
        val count = rows.length / FIELDS_PER_KEY
        return List(count) { idx ->
            val base = idx * FIELDS_PER_KEY
            ShapeKeyInfo(
                index = idx,
                name = rows[base]?.toString() ?: "Key",
                weight = rows[base + 1]?.toString()?.toFloatOrNull() ?: 0f,
                muted = rows[base + 2]?.toString() == "1",
            )
        }
    }

    override suspend fun captureBasis(meshId: Long): Boolean =
        actor.worker.command("shapeKeyOp", strPayload(meshId.toString(), "captureBasis")).await<JsNumber>().toInt() != 0

    override suspend fun resetToBasis(meshId: Long): Boolean =
        actor.worker.command("shapeKeyOp", strPayload(meshId.toString(), "resetBasis")).await<JsNumber>().toInt() != 0

    override suspend fun addFromCurrent(meshId: Long, name: String): Int =
        actor.worker.command("shapeKeyOp", strPayload(meshId.toString(), "add", name)).await<JsNumber>().toInt()

    override suspend fun setWeight(meshId: Long, keyIndex: Int, weight: Float): Boolean = actor.worker.command(
        "shapeKeyOp",
        strPayload(meshId.toString(), "weight", keyIndex.toString(), weight.toString()),
    ).await<JsNumber>().toInt() != 0

    override suspend fun setMuted(meshId: Long, keyIndex: Int, muted: Boolean): Boolean = actor.worker.command(
        "shapeKeyOp",
        strPayload(meshId.toString(), "mute", keyIndex.toString(), if (muted) "1" else "0"),
    ).await<JsNumber>().toInt() != 0

    override suspend fun remove(meshId: Long, keyIndex: Int): Boolean = actor.worker.command(
        "shapeKeyOp",
        strPayload(meshId.toString(), "remove", keyIndex.toString()),
    ).await<JsNumber>().toInt() != 0

    override suspend fun bakeMix(meshId: Long, name: String): Int =
        actor.worker.command("shapeKeyOp", strPayload(meshId.toString(), "bakeMix", name)).await<JsNumber>().toInt()

    private companion object {
        const val FIELDS_PER_KEY = 3
    }
}
