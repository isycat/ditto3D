@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.dittomat

import kotlin.js.Promise

@JsModule("./material-evaluator.mjs")
@JsName("MaterialWorker")
external class MaterialWorker {
    fun evaluate(material: String, channel: String?, size: Int): Promise<JsArray<JsAny?>>
    fun close()
}
