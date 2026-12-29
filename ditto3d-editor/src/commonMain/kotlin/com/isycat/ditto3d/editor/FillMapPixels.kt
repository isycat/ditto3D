package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.srgbToLinear
import kotlin.math.roundToInt

/** Bottom-up ARGB maps for `setFillPbrMaps`. */
internal class FillMapPixels(
    val width: Int,
    val height: Int,
    val baseArgb: IntArray,
    val aormArgb: IntArray,
    /** Linear light, unlike the sRGB base color. Its alpha tells how bright it is, see [PbrTextureSet.hasGlowStrength]. */
    val emissiveArgb: IntArray,
    /** Tangent normals, for a surface that has any. */
    val normalArgb: IntArray? = null,
)

/**
 * Converts an imported top-down [PbrTextureSet] (FBX/GLB companion maps) into bottom-up ARGB buffers
 * suitable for `setFillPbrMaps`, forcing AORM alpha to neutral height (`0x80`) because imported
 * AORM PNG alpha is opacity rather than height. Emissive pictures are sRGB, and become linear.
 */
internal fun importedFillMaps(imported: PbrTextureSet): FillMapPixels? {
    // A plain colour is a picture of one texel, which must not shrink the others.
    val finest = listOfNotNull(imported.baseColor, imported.aorm, imported.emissive, imported.normal).maxByOrNull { it.width * it.height }
    if (finest == null) return null
    val w = finest.width
    val h = finest.height
    if (w <= 0 || h <= 0) return null
    return FillMapPixels(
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
        emissiveArgb = sampleImportedMapFlippedY(
            imported.emissive,
            w,
            h,
            ScenePaintLayers.OPAQUE_ALPHA,
            forceAlpha = ScenePaintLayers.OPAQUE_ALPHA.takeUnless { imported.hasGlowStrength },
        ).also { if (imported.emissive != null) decodeSrgb(it) },
        normalArgb = imported.normal?.let { sampleImportedMapFlippedY(it, w, h, ScenePaintLayers.FLAT_NORMAL_ARGB, forceAlpha = null) },
    )
}

/** Maps of an evaluated material, whose AORM alpha is height. */
internal fun materialFillMaps(material: PbrTextureSet, size: Int): FillMapPixels = FillMapPixels(
    width = size,
    height = size,
    baseArgb = sampleImportedMapFlippedY(material.baseColor, size, size, ScenePaintLayers.DEFAULT_GREY_ARGB, forceAlpha = null),
    aormArgb = sampleImportedMapFlippedY(material.aorm, size, size, ScenePaintLayers.DEFAULT_AORM_ARGB, forceAlpha = null),
    emissiveArgb = sampleImportedMapFlippedY(material.emissive, size, size, ScenePaintLayers.OPAQUE_ALPHA, forceAlpha = null),
)

private const val BYTE_MAX = 0xFF
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/** The linear byte for every sRGB byte. */
private val SRGB_TO_LINEAR = IntArray(BYTE_MAX + 1) { byte ->
    (srgbToLinear(byte.toFloat() / BYTE_MAX) * BYTE_MAX).roundToInt()
}

/** Turns the colors of [argb] from sRGB to linear in place. Alpha stays. */
private fun decodeSrgb(argb: IntArray) {
    fun linear(pixel: Int, shift: Int) = SRGB_TO_LINEAR[(pixel ushr shift) and BYTE_MAX] shl shift
    for (i in argb.indices) {
        val px = argb[i]
        argb[i] = (px and ScenePaintLayers.RGB_MASK.inv()) or linear(px, RED_SHIFT) or linear(px, GREEN_SHIFT) or linear(px, 0)
    }
}

private fun sampleImportedMapFlippedY(tex: Texture2D?, dstW: Int, dstH: Int, fallback: Int, forceAlpha: Int?): IntArray {
    val out = IntArray(dstW * dstH)
    val src = tex?.takeIf { it.width > 0 && it.height > 0 }?.pixels?.takeIf { it.size >= tex.width * tex.height }
    if (src == null) {
        out.fill(fallback)
    } else if (tex.width == 1 && tex.height == 1) {
        val px = src[0]
        out.fill(if (forceAlpha != null) (px and ScenePaintLayers.RGB_MASK) or forceAlpha else px)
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
    val srcX = IntArray(dstW) { (it * sw) / dstW }
    if (forceAlpha != null) {
        for (y in 0 until dstH) {
            val srcRow = (((dstH - 1 - y) * sh) / dstH) * sw
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                out[dstRow + x] = (src[srcRow + srcX[x]] and ScenePaintLayers.RGB_MASK) or forceAlpha
            }
        }
    } else {
        for (y in 0 until dstH) {
            val srcRow = (((dstH - 1 - y) * sh) / dstH) * sw
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                out[dstRow + x] = src[srcRow + srcX[x]]
            }
        }
    }
}
