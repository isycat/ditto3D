package com.isycat.ditto3d.editor

import kotlin.math.min

private const val MAX_BRUSH_ALPHA_DIM = 256
private const val RGBA_STRIDE = 4
private const val ALPHA_OFFSET = 3
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val SHIFT_A = 24
private const val BYTE_MASK = 0xFF

internal fun downsampleIfNeeded(w: Int, h: Int, src: FloatArray): Triple<Int, Int, FloatArray> {
    if (w <= MAX_BRUSH_ALPHA_DIM && h <= MAX_BRUSH_ALPHA_DIM) return Triple(w, h, src)
    val scale = min(MAX_BRUSH_ALPHA_DIM.toFloat() / w, MAX_BRUSH_ALPHA_DIM.toFloat() / h)
    val outW = (w * scale).toInt().coerceAtLeast(1)
    val outH = (h * scale).toInt().coerceAtLeast(1)
    val out = FloatArray(outW * outH)
    for (y in 0 until outH) {
        val sy = ((y + 0.5f) * h / outH - 0.5f).toInt().coerceIn(0, h - 1)
        for (x in 0 until outW) {
            val sx = ((x + 0.5f) * w / outW - 0.5f).toInt().coerceIn(0, w - 1)
            out[y * outW + x] = src[sy * w + sx]
        }
    }
    return Triple(outW, outH, out)
}

internal fun downsampleRgbaIfNeeded(w: Int, h: Int, src: ByteArray): Triple<Int, Int, ByteArray> {
    if (w <= MAX_BRUSH_ALPHA_DIM && h <= MAX_BRUSH_ALPHA_DIM) return Triple(w, h, src)
    val scale = min(MAX_BRUSH_ALPHA_DIM.toFloat() / w, MAX_BRUSH_ALPHA_DIM.toFloat() / h)
    val outW = (w * scale).toInt().coerceAtLeast(1)
    val outH = (h * scale).toInt().coerceAtLeast(1)
    val out = ByteArray(outW * outH * RGBA_STRIDE)
    for (y in 0 until outH) {
        val sy = ((y + 0.5f) * h / outH - 0.5f).toInt().coerceIn(0, h - 1)
        for (x in 0 until outW) {
            val sx = ((x + 0.5f) * w / outW - 0.5f).toInt().coerceIn(0, w - 1)
            val sOff = (sy * w + sx) * RGBA_STRIDE
            val dOff = (y * outW + x) * RGBA_STRIDE
            out[dOff] = src[sOff]
            out[dOff + 1] = src[sOff + 1]
            out[dOff + 2] = src[sOff + 2]
            out[dOff + ALPHA_OFFSET] = src[sOff + ALPHA_OFFSET]
        }
    }
    return Triple(outW, outH, out)
}

internal fun argbToRgbaBytes(argbPixels: IntArray): ByteArray {
    val out = ByteArray(argbPixels.size * RGBA_STRIDE)
    for (i in argbPixels.indices) {
        val argb = argbPixels[i]
        val o = i * RGBA_STRIDE
        out[o] = ((argb ushr SHIFT_R) and BYTE_MASK).toByte()
        out[o + 1] = ((argb ushr SHIFT_G) and BYTE_MASK).toByte()
        out[o + 2] = (argb and BYTE_MASK).toByte()
        out[o + ALPHA_OFFSET] = ((argb ushr SHIFT_A) and BYTE_MASK).toByte()
    }
    return out
}
