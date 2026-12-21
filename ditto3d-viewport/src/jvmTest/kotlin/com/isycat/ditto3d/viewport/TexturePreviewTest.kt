package com.isycat.ditto3d.viewport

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
}
