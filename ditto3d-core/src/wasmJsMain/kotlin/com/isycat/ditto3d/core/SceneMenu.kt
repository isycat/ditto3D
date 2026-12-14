@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlinx.coroutines.await

/** Keep both mesh handles at full u64 precision across the worker boundary. */
suspend fun WasmSceneActor.sceneMenu(op: String, meshId: Long, vararg args: Number, other: Long = 0L): String {
    val values = JsArray<JsNumber>()
    args.forEachIndexed { index, value -> values[index] = value.toDouble().toJsNumber() }
    val request = menuRequest(op, meshId.toString(), other.toString(), values)
    return worker.command("sceneMenu", request).await<JsAny>().toString()
}

private fun menuRequest(op: String, id: String, other: String, args: JsArray<JsNumber>): JsAny =
    js("({op, id: BigInt(id), other: BigInt(other), args})")
