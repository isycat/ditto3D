@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.dittomat

import kotlin.js.Promise

@JsModule("./material-evaluator.mjs")
@JsName("MaterialWorker")
external class MaterialWorker {
    /** [baked] lists the maps of the mesh that the material is on, as the paint command `bakedMaps` returns them. */
    fun evaluate(material: String, channel: String?, size: Int, baked: JsAny? = definedExternally): Promise<JsArray<JsAny?>>
    fun close()
}
