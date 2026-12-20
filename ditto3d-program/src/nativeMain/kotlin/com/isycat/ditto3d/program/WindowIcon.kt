package com.isycat.ditto3d.program

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.skiaCanvas
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import toolkit.files.programDirectory
import toolkit.files.systemFiles

/**
 * Native window/taskbar icon loaded from `ditto3d.png` placed beside the executable (matching `dittoCODE`'s
 * `WindowIcon`), with a deterministic vector fallback if the PNG is absent.
 */
internal class BesideWindowIcon private constructor(private val picture: Image) : Painter() {
    override val intrinsicSize: Size = Size(picture.width.toFloat(), picture.height.toFloat())

    override fun DrawScope.onDraw() {
        drawIntoCanvas { canvas ->
            canvas.skiaCanvas.drawImageRect(
                picture,
                Rect.makeWH(picture.width.toFloat(), picture.height.toFloat()),
                Rect.makeWH(size.width, size.height),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                null,
                true,
            )
        }
    }

    companion object {
        private const val ICON_FILE = "ditto3d.png"
        private const val TITLE_BAR_MARK_FILE = "ditto3d-mark.png"

        fun loadOrFallback(): Painter = loadBeside(ICON_FILE) ?: WindowIcon

        fun loadTitleBarOrFallback(): Painter = loadBeside(TITLE_BAR_MARK_FILE) ?: loadOrFallback()

        private fun loadBeside(fileName: String): Painter? = programDirectory()
            ?.resolve(fileName)
            ?.let { file -> runCatching { runBlocking { systemFiles.read(file) } }.getOrNull() }
            ?.let { bytes -> runCatching { Image.makeFromEncoded(bytes) }.getOrNull() }
            ?.let(::BesideWindowIcon)
    }
}

internal object WindowIcon : Painter() {
    private const val INTRINSIC_PX = 256f
    private const val VIEWBOX_SIZE = 16f
    private const val TILE_ARC_RATIO = 0.22f
    private const val BORDER_STROKE_RATIO = 0.032f
    private const val TILE_MARK_PAD = 0.14f

    private val TILE_BG = Color(0xFF1D1C28)
    private val TILE_BORDER = Color(0xFF363545)
    private val MARK_FILL = Color(0xFFBCB1F1)

    override val intrinsicSize: Size = Size(INTRINSIC_PX, INTRINSIC_PX)

    override fun DrawScope.onDraw() {
        val side = minOf(size.width, size.height)
        val strokeWidth = maxOf(1f, side * BORDER_STROKE_RATIO)
        val inset = strokeWidth * 0.5f
        val rectSize = Size(side - strokeWidth, side - strokeWidth)
        val radius = CornerRadius(side * TILE_ARC_RATIO, side * TILE_ARC_RATIO)
        drawRoundRect(TILE_BG, Offset(inset, inset), rectSize, radius)
        drawRoundRect(TILE_BORDER, Offset(inset, inset), rectSize, radius, style = Stroke(strokeWidth))
        drawBrandMark(side)
    }

    private fun DrawScope.drawBrandMark(side: Float) {
        val pad = side * TILE_MARK_PAD
        val scale = (side - pad * 2f) / VIEWBOX_SIZE
        fun px(x: Float): Float = pad + x * scale
        fun py(y: Float): Float = pad + y * scale

        val mainForm = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(px(7.4f), py(1.9f))
            cubicTo(px(10.6f), py(1.6f), px(13.6f), py(3.6f), px(14.0f), py(6.7f))
            cubicTo(px(14.3f), py(9.2f), px(12.6f), py(11.4f), px(10.6f), py(12.6f))
            cubicTo(px(8.7f), py(13.8f), px(6.2f), py(14.5f), px(4.1f), py(13.4f))
            cubicTo(px(2.1f), py(12.4f), px(1.5f), py(9.8f), px(2.3f), py(7.6f))
            cubicTo(px(3.0f), py(5.7f), px(4.6f), py(5.0f), px(4.9f), py(3.7f))
            cubicTo(px(5.2f), py(2.6f), px(6.0f), py(2.0f), px(7.4f), py(1.9f))
            close()

            moveTo(px(4.7f), py(9.7f))
            cubicTo(px(6.3f), py(11.1f), px(9.2f), py(10.3f), px(10.8f), py(8.2f))
            cubicTo(px(11.3f), py(7.5f), px(10.9f), py(6.7f), px(10.1f), py(7.0f))
            cubicTo(px(8.6f), py(7.6f), px(6.7f), py(8.1f), px(5.1f), py(8.6f))
            cubicTo(px(4.4f), py(8.8f), px(4.2f), py(9.3f), px(4.7f), py(9.7f))
            close()
        }

        val accentDrop = Path().apply {
            moveTo(px(2.8f), py(2.5f))
            cubicTo(px(3.8f), py(2.1f), px(4.6f), py(3.1f), px(4.0f), py(4.0f))
            cubicTo(px(3.5f), py(4.7f), px(2.4f), py(4.8f), px(2.0f), py(4.0f))
            cubicTo(px(1.7f), py(3.3f), px(2.1f), py(2.7f), px(2.8f), py(2.5f))
            close()
        }

        drawPath(mainForm, MARK_FILL)
        drawPath(accentDrop, MARK_FILL)
    }
}
