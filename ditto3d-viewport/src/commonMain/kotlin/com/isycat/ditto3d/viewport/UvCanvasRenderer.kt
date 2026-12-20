package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.kernel.EditOverlayFlags
import kotlin.math.abs
import kotlin.math.max

/**
 * Renders a mesh's seam-clean 2D UV layout ([UvOverlaySnapshot] corner `[u0, v0, u1, v1]` pairs)
 * over an optional BaseColor texture backdrop for the UV Editor preview across all platforms.
 */
object UvCanvasRenderer {
    internal const val BG_CHECKER_A = 0xFF23272F.toInt()
    internal const val BG_CHECKER_B = 0xFF2B303A.toInt()
    internal const val UV_GRID_COLOR = 0xFF3E4552.toInt()
    internal const val UV_EDGE_COLOR = 0xFF66B2FF.toInt()
    internal const val UV_SEAM_COLOR = 0xFFE55050.toInt()
    internal const val UV_CUT_COLOR = 0xFFFF8C3B.toInt()
    private const val MIN_PREVIEW_PX = 64
    private const val CHECKER_CELL = 16
    private const val GRID_SUBDIVS = 4
    private const val UV_EDGE_FLOATS = 4
    private const val OFFSET_V0 = 1
    private const val OFFSET_U1 = 2
    private const val OFFSET_V1 = 3

    fun render(sizePx: Int, uvOverlay: UvOverlaySnapshot?, backdrop: Texture2D? = null): ImageBitmap {
        val (s, pixels) = renderPixels(sizePx, uvOverlay, backdrop)
        return pixels.toViewportImageBitmap(s, s)
    }

    internal fun renderPixels(sizePx: Int, uvOverlay: UvOverlaySnapshot?, backdrop: Texture2D? = null): Pair<Int, IntArray> {
        val s = max(sizePx, MIN_PREVIEW_PX)
        val pixels = IntArray(s * s)
        drawBackdrop(pixels, s, backdrop)
        drawGrid(pixels, s)
        if (uvOverlay != null && uvOverlay.edgeCount > 0) {
            drawUvEdges(pixels, s, uvOverlay)
        }
        return s to pixels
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

    private const val MAX_PREVIEW_LINES = 150_000

    private fun drawUvEdges(pixels: IntArray, s: Int, overlay: UvOverlaySnapshot) {
        val pairs = overlay.edgePairs
        val flags = overlay.edgeFlags
        val scale = (s - 1).toFloat()
        val count = minOf(overlay.edgeCount, pairs.size / UV_EDGE_FLOATS, flags.size)
        val stride = if (count > MAX_PREVIEW_LINES) (count / MAX_PREVIEW_LINES).coerceAtLeast(1) else 1
        var e = 0
        while (e < count) {
            val base = e * UV_EDGE_FLOATS
            val u0 = pairs[base]
            val v0 = pairs[base + OFFSET_V0]
            val u1 = pairs[base + OFFSET_U1]
            val v1 = pairs[base + OFFSET_V1]
            val flag = flags[e].toInt()
            val color = when {
                (flag and EditOverlayFlags.EDGE_SEAM_BIT) != 0 -> UV_SEAM_COLOR
                (flag and EditOverlayFlags.EDGE_UV_CUT_BIT) != 0 -> UV_CUT_COLOR
                else -> UV_EDGE_COLOR
            }
            drawLine(pixels, s, UvSegment(u0 * scale, (1f - v0) * scale, u1 * scale, (1f - v1) * scale), color)
            e += stride
        }
    }

    private class UvSegment(val ax: Float, val ay: Float, val bx: Float, val by: Float)

    private fun drawLine(pixels: IntArray, s: Int, seg: UvSegment, color: Int) {
        val dx = seg.bx - seg.ax
        val dy = seg.by - seg.ay
        val steps = max(abs(dx), abs(dy)).toInt().coerceIn(1, s * 2)
        val inv = 1f / steps
        for (i in 0..steps) {
            val px = (seg.ax + dx * i * inv).toInt()
            val py = (seg.ay + dy * i * inv).toInt()
            if (px in 0 until s && py in 0 until s) {
                pixels[py * s + px] = color
            }
        }
    }
}
