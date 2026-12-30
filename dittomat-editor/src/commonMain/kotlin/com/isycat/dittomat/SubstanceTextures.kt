package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceResult
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.linearToSrgb
import com.isycat.ditto3d.viewport.srgbToLinear
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The pictures of a graph as square maps of [edge] pixels. */
internal suspend fun substanceTextures(graph: SubstanceGraph, results: List<SubstanceResult>, edge: Int): PbrTextureSet {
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

    suspend fun packAll() {
        if (canPackRowsFast()) {
            runRowStripes(edge, ::packRowRangeFast)
            return
        }
        runRowStripes(edge, ::packRowRangeGeneral)
    }

    private fun packRowRangeGeneral(fromY: Int, toY: Int) {
        val state = GeneralPackWorker()
        for (y in fromY until toY) {
            state.prepareRow(y)
            var at = y * edge
            for (x in 0 until edge) {
                packPixel(state, at++, x, y)
            }
        }
    }

    private fun canPackRowsFast(): Boolean = specular == null &&
        listOfNotNull(color, metallicPic, opacityPic, glossPic, roughPic, heightPic, occPic).all { it.isSameSize }

    private fun packRowRangeFast(fromY: Int, toY: Int) {
        val alphaRow = opacityPic?.let { IntArray(edge) }
        val surfaceRows = SurfaceRowBuffers(
            height = IntArray(edge).apply { if (heightPic == null) fill(DEFAULT_HEIGHT_BYTE) },
            occ = IntArray(edge).apply { if (occPic == null) fill(BYTE_MAX) },
            rough = IntArray(edge).apply { if (glossPic == null && roughPic == null) fill(DEFAULT_ROUGH_BYTE) },
            metal = IntArray(edge),
        )
        for (y in fromY until toY) {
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
        heightPic?.readRowGrayBytes(y, rows.height)
        occPic?.readRowGrayBytes(y, rows.occ)
        if (glossPic != null) {
            glossPic.readRowGrayBytes(y, rows.rough, invert = true)
        } else {
            roughPic?.readRowGrayBytes(y, rows.rough)
        }
        metallicPic?.readRowGrayBytes(y, rows.metal)
        val heightRow = rows.height
        val occRow = rows.occ
        val roughRow = rows.rough
        val metalRow = rows.metal
        for (x in 0 until edge) {
            surface[rowOff + x] = (heightRow[x] shl ALPHA_SHIFT) or
                (occRow[x] shl RED_SHIFT) or
                (roughRow[x] shl GREEN_SHIFT) or
                metalRow[x]
        }
    }

    private class SurfaceRowBuffers(val height: IntArray, val occ: IntArray, val rough: IntArray, val metal: IntArray)

    private inner class GeneralPackWorker {
        val color = this@TexturePacker.color?.newCursor()
        val metallic = metallicPic?.newCursor()
        val specular = this@TexturePacker.specular?.newCursor()
        val opacity = opacityPic?.newCursor()
        val gloss = glossPic?.newCursor()
        val rough = roughPic?.newCursor()
        val height = heightPic?.newCursor()
        val occ = occPic?.newCursor()
        val rgb = FloatArray(RGB)
        val specRgb = FloatArray(RGB)
        val lightScratch = FloatArray(RGB)
        val shineScratch = FloatArray(RGB)

        fun prepareRow(y: Int) {
            color?.prepareRow(y)
            metallic?.prepareRow(y)
            specular?.prepareRow(y)
            opacity?.prepareRow(y)
            gloss?.prepareRow(y)
            rough?.prepareRow(y)
            height?.prepareRow(y)
            occ?.prepareRow(y)
        }
    }

    private fun packPixel(state: GeneralPackWorker, at: Int, x: Int, y: Int) {
        readRgb(state.color, x, y, state.rgb, MID_GRAY)
        val metal = computeMetal(state, x, y)
        val opacity = state.opacity?.gray(x, y) ?: state.color?.alpha(x, y) ?: 1f
        base[at] = argb(opacity, state.rgb[0], state.rgb[1], state.rgb[2])
        val rough = state.gloss?.let { 1f - it.gray(x, y) } ?: state.rough?.gray(x, y) ?: ROUGH
        val height = state.height?.gray(x, y) ?: NO_HEIGHT
        val occ = state.occ?.gray(x, y) ?: 1f
        surface[at] = argb(height, occ, rough, metal)
    }

    private fun computeMetal(state: GeneralPackWorker, x: Int, y: Int): Float {
        val spec = state.specular ?: return state.metallic?.gray(x, y) ?: 0f
        readRgb(spec, x, y, state.specRgb, 0f)
        return metalFrom(state.rgb, state.specRgb, state.lightScratch, state.shineScratch)
    }

    private fun readRgb(src: SampledCursor?, x: Int, y: Int, dst: FloatArray, fallback: Float) {
        if (src != null) {
            src.readRgb(x, y, dst)
        } else {
            dst[0] = fallback
            dst[1] = fallback
            dst[2] = fallback
        }
    }
}

private suspend fun runRowStripes(edge: Int, block: (fromY: Int, toY: Int) -> Unit) {
    if (edge < PARALLEL_EDGE) {
        block(0, edge)
        return
    }
    coroutineScope {
        (0 until PARALLEL_PARTS).map { part ->
            val fromY = part * edge / PARALLEL_PARTS
            val toY = (part + 1) * edge / PARALLEL_PARTS
            async(Dispatchers.Default) { block(fromY, toY) }
        }.awaitAll()
    }
}

private suspend fun glow(picture: Sampled, edge: Int): Texture2D {
    val pixels = IntArray(edge * edge)
    when {
        picture.isSameEightBit -> runRowStripes(edge) { fromY, toY -> glowRangeEightBit(picture, edge, pixels, fromY, toY) }
        picture.isSameSize -> runRowStripes(edge) { fromY, toY -> glowRangeSameSize(picture, edge, pixels, fromY, toY) }
        else -> runRowStripes(edge) { fromY, toY -> glowRangeResampled(picture, edge, pixels, fromY, toY) }
    }
    return Texture2D(edge, edge, pixels)
}

private fun glowRangeEightBit(picture: Sampled, edge: Int, pixels: IntArray, fromY: Int, toY: Int) {
    for (y in fromY until toY) {
        picture.readRowMappedOpaque(y, pixels, y * edge, SRGB_BYTE_TO_LINEAR_BYTE)
    }
}

private fun glowRangeSameSize(picture: Sampled, edge: Int, pixels: IntArray, fromY: Int, toY: Int) {
    val cursor = picture.newCursor()
    val rgb = FloatArray(RGB)
    for (y in fromY until toY) {
        var at = y * edge
        for (x in 0 until edge) {
            cursor.readRgb(x, y, rgb)
            pixels[at++] = argb(1f, srgbToLinear(rgb[0]), srgbToLinear(rgb[1]), srgbToLinear(rgb[2]))
        }
    }
}

private fun glowRangeResampled(picture: Sampled, edge: Int, pixels: IntArray, fromY: Int, toY: Int) {
    val cursor = picture.newCursor()
    val rgb = FloatArray(RGB)
    for (y in fromY until toY) {
        cursor.prepareRow(y)
        var at = y * edge
        for (x in 0 until edge) {
            cursor.readRgb(x, y, rgb)
            pixels[at++] = argb(1f, srgbToLinear(rgb[0]), srgbToLinear(rgb[1]), srgbToLinear(rgb[2]))
        }
    }
}

private const val MID_GRAY = 0.72f
private const val MID_GRAY_BYTE = 184
private const val ROUGH = 0.5f
private const val DEFAULT_ROUGH_BYTE = 128
private const val DEFAULT_HEIGHT_BYTE = 128
private const val BYTE_COUNT = 256
private const val ROUND_HALF = 0.5f
private const val PARALLEL_EDGE = 256
private const val PARALLEL_PARTS = 8

/** Neither raised nor lowered. */
internal const val NO_HEIGHT = 0.5f
private const val RGB = 3
private const val ALPHA = 3
private const val RGBA = 4

/** Immutable resampling plan for a [SubstanceResult] onto a square of [edge] pixels. */
private class Sampled(val result: SubstanceResult, edge: Int) {
    val srcW = result.width
    val srcH = result.height
    val hasColor = result.hasColor
    val sameWidth = srcW == edge
    val same = sameWidth && srcH == edge
    val isSameSize: Boolean get() = same
    val isSameEightBit: Boolean get() = same && result.isEightBit
    val channels = result.channels
    val outEdge = edge
    val scaleY = srcH.toFloat() / edge
    val x0Table: IntArray
    val x1Table: IntArray
    val acrossTable: FloatArray

    init {
        if (sameWidth) {
            x0Table = IntArray(0)
            x1Table = IntArray(0)
            acrossTable = FloatArray(0)
        } else {
            val scaleX = srcW.toFloat() / edge
            val stride = channels
            x0Table = IntArray(edge)
            x1Table = IntArray(edge)
            acrossTable = FloatArray(edge)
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

    fun newCursor(): SampledCursor = SampledCursor(this)

    fun readRowGrayBytes(y: Int, dst: IntArray, invert: Boolean = false) = result.readRowGrayBytes(y, dst, invert)

    fun readRowArgb(y: Int, dst: IntArray, dstOffset: Int, alphaBytes: IntArray?) = result.readRowArgb(y, dst, dstOffset, alphaBytes)

    fun readRowMappedOpaque(y: Int, dst: IntArray, dstOffset: Int, lut: IntArray) = result.readRowMappedOpaque(y, dst, dstOffset, lut)

    companion object {
        const val HALF = 0.5f

        fun wrap(index: Int, limit: Int): Int = when {
            index in 0 until limit -> index
            index == -1 -> limit - 1
            index == limit -> 0
            else -> index.mod(limit)
        }
    }
}

/** Per-worker row cache reading from an immutable [Sampled] plan without cross-thread contention. */
private class SampledCursor(private val sampled: Sampled) {
    private val result = sampled.result
    private val srcH = sampled.srcH
    private val hasColor = sampled.hasColor
    private val sameWidth = sampled.sameWidth
    private val same = sampled.same
    private val channels = sampled.channels
    private val outEdge = sampled.outEdge
    private val scaleY = sampled.scaleY
    private val x0Table = sampled.x0Table
    private val x1Table = sampled.x1Table
    private val acrossTable = sampled.acrossTable
    private val rawRowScratch = if (same || sameWidth) FloatArray(0) else FloatArray(sampled.srcW * channels)
    private var row0Buf = if (same) FloatArray(0) else FloatArray(outEdge * channels)
    private var row1Buf = if (same) FloatArray(0) else FloatArray(outEdge * channels)
    private var rowDown: Float = 0f
    private var cachedY0: Int = -1
    private var cachedY1: Int = -1
    private val grayRgb = FloatArray(RGB)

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
        val v = (y + Sampled.HALF) * scaleY - Sampled.HALF
        val top = floor(v).toInt()
        val y0 = Sampled.wrap(top, srcH)
        val y1 = if (y0 + 1 < srcH) y0 + 1 else 0
        rowDown = v - top
        if (y0 == cachedY0 && y1 == cachedY1) return
        if (y0 == cachedY1) {
            val tmp = row0Buf
            row0Buf = row1Buf
            row1Buf = tmp
            cachedY0 = y0
            if (y1 == y0) row0Buf.copyInto(row1Buf) else fillHorizontalRow(y1, row1Buf)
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
