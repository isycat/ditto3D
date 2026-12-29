package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.kernel.EditOverlayFlags
import kotlin.math.abs
import kotlin.math.max

/**
 * Immutable CPU-side snapshot of a mesh's 2D UV edges for zero-race rendering in [UvEditorCanvas].
 * Each edge stores 4 floats `[u0, v0, u1, v1]` in [edgePairs] and 1 bitmask byte in [edgeFlags].
 */
class UvOverlaySnapshot(val edgePairs: FloatArray, val edgeFlags: ByteArray, val edgeCount: Int)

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
    private const val CHECKER_SHIFT = 4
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
        val src = backdrop?.takeIf { it.width > 0 && it.height > 0 }
        if (src != null) {
            fillTextureBackdrop(pixels, s, inv, src)
        } else {
            for (y in 0 until s) {
                val row = y * s
                for (x in 0 until s) {
                    pixels[row + x] = checkerColor(x, y)
                }
            }
        }
    }

    private fun fillTextureBackdrop(pixels: IntArray, s: Int, inv: Float, backdrop: Texture2D) {
        val srcW = backdrop.width
        val srcH = backdrop.height
        val xScale = inv * (srcW - 1)
        val yScale = inv * (srcH - 1)
        val srcX = IntArray(s) { (it * xScale).toInt().coerceIn(0, srcW - 1) }
        withTextureLock(backdrop) {
            val source = backdrop.previewSource()
            for (y in 0 until s) {
                val row = y * s
                val py = (y * yScale).toInt().coerceIn(0, srcH - 1)
                val srcRow = py * srcW
                for (x in 0 until s) {
                    pixels[row + x] = source.argbAt(srcRow + srcX[x])
                }
            }
        }
    }

    private fun checkerColor(x: Int, y: Int): Int =
        if ((((x ushr CHECKER_SHIFT) + (y ushr CHECKER_SHIFT)) and 1) == 0) BG_CHECKER_A else BG_CHECKER_B

    private fun drawGrid(pixels: IntArray, s: Int) {
        for (i in 1 until GRID_SUBDIVS) {
            val pos = (s * i) / GRID_SUBDIVS
            for (p in 0 until s) {
                pixels[pos * s + p] = UV_GRID_COLOR
                pixels[p * s + pos] = UV_GRID_COLOR
            }
        }
    }

    private fun drawUvEdges(pixels: IntArray, s: Int, overlay: UvOverlaySnapshot) {
        val pairs = overlay.edgePairs
        val flags = overlay.edgeFlags
        val scale = (s - 1).toFloat()
        val count = minOf(overlay.edgeCount, pairs.size / UV_EDGE_FLOATS, flags.size)
        val seg = UvSegment()
        for (e in 0 until count) {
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
            seg.ax = u0 * scale
            seg.ay = (1f - v0) * scale
            seg.bx = u1 * scale
            seg.by = (1f - v1) * scale
            drawLine(pixels, s, seg, color)
        }
    }

    private class UvSegment {
        var ax: Float = 0f
        var ay: Float = 0f
        var bx: Float = 0f
        var by: Float = 0f
    }

    private fun drawLine(pixels: IntArray, s: Int, seg: UvSegment, color: Int) {
        val outsideX = (seg.ax < 0f && seg.bx < 0f) || (seg.ax >= s && seg.bx >= s)
        val outsideY = (seg.ay < 0f && seg.by < 0f) || (seg.ay >= s && seg.by >= s)
        if (outsideX || outsideY) return
        val dx = seg.bx - seg.ax
        val dy = seg.by - seg.ay
        val steps = max(abs(dx), abs(dy)).toInt().coerceIn(1, s * 2)
        val inv = 1f / steps
        val stepX = dx * inv
        val stepY = dy * inv
        var fx = seg.ax
        var fy = seg.ay
        for (i in 0..steps) {
            val px = fx.toInt()
            val py = fy.toInt()
            if (px in 0 until s && py in 0 until s) {
                pixels[py * s + px] = color
            }
            fx += stepX
            fy += stepY
        }
    }
}
