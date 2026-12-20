package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D

internal class ImportedFillMaps(
    val width: Int,
    val height: Int,
    val baseArgb: IntArray,
    val aormArgb: IntArray,
    val emissiveArgb: IntArray,
)

/**
 * Converts an imported top-down [PbrTextureSet] (FBX/GLB companion maps) into bottom-up ARGB buffers
 * suitable for `setFillPbrMaps`, forcing AORM alpha to neutral height (`0x80`) because imported
 * AORM PNG alpha is opacity rather than height.
 */
internal fun prepareImportedFillMaps(imported: PbrTextureSet): ImportedFillMaps? {
    val primary = imported.baseColor ?: imported.aorm ?: imported.emissive ?: imported.normal ?: return null
    val w = primary.width
    val h = primary.height
    if (w <= 0 || h <= 0) return null
    return ImportedFillMaps(
        width = w,
        height = h,
        baseArgb = sampleImportedMapFlippedY(imported.baseColor, w, h, ScenePaintLayers.DEFAULT_GREY_ARGB, forceAlpha = null),
        aormArgb = sampleImportedMapFlippedY(
            imported.aorm,
            w,
            h,
            ScenePaintLayers.DEFAULT_AORM_ARGB,
            forceAlpha = ScenePaintLayers.NEUTRAL_HEIGHT_ALPHA,
        ),
        emissiveArgb = sampleImportedMapFlippedY(imported.emissive, w, h, ScenePaintLayers.OPAQUE_ALPHA, forceAlpha = null),
    )
}

private fun sampleImportedMapFlippedY(tex: Texture2D?, dstW: Int, dstH: Int, fallback: Int, forceAlpha: Int?): IntArray {
    val out = IntArray(dstW * dstH)
    val src = tex?.takeIf { it.width > 0 && it.height > 0 }?.pixels?.takeIf { it.size >= tex.width * tex.height }
    if (src == null) {
        out.fill(fallback)
    } else if (tex.width == dstW && tex.height == dstH) {
        copyFlippedSameSize(src, out, dstW, dstH, forceAlpha)
    } else {
        copyFlippedResampled(tex, out, dstW, dstH, forceAlpha)
    }
    return out
}

private fun copyFlippedSameSize(src: IntArray, out: IntArray, w: Int, h: Int, forceAlpha: Int?) {
    for (y in 0 until h) {
        val srcRow = (h - 1 - y) * w
        val dstRow = y * w
        if (forceAlpha == null) {
            src.copyInto(out, destinationOffset = dstRow, startIndex = srcRow, endIndex = srcRow + w)
        } else {
            for (x in 0 until w) {
                out[dstRow + x] = (src[srcRow + x] and ScenePaintLayers.RGB_MASK) or forceAlpha
            }
        }
    }
}

private fun copyFlippedResampled(tex: Texture2D, out: IntArray, dstW: Int, dstH: Int, forceAlpha: Int?) {
    val src = tex.pixels
    val sw = tex.width
    val sh = tex.height
    for (y in 0 until dstH) {
        val srcRow = (((dstH - 1 - y) * sh) / dstH) * sw
        val dstRow = y * dstW
        for (x in 0 until dstW) {
            val px = src[srcRow + (x * sw) / dstW]
            out[dstRow + x] = if (forceAlpha != null) (px and ScenePaintLayers.RGB_MASK) or forceAlpha else px
        }
    }
}
