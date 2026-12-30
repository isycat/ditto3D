package com.isycat.ditto3d.viewport

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals

class TexturePreviewTest {
    @Test
    fun largePreviewReadsOnlySampledPixelsAcrossDabs() {
        var reads = 0
        var paint = 0
        val source = TexturePixelSource { index ->
            reads++
            if (index == 4 * 4096 + 4) paint else 0
        }
        val texture = Texture2D(4096, 2048, pixelSource = source)
        for (color in listOf(0xff336699.toInt(), 0xffaa5511.toInt(), 0)) {
            paint = color
            reads = 0
            texture.markDirtyRectsNative(intArrayOf(4, 4, 1, 1), 1, false)
            val image = texture.previewBitmap()
            assertEquals(512, image.width)
            assertEquals(256, image.height)
            assertEquals(512 * 256, reads)
            val result = IntArray(2)
            image.readPixels(result, width = 2, height = 1)
            assertEquals(color, result[0])
            assertEquals(0, result[1])
        }
    }

    @Test
    fun smallCpuTexturePreservesEveryTexel() {
        val texture = Texture2D(2, 1, intArrayOf(0, 0))
        texture.pixels[1] = 0xff123456.toInt()
        texture.markDirtyRect(1, 0, 1, 1)
        val result = IntArray(2)
        texture.previewBitmap().readPixels(result)
        assertEquals(texture.pixels.toList(), result.toList())
    }

    @Test
    fun dragPreviewEdgeBoundsDimensionsAndPixelReads() {
        var reads = 0
        val source = TexturePixelSource {
            reads++
            0xff4080c0.toInt()
        }
        val texture = Texture2D(2048, 1024, pixelSource = source)
        val dragBmp = texture.previewBitmap(maxEdge = 256)
        assertEquals(256, dragBmp.width)
        assertEquals(128, dragBmp.height)
        assertEquals(256 * 128, reads)

        reads = 0
        val chBmp = texture.channelPreviewBitmap(maxEdge = 256) { (it ushr 8) and 0xFF }
        assertEquals(256, chBmp.width)
        assertEquals(128, chBmp.height)
        assertEquals(256 * 128, reads)
    }

    @Test
    fun nativePixelsPreviewAndChannelMatchExactArgb() {
        val pixels = intArrayOf(
            0xFF112233.toInt(),
            0x80445566.toInt(),
            0xFF778899.toInt(),
            0x40AABBCC.toInt(),
        )
        Arena.ofConfined().use { arena ->
            val seg = arena.allocateFrom(ValueLayout.JAVA_INT, *pixels)
            val tex = nativeTexture2D(2, 2, seg)

            val full = IntArray(4)
            tex.previewBitmap(maxEdge = 2).readPixels(full)
            // Skia BGRA_8888 PREMUL preserves opaque pixels identically.
            assertEquals(pixels[0], full[0])
            assertEquals(pixels[2], full[2])

            val opaque = IntArray(4)
            tex.previewBitmap(maxEdge = 2, opaque = true).readPixels(opaque)
            assertEquals(0xFF445566.toInt(), opaque[1])
            assertEquals(0xFFAABBCC.toInt(), opaque[3])

            val green = IntArray(4)
            tex.channelPreviewBitmap(maxEdge = 2) { (it ushr 8) and 0xFF }.readPixels(green)
            assertEquals(0xFF222222.toInt(), green[0])
            assertEquals(0xFF555555.toInt(), green[1])
            assertEquals(0xFF888888.toInt(), green[2])
            assertEquals(0xFFBBBBBB.toInt(), green[3])

            val cpuTex = Texture2D(2, 2, pixels.copyOf())
            for (shift in listOf(0, 8, 16, 24)) {
                val expected = IntArray(4)
                val nativeShift = IntArray(4)
                val cpuShift = IntArray(4)
                tex.channelPreviewBitmap(maxEdge = 2) { (it ushr shift) and 0xFF }.readPixels(expected)
                tex.channelPreviewBitmap(maxEdge = 2, bitShift = shift).readPixels(nativeShift)
                cpuTex.channelPreviewBitmap(maxEdge = 2, bitShift = shift).readPixels(cpuShift)
                assertEquals(expected.toList(), nativeShift.toList())
                assertEquals(expected.toList(), cpuShift.toList())

                val expectedHalf = IntArray(1)
                val nativeHalf = IntArray(1)
                val cpuHalf = IntArray(1)
                tex.channelPreviewBitmap(maxEdge = 1) { (it ushr shift) and 0xFF }.readPixels(expectedHalf)
                tex.channelPreviewBitmap(maxEdge = 1, bitShift = shift).readPixels(nativeHalf)
                cpuTex.channelPreviewBitmap(maxEdge = 1, bitShift = shift).readPixels(cpuHalf)
                assertEquals(expectedHalf[0], nativeHalf[0])
                assertEquals(expectedHalf[0], cpuHalf[0])
            }
        }
    }
}
