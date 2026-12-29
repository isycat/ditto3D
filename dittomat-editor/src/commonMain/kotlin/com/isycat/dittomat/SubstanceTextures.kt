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
private const val ROUGH = 0.5f

/** Neither raised nor lowered. */
internal const val NO_HEIGHT = 0.5f
private const val RGB = 3
private const val ALPHA = 3

/** A result at the places of a square of [edge] pixels, whatever its own size is. */
private class Sampled(private val result: SubstanceResult, edge: Int) {
    private val srcW = result.width
    private val srcH = result.height
    private val hasColor = result.hasColor
    private val same = srcW == edge && srcH == edge
    private val scaleY = srcH.toFloat() / edge
    private val x0Table: IntArray
    private val x1Table: IntArray
    private val acrossTable: FloatArray
    private var rowY0: Int = 0
    private var rowY1: Int = 0
    private var rowDown: Float = 0f
    private val c00Rgb = FloatArray(RGB)
    private val c10Rgb = FloatArray(RGB)
    private val c01Rgb = FloatArray(RGB)
    private val c11Rgb = FloatArray(RGB)
    private val grayRgb = FloatArray(RGB)

    init {
        if (same) {
            x0Table = IntArray(0)
            x1Table = IntArray(0)
            acrossTable = FloatArray(0)
        } else {
            val scaleX = srcW.toFloat() / edge
            x0Table = IntArray(edge)
            x1Table = IntArray(edge)
            acrossTable = FloatArray(edge)
            for (x in 0 until edge) {
                val u = (x + HALF) * scaleX - HALF
                val left = floor(u).toInt()
                val x0 = wrap(left, srcW)
                x0Table[x] = x0
                x1Table[x] = if (x0 + 1 < srcW) x0 + 1 else 0
                acrossTable[x] = u - left
            }
        }
    }

    fun prepareRow(y: Int) {
        if (same) return
        val v = (y + HALF) * scaleY - HALF
        val top = floor(v).toInt()
        rowY0 = wrap(top, srcH)
        rowY1 = if (rowY0 + 1 < srcH) rowY0 + 1 else 0
        rowDown = v - top
    }

    private fun bilinear(x0: Int, x1: Int, across: Float, channel: Int): Float {
        val c00 = result.value(x0, rowY0, channel)
        val c10 = result.value(x1, rowY0, channel)
        val c01 = result.value(x0, rowY1, channel)
        val c11 = result.value(x1, rowY1, channel)
        val upper = c00 + (c10 - c00) * across
        val lower = c01 + (c11 - c01) * across
        return upper + (lower - upper) * rowDown
    }

    fun value(x: Int, y: Int, channel: Int): Float {
        val from = if (hasColor) channel else 0
        if (same) return result.value(x, y, from)
        return bilinear(x0Table[x], x1Table[x], acrossTable[x], from)
    }

    fun readRgb(x: Int, y: Int, dst: FloatArray) {
        if (!hasColor) {
            val g = if (same) result.value(x, y, 0) else bilinear(x0Table[x], x1Table[x], acrossTable[x], 0)
            dst[0] = g
            dst[1] = g
            dst[2] = g
            return
        }
        if (same) {
            result.readRgb(x, y, dst)
            return
        }
        val x0 = x0Table[x]
        val x1 = x1Table[x]
        val across = acrossTable[x]
        result.readRgb(x0, rowY0, c00Rgb)
        result.readRgb(x1, rowY0, c10Rgb)
        result.readRgb(x0, rowY1, c01Rgb)
        result.readRgb(x1, rowY1, c11Rgb)
        for (c in 0 until RGB) {
            val upper = c00Rgb[c] + (c10Rgb[c] - c00Rgb[c]) * across
            val lower = c01Rgb[c] + (c11Rgb[c] - c01Rgb[c]) * across
            dst[c] = upper + (lower - upper) * rowDown
        }
    }

    fun gray(x: Int, y: Int): Float {
        if (!hasColor) return if (same) result.value(x, y, 0) else bilinear(x0Table[x], x1Table[x], acrossTable[x], 0)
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
    fun byte(value: Float, shift: Int) = (value.coerceIn(0f, 1f) * BYTE_MAX).roundToInt() shl shift
    return byte(alpha, ALPHA_SHIFT) or byte(red, RED_SHIFT) or byte(green, GREEN_SHIFT) or byte(blue, 0)
}

private const val ALPHA_SHIFT = 24
internal const val RED_SHIFT = 16
internal const val GREEN_SHIFT = 8
internal const val BYTE_MAX = 255
