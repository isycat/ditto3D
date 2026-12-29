package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment

/** A picture with the row at v = 0 first. A [depth] of 0 is 8 bits, 1 is 16 bits and 2 is a float for each component. */
class LayerPixelBuffer(
    val width: Int,
    val height: Int,
    val components: Int,
    val depth: Int,
    val texels: MemorySegment,
    val srgb: Boolean = false,
)

/** Replaces a channel of a paint layer. [coverage] has the size of [pixels], and null means that all of it is painted. */
fun DittoSceneMaterialStack.setLayerPixels(
    layerId: Int,
    channel: Int,
    customName: String?,
    pixels: LayerPixelBuffer,
    coverage: LayerPixelBuffer?,
): Boolean = Arena.ofConfined().use { arena ->
    val set = scene.native.ops.dmMatStackSetLayerPixels.invokeExact(
        stackPtr,
        layerId,
        channel,
        customName?.let { arena.allocateFrom(it) } ?: MemorySegment.NULL,
        pixels.width,
        pixels.height,
        pixels.components,
        pixels.depth,
        pixels.texels,
        if (pixels.srgb) 1 else 0,
        coverage?.depth ?: 0,
        coverage?.texels ?: MemorySegment.NULL,
    ) as Int
    set != 0
}
