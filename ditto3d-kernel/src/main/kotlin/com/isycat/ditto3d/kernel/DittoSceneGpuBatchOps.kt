package com.isycat.ditto3d.kernel

import java.lang.foreign.MemorySegment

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
    val rectsSeg = rectStage.stage(batch.rectsXywh, rectInts)
    val pixSeg = texPixelStage.stage(fullPixelsArgb, count)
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
    return ok != 0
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
    val rectsSeg = rectStage.stage(batch.rectsXywh, rectInts)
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
    return ok != 0
}
