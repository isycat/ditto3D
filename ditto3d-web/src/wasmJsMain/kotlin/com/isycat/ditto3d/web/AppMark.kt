package com.isycat.ditto3d.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

private const val APP_MARK_FILE = "./ditto3d-mark.png"

/**
 * The app's mark, the same picture the desktop title bar shows. Its place stays empty until it arrives, so that the
 * stand-in for a missing mark never flashes up first. Null only if the site lacks it.
 */
@Composable
internal fun rememberAppMark(): Painter? {
    var mark by remember { mutableStateOf<Painter?>(EmptyMark) }
    LaunchedEffect(Unit) { mark = loadAppMark() }
    return mark
}

private object EmptyMark : Painter() {
    override val intrinsicSize = Size.Unspecified

    override fun DrawScope.onDraw() = Unit
}

private suspend fun loadAppMark(): Painter? = runCatching {
    BitmapPainter(Image.makeFromEncoded(fetchBytes(APP_MARK_FILE)).toComposeImageBitmap(), filterQuality = FilterQuality.Medium)
}.getOrNull()
