package com.isycat.ditto3d.web

import com.isycat.ditto3d.core.await
import kotlinx.browser.window
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.w3c.fetch.Response

/** The bytes of a file beside the page. */
@OptIn(ExperimentalWasmJsInterop::class)
internal suspend fun fetchBytes(file: String): ByteArray {
    val response = window.fetch(file).await<Response>()
    check(response.ok) { "$file answered ${response.status}" }
    return Int8Array(response.arrayBuffer().await<ArrayBuffer>()).toByteArray()
}
