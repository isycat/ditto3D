package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.kernel.EditOverlayView
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.math.max

/**
 * Renders a mesh's live 2D UV layout (`EditOverlayView.attributes.uv0Xy` + `edges.edgePairs`)
 * over an optional BaseColor texture backdrop for the UV Editor panel.
 */
object UvCanvasRenderer {
    private const val BG_CHECKER_A = 0xFF23272F.toInt()
    private const val BG_CHECKER_B = 0xFF2B303A.toInt()
    private const val UV_GRID_COLOR = 0xFF3E4552.toInt()
    private const val UV_EDGE_COLOR = 0xFF66B2FF.toInt()
    private const val UV_SEAM_COLOR = 0xFFE55050.toInt()
    private const val CHECKER_CELL = 16
    private const val GRID_SUBDIVS = 4
    private const val EDGE_STRIDE = 8L
    private const val OFFSET_Y = 4L

    fun render(sizePx: Int, overlay: EditOverlayView?, backdrop: Texture2D? = null): ImageBitmap {
        val s = max(sizePx, 64)
        val pixels = IntArray(s * s)
        drawBackdrop(pixels, s, backdrop)
        drawGrid(pixels, s)
        if (overlay != null) {
            drawUvEdges(pixels, s, overlay)
        }
        return pixels.toViewportImageBitmap(s, s)
    }

    private fun drawBackdrop(pixels: IntArray, s: Int, backdrop: Texture2D?) {
        val inv = 1f / max(s - 1, 1)
        for (y in 0 until s) {
            val row = y * s
            for (x in 0 until s) {
                pixels[row + x] = backdropPixel(x, y, inv, backdrop)
            }
        }
    }

    private fun backdropPixel(x: Int, y: Int, inv: Float, backdrop: Texture2D?): Int = backdrop?.sampleArgb(x * inv, 1f - y * inv)
        ?: if (((x / CHECKER_CELL) + (y / CHECKER_CELL)) % 2 == 0) BG_CHECKER_A else BG_CHECKER_B

    private fun drawGrid(pixels: IntArray, s: Int) {
        for (i in 1 until GRID_SUBDIVS) {
            val pos = (s * i) / GRID_SUBDIVS
            for (p in 0 until s) {
                pixels[pos * s + p] = UV_GRID_COLOR
                pixels[p * s + pos] = UV_GRID_COLOR
            }
        }
    }

    private fun drawUvEdges(pixels: IntArray, s: Int, overlay: EditOverlayView) {
        val uvSeg = overlay.attributes.uv0Xy ?: return
        val pairs = overlay.edges.edgePairs
        val flags = overlay.edges.edgeFlags
        val vCount = overlay.vertexCount
        val scale = (s - 1).toFloat()

        for (e in 0 until overlay.edges.edgeCount) {
            val eBase = e.toLong() * EDGE_STRIDE
            val a = pairs.get(ValueLayout.JAVA_INT, eBase)
            val b = pairs.get(ValueLayout.JAVA_INT, eBase + OFFSET_Y)
            if (a !in 0 until vCount || b !in 0 until vCount) continue
            val u0 = uvSeg.get(ValueLayout.JAVA_FLOAT, a.toLong() * EDGE_STRIDE)
            val v0 = uvSeg.get(ValueLayout.JAVA_FLOAT, a.toLong() * EDGE_STRIDE + OFFSET_Y)
            val u1 = uvSeg.get(ValueLayout.JAVA_FLOAT, b.toLong() * EDGE_STRIDE)
            val v1 = uvSeg.get(ValueLayout.JAVA_FLOAT, b.toLong() * EDGE_STRIDE + OFFSET_Y)
            val flag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
            val color = if ((flag and EditOverlayView.EDGE_SEAM_BIT) != 0) UV_SEAM_COLOR else UV_EDGE_COLOR
            drawLine(pixels, s, ScreenPoint(u0 * scale, (1f - v0) * scale, 0f), ScreenPoint(u1 * scale, (1f - v1) * scale, 0f), color)
        }
    }

    private fun drawLine(pixels: IntArray, s: Int, a: ScreenPoint, b: ScreenPoint, color: Int) {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val steps = max(abs(dx), abs(dy)).toInt().coerceIn(1, s * 2)
        val inv = 1f / steps
        for (i in 0..steps) {
            val px = (a.x + dx * i * inv).toInt()
            val py = (a.y + dy * i * inv).toInt()
            if (px in 0 until s && py in 0 until s) {
                pixels[py * s + px] = color
            }
        }
    }
}
