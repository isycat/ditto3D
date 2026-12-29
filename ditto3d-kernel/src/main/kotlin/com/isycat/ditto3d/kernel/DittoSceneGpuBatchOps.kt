package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val RECT_STRIDE = 4

fun DittoSceneGpuViewport.uploadTextureRectsBgra(
    texKey: Long,
    batch: GpuTextureRectBatch,
    fullPixelsArgb: IntArray,
    revision: Long,
): Boolean {
    val fn = gpu.dmGpuUploadTextureRectsBgra ?: return false
    if (!canUploadTexture(texKey, batch.fullWidth, batch.fullHeight, fullPixelsArgb.size)) return false
    val rectInts = batch.rectCount * RECT_STRIDE
    if (batch.rectCount <= 0 || batch.rectsXywh.size < rectInts) return batch.rectCount == 0
    val count = batch.fullWidth * batch.fullHeight
    return Arena.ofConfined().use { arena ->
        val rectsSeg = arena.allocate(ValueLayout.JAVA_INT, rectInts.toLong())
        MemorySegment.copy(batch.rectsXywh, 0, rectsSeg, ValueLayout.JAVA_INT, 0L, rectInts)
        val pixSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
        MemorySegment.copy(fullPixelsArgb, 0, pixSeg, ValueLayout.JAVA_INT, 0L, count)
        val ok = fn.invokeExact(
            gpuPtr,
            texKey,
            batch.fullWidth,
            batch.fullHeight,
            rectsSeg,
            batch.rectCount,
            pixSeg,
            revision,
        ) as Int
        ok != 0
    }
}

/** Zero-copy off-heap batched sub-rect upload directly from a native ARGB `MemorySegment`. */
fun DittoSceneGpuViewport.uploadTextureRectsBgraSegment(
    texKey: Long,
    batch: GpuTextureRectBatch,
    fullPixelsSeg: MemorySegment,
    revision: Long,
): Boolean {
    val fn = gpu.dmGpuUploadTextureRectsBgra ?: return false
    if (!canUploadSegment(texKey, batch.fullWidth, batch.fullHeight, fullPixelsSeg)) return false
    val rectInts = batch.rectCount * RECT_STRIDE
    if (batch.rectCount <= 0 || batch.rectsXywh.size < rectInts) return batch.rectCount == 0
    return Arena.ofConfined().use { arena ->
        val rectsSeg = arena.allocate(ValueLayout.JAVA_INT, rectInts.toLong())
        MemorySegment.copy(batch.rectsXywh, 0, rectsSeg, ValueLayout.JAVA_INT, 0L, rectInts)
        val ok = fn.invokeExact(
            gpuPtr,
            texKey,
            batch.fullWidth,
            batch.fullHeight,
            rectsSeg,
            batch.rectCount,
            fullPixelsSeg,
            revision,
        ) as Int
        ok != 0
    }
}
