package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import kotlin.math.roundToInt

/** The image of a [UvWire] that is on screen. It follows the view at once and is drawn again in the background. */
class UvWireImage internal constructor() {
    private class Drawn(val wire: UvWire, val styles: List<UvLineStyle>, val view: UvWireView, val bitmap: Bitmap) {
        val image = bitmap.asComposeImageBitmap()

        /** Whether the image needs no drawing to show [wanted]: it reaches past the edges, for the view to be moved. */
        fun serves(wire: UvWire, styles: List<UvLineStyle>, wanted: UvWireView): Boolean {
            val left = wanted.originX - view.originX
            val top = wanted.originY - view.originY
            return this.wire === wire && this.styles == styles && view.scale == wanted.scale &&
                left <= 0f && top <= 0f && left + view.width >= wanted.width && top + view.height >= wanted.height
        }
    }

    private var drawn by mutableStateOf<Drawn?>(null)

    internal suspend fun follow(wire: UvWire?, styles: List<UvLineStyle>, wanted: UvWireView) {
        if (wire == null || wanted.width <= 0 || wanted.height <= 0) return show(null)
        if (drawn?.serves(wire, styles, wanted) == true) return
        val marginX = wanted.width / MARGIN_PART
        val marginY = wanted.height / MARGIN_PART
        val view = UvWireView(
            wanted.originX + marginX,
            wanted.originY + marginY,
            wanted.scale,
            wanted.width + 2 * marginX,
            wanted.height + 2 * marginY,
        )
        val bitmap = withContext(Dispatchers.Default) {
            val pixels = wire.draw(view, styles)
            val info = ImageInfo(view.width, view.height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            Bitmap().apply {
                installPixels(info, pixels, view.width * PIXEL_BYTES)
                setImmutable()
            }
        }
        show(Drawn(wire, styles, view, bitmap))
    }

    private fun show(next: Drawn?) {
        val before = drawn
        drawn = next
        // An image takes as much memory as the window, and zooming makes many, so none waits to be collected.
        before?.bitmap?.close()
    }

    internal fun close() = show(null)

    /** Draws the lines where the tile (0, 0) starts at ([originX], [originY]) and is [scale] pixels wide. */
    fun DrawScope.drawWire(originX: Float, originY: Float, scale: Float) {
        val shown = drawn ?: return
        val ratio = scale / shown.view.scale
        val at = IntOffset((originX - shown.view.originX * ratio).roundToInt(), (originY - shown.view.originY * ratio).roundToInt())
        val size = IntSize((shown.view.width * ratio).roundToInt(), (shown.view.height * ratio).roundToInt())
        drawImage(shown.image, dstOffset = at, dstSize = size, filterQuality = if (ratio == 1f) FilterQuality.None else FilterQuality.Low)
    }

    private companion object {
        const val MARGIN_PART = 8
        const val PIXEL_BYTES = 4
    }
}

/** Keeps an image of [wire] for [view], which is read again whenever what it is made from changes. */
@Composable
fun rememberUvWireImage(wire: UvWire?, styles: List<UvLineStyle>, view: () -> UvWireView): UvWireImage {
    val image = remember { UvWireImage() }
    val wanted by rememberUpdatedState(Triple(wire, styles, view))
    LaunchedEffect(image) {
        snapshotFlow { Triple(wanted.first, wanted.second, wanted.third()) }.conflate().collect { (wire, styles, view) ->
            image.follow(wire, styles, view)
        }
    }
    DisposableEffect(image) { onDispose { image.close() } }
    return image
}
