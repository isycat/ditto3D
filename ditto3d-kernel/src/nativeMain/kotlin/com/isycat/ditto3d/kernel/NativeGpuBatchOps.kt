@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import com.isycat.ditto3d.kernel.cinterop.dm_gpu_upload_texture_rects_bgra
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

private const val RECT_STRIDE = 4

fun NativeGpuContext.uploadTextureRectsBgra(texKey: Long, batch: GpuTextureRectBatch, fullPixelsArgb: IntArray, revision: Long): Boolean {
    val h = handle ?: return false
    if (!isValidUpload(texKey, batch.fullWidth, batch.fullHeight, fullPixelsArgb.size)) return false
    val rectInts = batch.rectCount * RECT_STRIDE
    if (batch.rectCount <= 0 || batch.rectsXywh.size < rectInts) return batch.rectCount == 0
    return batch.rectsXywh.usePinned { rectPin ->
        fullPixelsArgb.usePinned { pixPin ->
            dm_gpu_upload_texture_rects_bgra(
                h,
                texKey.toULong(),
                batch.fullWidth.toUInt(),
                batch.fullHeight.toUInt(),
                rectPin.addressOf(0).reinterpret(),
                batch.rectCount.toUInt(),
                pixPin.addressOf(0).reinterpret(),
                revision.toULong(),
            ) != 0
        }
    }
}
