@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

private fun packet(op: String, id: String, args: JsArray<JsNumber>): JsAny = js("({op, id: BigInt(id), args})")

private fun snapshotRequest(id: String, version: Int, op: String): JsAny = js("({id: BigInt(id), version, op})")

suspend fun WasmSceneActor.surfaceSnapshot(id: Long, version: Int = 0): JsAny =
    worker.command("surfaceSnapshot", snapshotRequest(id.toString(), version, "")).await()

suspend fun WasmSceneActor.inputCommand(op: String, id: Long, args: List<Number>): DoubleArray {
    val values = JsArray<JsNumber>()
    args.forEachIndexed { index, value -> values[index] = value.toDouble().toJsNumber() }
    val result = worker.command("input", packet(op, id.toString(), values)).await<JsArray<JsNumber>>()
    return DoubleArray(result.length) { result[it]!!.toDouble() }
}

external interface SelectionCenter : JsAny {
    val x: Float
    val y: Float
    val z: Float
}

external interface SelectionInfo : JsAny {
    val vertices: Int
    val edges: Int
    val faces: Int
    val center: SelectionCenter?
}

external interface WorkerSceneEdit : JsAny {
    val selection: SelectionInfo
}

suspend fun WasmSceneActor.editSnapshot(id: Long, context: EditContext, version: Int = 0): WorkerSceneEdit =
    worker.command("editSnapshot", snapshotRequest(id.toString(), version, context.name)).await()
