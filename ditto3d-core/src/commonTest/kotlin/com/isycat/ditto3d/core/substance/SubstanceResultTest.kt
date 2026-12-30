package com.isycat.ditto3d.core.substance

import kotlin.test.Test
import kotlin.test.assertEquals

class SubstanceResultTest {
    @Test
    fun readRowGrayBytes16BitMatchesFloatRoundingForEverySample() {
        val count = 65536
        val bytes = ByteArray(count * 2)
        for (u in 0 until count) {
            bytes[u * 2] = (u and 0xFF).toByte()
            bytes[u * 2 + 1] = ((u ushr 8) and 0xFF).toByte()
        }
        val result = SubstanceResult(PictureInfo("h", width = count, height = 1, channels = 1, bits = 16, offset = 0), bytes)
        val forward = IntArray(count)
        val inverted = IntArray(count)
        result.readRowGrayBytes(0, forward, invert = false)
        result.readRowGrayBytes(0, inverted, invert = true)
        val invScale = 1f / 65535f
        for (u in 0 until count) {
            val expected = ((u * invScale) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val expectedInv = (((1f - u * invScale) * 255f) + 0.5f).toInt().coerceIn(0, 255)
            assertEquals(expected, forward[u], "u=$u")
            assertEquals(expectedInv, inverted[u], "inv u=$u")
        }
    }

    @Test
    fun readRowArgb16BitMatchesFloatRoundingAcrossBoundarySamples() {
        val samples = intArrayOf(0, 1, 128, 129, 256, 257, 32767, 32768, 65406, 65407, 65534, 65535)
        val width = samples.size / 4
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val u = samples[i]
            bytes[i * 2] = (u and 0xFF).toByte()
            bytes[i * 2 + 1] = ((u ushr 8) and 0xFF).toByte()
        }
        val result = SubstanceResult(PictureInfo("c", width = width, height = 1, channels = 4, bits = 16, offset = 0), bytes)
        val argb = IntArray(width)
        result.readRowArgb(0, argb, 0)
        val invScale = 1f / 65535f
        for (x in 0 until width) {
            val r = ((samples[x * 4] * invScale) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val g = ((samples[x * 4 + 1] * invScale) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val b = ((samples[x * 4 + 2] * invScale) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val a = ((samples[x * 4 + 3] * invScale) * 255f + 0.5f).toInt().coerceIn(0, 255)
            assertEquals((a shl 24) or (r shl 16) or (g shl 8) or b, argb[x], "x=$x")
        }
    }
}
