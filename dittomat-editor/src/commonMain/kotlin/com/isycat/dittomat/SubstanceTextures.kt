package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceResult
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.linearToSrgb
import com.isycat.ditto3d.viewport.srgbToLinear
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The pictures of a graph as square maps of [edge] pixels. */
internal fun substanceTextures(graph: SubstanceGraph, results: List<SubstanceResult>, edge: Int): PbrTextureSet {
    val byId = results.associateBy { it.output }
    val pictures = graph.channels().mapNotNull { (channel, id) -> byId[id]?.let { channel to Sampled(it, edge) } }.toMap()
    val packer = TexturePacker(pictures, edge)
    packer.packAll()
    return PbrTextureSet(
        baseColor = Texture2D(edge, edge, packer.base),
        aorm = Texture2D(edge, edge, packer.surface),
        emissive = pictures[SubstanceChannel.Emissive]?.let { glow(it, edge) },
    )
}

private class TexturePacker(pictures: Map<SubstanceChannel, Sampled>, private val edge: Int) {
    val base = IntArray(edge * edge)
    val surface = IntArray(edge * edge)

    // A graph without a color shows its first picture, for a mask to read.
    private val color = pictures[SubstanceChannel.BaseColor] ?: pictures[SubstanceChannel.Diffuse] ?: pictures.values.firstOrNull()
    private val metallicPic = pictures[SubstanceChannel.Metallic]
    private val specular = if (metallicPic == null) pictures[SubstanceChannel.Specular] else null
    private val opacityPic = pictures[SubstanceChannel.Opacity]
    private val glossPic = pictures[SubstanceChannel.Glossiness]
    private val roughPic = pictures[SubstanceChannel.Roughness]
    private val heightPic = pictures[SubstanceChannel.Height]
    private val occPic = pictures[SubstanceChannel.Occlusion]
    private val rgb = FloatArray(RGB)
    private val specRgb = FloatArray(RGB)
    private val lightScratch = FloatArray(RGB)
    private val shineScratch = FloatArray(RGB)

    fun packAll() {
        if (canPackRowsFast()) {
            packAllRowsFast()
            return
        }
        var at = 0
        for (y in 0 until edge) {
            color?.prepareRow(y)
            metallicPic?.prepareRow(y)
            specular?.prepareRow(y)
            opacityPic?.prepareRow(y)
            glossPic?.prepareRow(y)
            roughPic?.prepareRow(y)
            heightPic?.prepareRow(y)
            occPic?.prepareRow(y)
            for (x in 0 until edge) {
                packPixel(at++, x, y)
            }
        }
    }

    private fun canPackRowsFast(): Boolean = specular == null &&
        listOfNotNull(color, metallicPic, opacityPic, glossPic, roughPic, heightPic, occPic).all { it.isSameSize }

    private fun packAllRowsFast() {
        val alphaRow = opacityPic?.let { IntArray(edge) }
        val surfaceRows = SurfaceRowBuffers(
            height = heightPic?.let { IntArray(edge) },
            occ = occPic?.let { IntArray(edge) },
            rough = if (glossPic != null || roughPic != null) IntArray(edge) else null,
            metal = metallicPic?.let { IntArray(edge) },
        )
        for (y in 0 until edge) {
            val rowOff = y * edge
            packBaseRowFast(y, rowOff, alphaRow)
            packSurfaceRowFast(y, rowOff, surfaceRows)
        }
    }

    private fun packBaseRowFast(y: Int, rowOff: Int, alphaRow: IntArray?) {
        if (alphaRow != null) opacityPic?.readRowGrayBytes(y, alphaRow)
        when {
            color != null -> color.readRowArgb(y, base, rowOff, alphaRow)
            alphaRow != null -> {
                for (x in 0 until edge) base[rowOff + x] = (alphaRow[x] shl ALPHA_SHIFT) or MID_GRAY_RGB
            }
            else -> base.fill(DEFAULT_BASE_ARGB, rowOff, rowOff + edge)
        }
    }

    private fun packSurfaceRowFast(y: Int, rowOff: Int, rows: SurfaceRowBuffers) {
        rows.height?.let { heightPic?.readRowGrayBytes(y, it) }
        rows.occ?.let { occPic?.readRowGrayBytes(y, it) }
        rows.rough?.let { dst ->
            if (glossPic != null) {
                glossPic.readRowGrayBytes(y, dst, invert = true)
            } else {
                roughPic?.readRowGrayBytes(y, dst)
            }
        }
        rows.metal?.let { metallicPic?.readRowGrayBytes(y, it) }
        if (rows.allPresent) {
            packSurfaceRowAll(rowOff, rows)
        } else {
            packSurfaceRowPartial(rowOff, rows)
        }
    }

    private fun packSurfaceRowAll(rowOff: Int, rows: SurfaceRowBuffers) {
        val heightRow = checkNotNull(rows.height)
        val occRow = checkNotNull(rows.occ)
        val roughRow = checkNotNull(rows.rough)
        val metalRow = checkNotNull(rows.metal)
        for (x in 0 until edge) {
            surface[rowOff + x] = (heightRow[x] shl ALPHA_SHIFT) or
                (occRow[x] shl RED_SHIFT) or
                (roughRow[x] shl GREEN_SHIFT) or
                metalRow[x]
        }
    }

    private fun packSurfaceRowPartial(rowOff: Int, rows: SurfaceRowBuffers) {
        surface.fill(rows.defaultMask, rowOff, rowOff + edge)
        rows.height?.let { orShiftedRow(rowOff, it, ALPHA_SHIFT) }
        rows.occ?.let { orShiftedRow(rowOff, it, RED_SHIFT) }
        rows.rough?.let { orShiftedRow(rowOff, it, GREEN_SHIFT) }
        rows.metal?.let { metalRow ->
            for (x in 0 until edge) surface[rowOff + x] = surface[rowOff + x] or metalRow[x]
        }
    }

    private fun orShiftedRow(rowOff: Int, srcRow: IntArray, shift: Int) {
        for (x in 0 until edge) surface[rowOff + x] = surface[rowOff + x] or (srcRow[x] shl shift)
    }

    private class SurfaceRowBuffers(val height: IntArray?, val occ: IntArray?, val rough: IntArray?, val metal: IntArray?) {
        val allPresent: Boolean = (height != null && occ != null).and(rough != null && metal != null)
        val defaultMask: Int = (if (height == null) DEFAULT_HEIGHT_BYTE shl ALPHA_SHIFT else 0) or
            (if (occ == null) BYTE_MAX shl RED_SHIFT else 0) or
            (if (rough == null) DEFAULT_ROUGH_BYTE shl GREEN_SHIFT else 0)
    }

    private fun packPixel(at: Int, x: Int, y: Int) {
        readRgb(color, x, y, rgb, MID_GRAY)
        val metal = computeMetal(x, y)
        val opacity = opacityPic?.gray(x, y) ?: color?.alpha(x, y) ?: 1f
        base[at] = argb(opacity, rgb[0], rgb[1], rgb[2])
        val rough = glossPic?.let { 1f - it.gray(x, y) } ?: roughPic?.gray(x, y) ?: ROUGH
        val height = heightPic?.gray(x, y) ?: NO_HEIGHT
        val occ = occPic?.gray(x, y) ?: 1f
        surface[at] = argb(height, occ, rough, metal)
    }

    private fun computeMetal(x: Int, y: Int): Float {
        val spec = specular ?: return metallicPic?.gray(x, y) ?: 0f
        readRgb(spec, x, y, specRgb, 0f)
        return metalFrom(rgb, specRgb, lightScratch, shineScratch)
    }

    private fun readRgb(src: Sampled?, x: Int, y: Int, dst: FloatArray, fallback: Float) {
        if (src != null) {
            src.readRgb(x, y, dst)
        } else {
            dst[0] = fallback
            dst[1] = fallback
            dst[2] = fallback
        }
    }
}

private fun glow(picture: Sampled, edge: Int): Texture2D {
    val pixels = IntArray(edge * edge)
    if (picture.isSameEightBit) {
        for (y in 0 until edge) {
            picture.readRowMappedOpaque(y, pixels, y * edge, SRGB_BYTE_TO_LINEAR_BYTE)
        }
        return Texture2D(edge, edge, pixels)
    }
    val rgb = FloatArray(RGB)
    var at = 0
    for (y in 0 until edge) {
        picture.prepareRow(y)
        for (x in 0 until edge) {
            picture.readRgb(x, y, rgb)
            pixels[at++] = argb(
                1f,
                srgbToLinear(rgb[0]),
                srgbToLinear(rgb[1]),
                srgbToLinear(rgb[2]),
            )
        }
    }
    return Texture2D(edge, edge, pixels)
}

private const val MID_GRAY = 0.72f
private const val MID_GRAY_BYTE = 184
private const val ROUGH = 0.5f
private const val DEFAULT_ROUGH_BYTE = 128
private const val DEFAULT_HEIGHT_BYTE = 128
private const val BYTE_COUNT = 256
private const val ROUND_HALF = 0.5f

/** Neither raised nor lowered. */
internal const val NO_HEIGHT = 0.5f
private const val RGB = 3
private const val ALPHA = 3
private const val RGBA = 4

/** A result at the places of a square of [edge] pixels, whatever its own size is. */
private class Sampled(private val result: SubstanceResult, edge: Int) {
    private val srcW = result.width
    private val srcH = result.height
    private val hasColor = result.hasColor
    private val sameWidth = srcW == edge
    private val same = sameWidth && srcH == edge
    val isSameSize: Boolean get() = same
    val isSameEightBit: Boolean get() = same && result.isEightBit

    fun readRowGrayBytes(y: Int, dst: IntArray, invert: Boolean = false) = result.readRowGrayBytes(y, dst, invert)

    fun readRowArgb(y: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) = result.readRowArgb(y, dst, dstOffset, alphaBytes)

    fun readRowMappedOpaque(y: Int, dst: IntArray, dstOffset: Int, lut: IntArray) = result.readRowMappedOpaque(y, dst, dstOffset, lut)
    private val channels = result.channels
    private val outEdge = edge
    private val scaleY = srcH.toFloat() / edge
    private val x0Table: IntArray
    private val x1Table: IntArray
    private val acrossTable: FloatArray
    private val rawRowScratch: FloatArray
    private var rowDown: Float = 0f
    private var cachedY0: Int = -1
    private var cachedY1: Int = -1
    private var row0Buf: FloatArray
    private var row1Buf: FloatArray
    private val grayRgb = FloatArray(RGB)

    init {
        if (same) {
            x0Table = IntArray(0)
            x1Table = IntArray(0)
            acrossTable = FloatArray(0)
            rawRowScratch = FloatArray(0)
            row0Buf = FloatArray(0)
            row1Buf = FloatArray(0)
        } else if (sameWidth) {
            x0Table = IntArray(0)
            x1Table = IntArray(0)
            acrossTable = FloatArray(0)
            rawRowScratch = FloatArray(0)
            row0Buf = FloatArray(edge * channels)
            row1Buf = FloatArray(edge * channels)
        } else {
            val scaleX = srcW.toFloat() / edge
            val stride = channels
            x0Table = IntArray(edge)
            x1Table = IntArray(edge)
            acrossTable = FloatArray(edge)
            rawRowScratch = FloatArray(srcW * stride)
            row0Buf = FloatArray(edge * stride)
            row1Buf = FloatArray(edge * stride)
            for (x in 0 until edge) {
                val u = (x + HALF) * scaleX - HALF
                val left = floor(u).toInt()
                val x0 = wrap(left, srcW)
                x0Table[x] = x0 * stride
                x1Table[x] = (if (x0 + 1 < srcW) x0 + 1 else 0) * stride
                acrossTable[x] = u - left
            }
        }
    }

    private fun fillHorizontalRow(srcY: Int, dst: FloatArray) {
        if (sameWidth) {
            result.readRowFloats(srcY, dst)
            return
        }
        result.readRowFloats(srcY, rawRowScratch)
        when (channels) {
            1 -> interpolateRowGray(dst)
            RGB -> interpolateRowRgb(dst)
            RGBA -> interpolateRowRgba(dst)
            else -> interpolateRowGeneric(dst)
        }
    }

    private fun interpolateRowGray(dst: FloatArray) {
        val src = rawRowScratch
        val x0s = x0Table
        val x1s = x1Table
        val across = acrossTable
        for (x in 0 until outEdge) {
            val c0 = src[x0s[x]]
            dst[x] = c0 + (src[x1s[x]] - c0) * across[x]
        }
    }

    private fun interpolateRowRgb(dst: FloatArray) {
        val src = rawRowScratch
        val x0s = x0Table
        val x1s = x1Table
        val across = acrossTable
        var out = 0
        for (x in 0 until outEdge) {
            val o0 = x0s[x]
            val o1 = x1s[x]
            val f = across[x]
            val c0 = src[o0]
            val c1 = src[o0 + 1]
            val c2 = src[o0 + 2]
            dst[out] = c0 + (src[o1] - c0) * f
            dst[out + 1] = c1 + (src[o1 + 1] - c1) * f
            dst[out + 2] = c2 + (src[o1 + 2] - c2) * f
            out += RGB
        }
    }

    private fun interpolateRowRgba(dst: FloatArray) {
        val src = rawRowScratch
        val x0s = x0Table
        val x1s = x1Table
        val across = acrossTable
        var out = 0
        for (x in 0 until outEdge) {
            val o0 = x0s[x]
            val o1 = x1s[x]
            val f = across[x]
            val c0 = src[o0]
            val c1 = src[o0 + 1]
            val c2 = src[o0 + 2]
            val c3 = src[o0 + ALPHA]
            dst[out] = c0 + (src[o1] - c0) * f
            dst[out + 1] = c1 + (src[o1 + 1] - c1) * f
            dst[out + 2] = c2 + (src[o1 + 2] - c2) * f
            dst[out + ALPHA] = c3 + (src[o1 + ALPHA] - c3) * f
            out += RGBA
        }
    }

    private fun interpolateRowGeneric(dst: FloatArray) {
        val src = rawRowScratch
        val x0s = x0Table
        val x1s = x1Table
        val across = acrossTable
        val stride = channels
        var out = 0
        for (x in 0 until outEdge) {
            val o0 = x0s[x]
            val o1 = x1s[x]
            val f = across[x]
            for (c in 0 until stride) {
                val c0 = src[o0 + c]
                dst[out + c] = c0 + (src[o1 + c] - c0) * f
            }
            out += stride
        }
    }

    fun prepareRow(y: Int) {
        if (same) return
        val v = (y + HALF) * scaleY - HALF
        val top = floor(v).toInt()
        val y0 = wrap(top, srcH)
        val y1 = if (y0 + 1 < srcH) y0 + 1 else 0
        rowDown = v - top
        if (y0 == cachedY0 && y1 == cachedY1) return
        if (y0 == cachedY1) {
            val tmp = row0Buf
            row0Buf = row1Buf
            row1Buf = tmp
            cachedY0 = y0
            if (y1 == y0) {
                row0Buf.copyInto(row1Buf)
            } else {
                fillHorizontalRow(y1, row1Buf)
            }
            cachedY1 = y1
            return
        }
        if (y0 != cachedY0) {
            fillHorizontalRow(y0, row0Buf)
            cachedY0 = y0
        }
        if (y1 == y0) {
            row0Buf.copyInto(row1Buf)
        } else if (y1 != cachedY1) {
            fillHorizontalRow(y1, row1Buf)
        }
        cachedY1 = y1
    }

    private fun verticalBlend(idx: Int): Float {
        val upper = row0Buf[idx]
        return upper + (row1Buf[idx] - upper) * rowDown
    }

    fun value(x: Int, y: Int, channel: Int): Float {
        val from = if (hasColor) channel else 0
        if (same) return result.value(x, y, from)
        return verticalBlend(x * channels + from)
    }

    fun readRgb(x: Int, y: Int, dst: FloatArray) {
        if (!hasColor) {
            val g = if (same) result.value(x, y, 0) else verticalBlend(x)
            dst[0] = g
            dst[1] = g
            dst[2] = g
            return
        }
        if (same) {
            result.readRgb(x, y, dst)
            return
        }
        val base = x * channels
        val r0 = row0Buf
        val r1 = row1Buf
        val down = rowDown
        val u0 = r0[base]
        val u1 = r0[base + 1]
        val u2 = r0[base + 2]
        dst[0] = u0 + (r1[base] - u0) * down
        dst[1] = u1 + (r1[base + 1] - u1) * down
        dst[2] = u2 + (r1[base + 2] - u2) * down
    }

    fun gray(x: Int, y: Int): Float {
        if (!hasColor) return if (same) result.value(x, y, 0) else verticalBlend(x)
        readRgb(x, y, grayRgb)
        return RED * grayRgb[0] + GREEN * grayRgb[1] + BLUE * grayRgb[2]
    }

    fun alpha(x: Int, y: Int): Float = if (hasColor) value(x, y, ALPHA) else 1f

    private fun wrap(index: Int, limit: Int): Int = when {
        index in 0 until limit -> index
        index == -1 -> limit - 1
        index == limit -> 0
        else -> index.mod(limit)
    }

    private companion object {
        const val HALF = 0.5f
    }
}

private const val DIELECTRIC = 0.04f
private const val INV_NON_DIELECTRIC = 1f / (1f - DIELECTRIC)
private const val EPSILON = 1e-4f

/**
 * How metallic a surface is that a diffuse and a specular color describe, both sRGB, as the glTF description of the two ways
 * works it out. Turns [diffuse] into the base color.
 */
private fun metalFrom(diffuse: FloatArray, specular: FloatArray, light: FloatArray, shine: FloatArray): Float {
    light[0] = srgbToLinear(diffuse[0])
    light[1] = srgbToLinear(diffuse[1])
    light[2] = srgbToLinear(diffuse[2])
    shine[0] = srgbToLinear(specular[0])
    shine[1] = srgbToLinear(specular[1])
    shine[2] = srgbToLinear(specular[2])
    val strongest = max(shine[0], max(shine[1], shine[2]))
    val metal = solveMetal(brightness(light), brightness(shine), 1f - strongest)
    val diffScale = (1f - strongest) * INV_NON_DIELECTRIC / max(1f - metal, EPSILON)
    val invMetal = 1f / max(metal, EPSILON)
    val dielecTerm = DIELECTRIC * (1f - metal)
    val weight = metal * metal
    val invWeight = 1f - weight
    for (channel in 0..2) {
        val fromDiffuse = light[channel] * diffScale
        val fromSpecular = (shine[channel] - dielecTerm) * invMetal
        diffuse[channel] = linearToSrgb((fromDiffuse * invWeight + fromSpecular * weight).coerceIn(0f, 1f))
    }
    return metal
}

private fun solveMetal(diffuse: Float, specular: Float, left: Float): Float {
    if (specular < DIELECTRIC) return 0f
    val doubled = 2f * DIELECTRIC
    val b = diffuse * left / (1f - DIELECTRIC) + specular - doubled
    val root = sqrt(max(b * b + 2f * doubled * (specular - DIELECTRIC), 0f))
    return ((root - b) / doubled).coerceIn(0f, 1f)
}

private fun brightness(color: FloatArray): Float = sqrt(weighted { color[it] * color[it] })

/** How bright red, green and blue are to the eye together. */
private inline fun weighted(value: (Int) -> Float): Float = RED * value(0) + GREEN * value(1) + BLUE * value(2)

private const val RED = 0.299f
private const val GREEN = 0.587f
private const val BLUE = 0.114f

/** Four shares of 1 as a pixel. */
internal fun argb(alpha: Float, red: Float, green: Float, blue: Float): Int {
    fun byte(value: Float, shift: Int): Int {
        val clamped = when {
            value <= 0f -> 0
            value >= 1f -> BYTE_MAX
            else -> (value * BYTE_MAX + ROUND_HALF).toInt().coerceIn(0, BYTE_MAX)
        }
        return clamped shl shift
    }
    return byte(alpha, ALPHA_SHIFT) or byte(red, RED_SHIFT) or byte(green, GREEN_SHIFT) or byte(blue, 0)
}

private const val ALPHA_SHIFT = 24
internal const val RED_SHIFT = 16
internal const val GREEN_SHIFT = 8
internal const val BYTE_MAX = 255
private const val MID_GRAY_RGB = (MID_GRAY_BYTE shl RED_SHIFT) or (MID_GRAY_BYTE shl GREEN_SHIFT) or MID_GRAY_BYTE
private const val DEFAULT_BASE_ARGB = (BYTE_MAX shl ALPHA_SHIFT) or MID_GRAY_RGB
private val SRGB_BYTE_TO_LINEAR_BYTE = IntArray(BYTE_COUNT) {
    (srgbToLinear(it * (1f / BYTE_MAX)) * BYTE_MAX).roundToInt().coerceIn(0, BYTE_MAX)
}
