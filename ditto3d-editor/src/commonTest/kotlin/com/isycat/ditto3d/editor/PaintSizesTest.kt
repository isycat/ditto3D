package com.isycat.ditto3d.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaintSizesTest {
    @Test
    fun aLargeTextureNeedsAComputerThatHoldsIt() {
        assertEquals(4096, maxPaintResolutionWith(memory = 0), "Unknown memory")
        assertEquals(4096, maxPaintResolutionWith(16 * GIB))
        assertEquals(8192, maxPaintResolutionWith(32 * GIB - 300 * MIB), "Part of the memory is often taken by the hardware")
    }

    @Test
    fun sizesAreOfferedAlsoAfterTheMemoryLimitWasRead() {
        assertTrue(paintMemoryLimit > 0)
        assertEquals(listOf(512, 1024, 2048, 4096), paintSizes.take(4))
        assertEquals(maxPaintResolution, paintSizes.last())
    }

    @Test
    fun paintKeepsAQuarterOfTheMemory() {
        assertEquals(4 * GIB, paintMemoryLimitWith(memory = 0))
        assertEquals(4 * GIB, paintMemoryLimitWith(8 * GIB))
        assertEquals(16 * GIB, paintMemoryLimitWith(64 * GIB))
    }

    @Test
    fun severalTilesFitInOneTexture() {
        assertEquals(maxPaintResolution, tileSizeFor(Int.MAX_VALUE, tiles = 1))
        for (tiles in 2..10) assertTrue(tileSizeFor(Int.MAX_VALUE, tiles) * minOf(tiles, 4) <= 16384, "$tiles tiles")
    }

    private companion object {
        const val MIB = 1L shl 20
        const val GIB = 1L shl 30
    }
}
