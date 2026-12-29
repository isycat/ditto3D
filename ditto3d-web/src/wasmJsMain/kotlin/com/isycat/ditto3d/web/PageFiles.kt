package com.isycat.ditto3d.web

import com.isycat.compose.ditto.DittoFonts
import com.isycat.ditto3d.core.await
import kotlinx.browser.window
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.w3c.fetch.Response
import toolkit.ui.useDittoFonts

/** The bytes of a file beside the page. */
@OptIn(ExperimentalWasmJsInterop::class)
internal suspend fun fetchBytes(file: String): ByteArray {
    val response = window.fetch(file).await<Response>()
    check(response.ok) { "$file answered ${response.status}" }
    return Int8Array(response.arrayBuffer().await<ArrayBuffer>()).toByteArray()
}

/** Gives the interface the ditto design's fonts, which the page already fetches as it loads. The browser's own stay if one is missing. */
internal suspend fun loadDittoFonts() {
    runCatching {
        val files = coroutineScope {
            DittoFonts.files.map { name -> async { name to fetchBytes("./ditto-fonts/$name") } }.awaitAll().toMap()
        }
        useDittoFonts(files::getValue)
    }
}
