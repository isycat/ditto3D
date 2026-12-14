@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import kotlin.js.Promise

internal external interface PickedFile : JsAny {
    val name: String
}

internal external interface BrowserFiles : JsAny {
    fun bytes(size: Int): JsAny
    fun pixels(size: Int): JsAny
    fun length(array: JsAny): Int
    fun get(array: JsAny, index: Int): Int
    fun set(array: JsAny, index: Int, value: Int)
    fun pick(accept: String): Promise<PickedFile?>
    fun read(file: PickedFile): Promise<JsAny>
    fun download(name: String, bytes: JsAny)
}

@JsModule("./browser-files.mjs")
internal external val browserFiles: BrowserFiles
