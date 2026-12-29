package com.isycat.ditto3d.editor

/** The largest texture that this computer has the memory to paint on. */
internal expect val maxPaintResolution: Int

/** What [PaintMemoryLimit] allows here. */
internal expect val paintMemoryLimit: Long

/** The sizes that textures and baked maps are offered in. */
internal val paintSizes: List<Int> get() = listOf(512, 1024, 2048, USUAL_LARGEST, LARGEST).filter { it <= maxPaintResolution }

private const val GIB = 1L shl 30

private const val LARGEST = 8192
private const val USUAL_LARGEST = 4096

/** Below this much memory, a computer paints at 4096 at most: one object at 8192 can take 11 GB. "24 GB" are often a bit less. */
private const val LEAST_FOR_8K = 22 * GIB

private const val LEAST_LIMIT = 4 * GIB
private const val SHARE_FOR_PAINT = 4

internal fun maxPaintResolutionWith(memory: Long): Int = if (memory >= LEAST_FOR_8K) LARGEST else USUAL_LARGEST

/** A quarter of the memory. One material at 8192 fills the least limit, and with nothing else kept, each change of object takes seconds. */
internal fun paintMemoryLimitWith(memory: Long): Long = (memory / SHARE_FOR_PAINT).coerceAtLeast(LEAST_LIMIT)

/** The largest size to ask for with so many UV tiles. */
internal fun largestTileOf(tiles: Int): Int =
    if (tiles > 1) maxPaintResolution.coerceAtMost(ScenePaintLayers.MAX_UDIM_TILE_RES) else maxPaintResolution
