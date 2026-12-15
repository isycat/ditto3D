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
}
