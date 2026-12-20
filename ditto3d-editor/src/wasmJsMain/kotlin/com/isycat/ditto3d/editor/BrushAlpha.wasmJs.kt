package com.isycat.ditto3d.editor

import toolkit.files.FilePath

internal actual suspend fun readBrushAlpha(doc: Ditto3dDocument, file: FilePath): DecodedBrushAlpha? {
    val rgba = WebPlatformImageCodec.decode(readSceneFileBytes(doc.context, file), file.name) ?: return null
    val (width, height, resampledRgba) = downsampleRgbaIfNeeded(rgba.width, rgba.height, argbToRgbaBytes(rgba.argb))
    val (_, _, pixels) = downsampleIfNeeded(rgba.width, rgba.height, brushAlphaPixels(rgba.argb))
    return DecodedBrushAlpha(width, height, pixels, file.name, resampledRgba)
}
