package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.UvOverlayView
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.math.max

/**
 * Renders a mesh's seam-clean 2D UV layout (`UvOverlayView` corner `[u0, v0, u1, v1]` pairs from
 * `dm_mesh_sync_uv_overlay`) over an optional BaseColor texture backdrop for the UV Editor panel.
 */
object UvCanvasRenderer {
    private const val BG_CHECKER_A = 0xFF23272F.toInt()
    private const val BG_CHECKER_B = 0xFF2B303A.toInt()
    private const val UV_GRID_COLOR = 0xFF3E4552.toInt()
    private const val UV_EDGE_COLOR = 0xFF66B2FF.toInt()
    private const val UV_SEAM_COLOR = 0xFFE55050.toInt()
    private const val CHECKER_CELL = 16
    private const val GRID_SUBDIVS = 4
    private const val UV_PAIR_STRIDE = 16L
    private const val OFFSET_V0 = 4L
    private const val OFFSET_U1 = 8L
    private const val OFFSET_V1 = 12L

    fun render(sizePx: Int, uvOverlay: UvOverlayView?, backdrop: Texture2D? = null): ImageBitmap {
        val s = max(sizePx, 64)
        val pixels = IntArray(s * s)
        drawBackdrop(pixels, s, backdrop)
        drawGrid(pixels, s)
        if (uvOverlay != null) {
            drawUvEdges(pixels, s, uvOverlay)
        }
        return pixels.toViewportImageBitmap(s, s)
    }

    private fun drawBackdrop(pixels: IntArray, s: Int, backdrop: Texture2D?) {
        val inv = 1f / max(s - 1, 1)
        for (y in 0 until s) {
            fillBackdropRow(pixels, y, s, inv, backdrop)
        }
    }

    private fun fillBackdropRow(pixels: IntArray, y: Int, s: Int, inv: Float, backdrop: Texture2D?) {
        val row = y * s
        val v = 1f - y * inv
        for (x in 0 until s) {
            pixels[row + x] = backdrop?.sampleArgb(x * inv, v) ?: checkerColor(x, y)
        }
    }

    private fun checkerColor(x: Int, y: Int): Int = if (((x / CHECKER_CELL) + (y / CHECKER_CELL)) % 2 == 0) BG_CHECKER_A else BG_CHECKER_B

    private fun drawGrid(pixels: IntArray, s: Int) {
        for (i in 1 until GRID_SUBDIVS) {
            val pos = (s * i) / GRID_SUBDIVS
            for (p in 0 until s) {
                pixels[pos * s + p] = UV_GRID_COLOR
                pixels[p * s + pos] = UV_GRID_COLOR
            }
        }
    }

    private fun drawUvEdges(pixels: IntArray, s: Int, overlay: UvOverlayView) {
        val pairs = overlay.uvEdgePairs
        val flags = overlay.uvEdgeFlags
        val scale = (s - 1).toFloat()

        for (e in 0 until overlay.edgeCount) {
            val base = e.toLong() * UV_PAIR_STRIDE
            val u0 = pairs.get(ValueLayout.JAVA_FLOAT, base)
            val v0 = pairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_V0)
            val u1 = pairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_U1)
            val v1 = pairs.get(ValueLayout.JAVA_FLOAT, base + OFFSET_V1)
            val flag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
            val color = if ((flag and EditOverlayView.EDGE_SEAM_BIT) != 0) UV_SEAM_COLOR else UV_EDGE_COLOR
            drawLine(
                pixels,
                s,
                ScreenPoint(u0 * scale, (1f - v0) * scale, 0f),
                ScreenPoint(u1 * scale, (1f - v1) * scale, 0f),
                color,
            )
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
