package com.isycat.ditto3d.core.painting

import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class PaintingPictureTest {
    private fun referenceResize8(src: PaintingPixels, newW: Int, newH: Int): ByteArray {
        val out = ByteArray(newW * newH * src.components)
        val sx = src.width.toFloat() / newW
        val sy = src.height.toFloat() / newH
        var at = 0
        for (y in 0 until newH) {
            val py = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (src.height - 1).toFloat())
            val y0 = py.toInt()
            val y1 = minOf(y0 + 1, src.height - 1)
            val fy = py - y0
            for (x in 0 until newW) {
                val px = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (src.width - 1).toFloat())
                val x0 = px.toInt()
                val x1 = minOf(x0 + 1, src.width - 1)
                val fx = px - x0
                for (c in 0 until src.components) {
                    val v00 = (src.bytes[(y0 * src.width + x0) * src.components + c].toInt() and 0xFF).toFloat()
                    val v10 = (src.bytes[(y0 * src.width + x1) * src.components + c].toInt() and 0xFF).toFloat()
                    val v01 = (src.bytes[(y1 * src.width + x0) * src.components + c].toInt() and 0xFF).toFloat()
                    val v11 = (src.bytes[(y1 * src.width + x1) * src.components + c].toInt() and 0xFF).toFloat()
                    val top = v00 + (v10 - v00) * fx
                    val bot = v01 + (v11 - v01) * fx
                    out[at++] = (top + (bot - top) * fy).roundToInt().toByte()
                }
            }
        }
        return out
    }

    @Test
    fun specializedEightBitResizeMatchesReferenceForAllChannelCounts() {
        for (components in 1..4) {
            val w = 7
            val h = 5
            val bytes = ByteArray(w * h * components) { i -> ((i * 73 + 19) and 0xFF).toByte() }
            val src = PaintingPixels(w, h, components, PictureDepth.Bits8, bytes)
            for ((nw, nh) in listOf(4 to 3, 7 to 10, 14 to 5, 13 to 9)) {
                val actual = src.resizedTo(nw, nh)
                assertEquals(nw, actual.width)
                assertEquals(nh, actual.height)
                assertContentEquals(referenceResize8(src, nw, nh), actual.bytes, "c=$components ${nw}x$nh")
            }
        }
    }

    private fun referenceResize16(src: PaintingPixels, newW: Int, newH: Int): ByteArray {
        val out = ByteArray(newW * newH * src.components * 2)
        val sx = src.width.toFloat() / newW
        val sy = src.height.toFloat() / newH
        var at = 0
        fun u16(atByte: Int): Float = ((src.bytes[atByte].toInt() and 0xFF) or ((src.bytes[atByte + 1].toInt() and 0xFF) shl 8)).toFloat()
        for (y in 0 until newH) {
            val py = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (src.height - 1).toFloat())
            val y0 = py.toInt()
            val y1 = minOf(y0 + 1, src.height - 1)
            val fy = py - y0
            for (x in 0 until newW) {
                val px = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (src.width - 1).toFloat())
                val x0 = px.toInt()
                val x1 = minOf(x0 + 1, src.width - 1)
                val fx = px - x0
                for (c in 0 until src.components) {
                    val v00 = u16(((y0 * src.width + x0) * src.components + c) * 2)
                    val v10 = u16(((y0 * src.width + x1) * src.components + c) * 2)
                    val v01 = u16(((y1 * src.width + x0) * src.components + c) * 2)
                    val v11 = u16(((y1 * src.width + x1) * src.components + c) * 2)
                    val top = v00 + (v10 - v00) * fx
                    val bot = v01 + (v11 - v01) * fx
                    val bits = (top + (bot - top) * fy).roundToInt()
                    out[at++] = bits.toByte()
                    out[at++] = (bits ushr 8).toByte()
                }
            }
        }
        return out
    }

    private fun referenceResizeF32(src: PaintingPixels, newW: Int, newH: Int): ByteArray {
        val out = ByteArray(newW * newH * src.components * 4)
        val sx = src.width.toFloat() / newW
        val sy = src.height.toFloat() / newH
        var at = 0
        fun f32(atByte: Int): Float = Float.fromBits(
            (src.bytes[atByte].toInt() and 0xFF) or
                ((src.bytes[atByte + 1].toInt() and 0xFF) shl 8) or
                ((src.bytes[atByte + 2].toInt() and 0xFF) shl 16) or
                ((src.bytes[atByte + 3].toInt() and 0xFF) shl 24),
        )
        for (y in 0 until newH) {
            val py = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (src.height - 1).toFloat())
            val y0 = py.toInt()
            val y1 = minOf(y0 + 1, src.height - 1)
            val fy = py - y0
            for (x in 0 until newW) {
                val px = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (src.width - 1).toFloat())
                val x0 = px.toInt()
                val x1 = minOf(x0 + 1, src.width - 1)
                val fx = px - x0
                for (c in 0 until src.components) {
                    val v00 = f32(((y0 * src.width + x0) * src.components + c) * 4)
                    val v10 = f32(((y0 * src.width + x1) * src.components + c) * 4)
                    val v01 = f32(((y1 * src.width + x0) * src.components + c) * 4)
                    val v11 = f32(((y1 * src.width + x1) * src.components + c) * 4)
                    val top = v00 + (v10 - v00) * fx
                    val bot = v01 + (v11 - v01) * fx
                    val bits = (top + (bot - top) * fy).toRawBits()
                    out[at++] = bits.toByte()
                    out[at++] = (bits ushr 8).toByte()
                    out[at++] = (bits ushr 16).toByte()
                    out[at++] = (bits ushr 24).toByte()
                }
            }
        }
        return out
    }

    @Test
    fun specializedSixteenBitAndFloatResizeMatchReferenceForAllChannelCounts() {
        for (components in 1..4) {
            val w = 7
            val h = 5
            val bytes16 = ByteArray(w * h * components * 2) { i -> ((i * 53 + 11) and 0xFF).toByte() }
            val src16 = PaintingPixels(w, h, components, PictureDepth.Bits16, bytes16)
            val bytesF32 = ByteArray(w * h * components * 4)
            for (i in 0 until w * h * components) {
                val bits = ((i % 97) / 96f * 2f - 0.5f).toRawBits()
                val off = i * 4
                bytesF32[off] = bits.toByte()
                bytesF32[off + 1] = (bits ushr 8).toByte()
                bytesF32[off + 2] = (bits ushr 16).toByte()
                bytesF32[off + 3] = (bits ushr 24).toByte()
            }
            val srcF32 = PaintingPixels(w, h, components, PictureDepth.Float32, bytesF32)
            for ((nw, nh) in listOf(4 to 3, 7 to 10, 14 to 5, 13 to 9)) {
                assertContentEquals(referenceResize16(src16, nw, nh), src16.resizedTo(nw, nh).bytes, "16 c=$components ${nw}x$nh")
                assertContentEquals(referenceResizeF32(srcF32, nw, nh), srcF32.resizedTo(nw, nh).bytes, "f32 c=$components ${nw}x$nh")
            }
        }
    }
}
