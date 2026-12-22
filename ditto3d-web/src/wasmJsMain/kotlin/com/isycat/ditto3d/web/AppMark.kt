package com.isycat.ditto3d.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.jetbrains.skia.Image
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.w3c.fetch.Response

private const val APP_MARK_FILE = "./ditto3d-mark.png"

/** The app's mark, the same picture the desktop title bar shows. Null until it arrives, or if the site lacks it. */
@Composable
internal fun rememberAppMark(): Painter? {
    var mark by remember { mutableStateOf<Painter?>(null) }
    LaunchedEffect(Unit) { mark = loadAppMark() }
    return mark
}

@OptIn(ExperimentalWasmJsInterop::class)
private suspend fun loadAppMark(): Painter? = runCatching {
    val response = window.fetch(APP_MARK_FILE).await<Response>()
    check(response.ok) { "$APP_MARK_FILE answered ${response.status}" }
    val bytes = Int8Array(response.arrayBuffer().await<ArrayBuffer>()).toByteArray()
    BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap(), filterQuality = FilterQuality.Medium)
}.getOrNull()
