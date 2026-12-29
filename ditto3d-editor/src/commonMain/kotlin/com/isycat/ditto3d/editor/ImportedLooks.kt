package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.ImportedMaterial
import com.isycat.ditto3d.kernel.ImportedPicture
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.PicturesBeside
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.linearToSrgb
import com.isycat.ditto3d.viewport.srgbToLinear
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Makes textures of what a file says about its materials. A plain colour becomes a picture of one texel, so that a project keeps it like
 * any other texture. Slots and meshes with the same material share their textures.
 */
internal class ImportedLooks {
    private val decoded = HashMap<ImportedPicture, Texture2D?>()
    private val made = HashMap<Pair<ImportedMaterial?, PicturesBeside>, PbrTextureSet>()
    private val plain = HashMap<Pair<String, Int>, Texture2D?>()
    private val levelled = LevelSurfaces()

    /** Pictures inside the file count most, then those [beside] it, then the plain colours. */
    suspend fun textures(material: ImportedMaterial?, beside: PicturesBeside): PbrTextureSet {
        return made.getOrPut(material to beside) {
            val found = beside.textures.copy(aorm = beside.textures.aorm ?: joined(beside))
            if (material == null) return@getOrPut found.copy(aorm = levelled.of(found.aorm))
            found.copy(
                baseColor = base(material) ?: found.baseColor ?: plain(material.plainBase()),
                aorm = levelled.of(surface(material) ?: found.aorm) ?: material.plainSurface()?.let { plain(it) },
                emissive = glow(material) ?: found.emissive ?: material.plainGlow()?.let { plain(it, "glow${material.glowEnding()}.png") },
                normal = bumps(material) ?: found.normal,
            ).withNamedGlow()
        }
    }

    private suspend fun picture(picture: ImportedPicture?): Texture2D? =
        picture?.let { decoded.getOrPut(it) { decodePicture(PictureFile(it.name, it.bytes)) } }

    private suspend fun plain(argb: Int, name: String = "colour.png"): Texture2D? =
        plain.getOrPut(name to argb) { madePixels(name, 1, 1) { it[0] = argb } }

    private suspend fun base(material: ImportedMaterial): Texture2D? {
        val picture = picture(material.basePicture) ?: return null
        val (red, green, blue, opacity) = material.baseColor
        val dropsOpacity = material.opaque && withContext(Dispatchers.Default) { picture.pixels.any { it ushr ALPHA_SHIFT != BYTE_MAX } }
        val counted = if (material.opaque) material.baseColor.take(COLOURS) else material.baseColor
        if (!dropsOpacity && counted.all { it == 1f }) return picture
        val rLut = srgbTimesShifted(red, RED_SHIFT)
        val gLut = srgbTimesShifted(green, GREEN_SHIFT)
        val bLut = srgbTimes(blue)
        val from = picture.pixels
        val opaqueAlpha = BYTE_MAX shl ALPHA_SHIFT
        return if (material.opaque) {
            madePixels(picture.file?.name.orEmpty(), picture.width, picture.height) { out ->
                for (i in from.indices) {
                    val px = from[i]
                    out[i] = opaqueAlpha or rLut[px.red] or gLut[px.green] or bLut[px.blue]
                }
            }
        } else {
            val aLut = IntArray(BYTE_MAX + 1) { (it * opacity).roundToInt().inByte() shl ALPHA_SHIFT }
            madePixels(picture.file?.name.orEmpty(), picture.width, picture.height) { out ->
                for (i in from.indices) {
                    val px = from[i]
                    out[i] = aLut[px.alpha] or rLut[px.red] or gLut[px.green] or bLut[px.blue]
                }
            }
        }
    }

    private suspend fun glow(material: ImportedMaterial): Texture2D? {
        val picture = picture(material.emissivePicture)?.renamed(material.glowEnding()) ?: return null
        val colour = material.emissive.withinOne()
        if (colour.all { it == 0f }) return null
        if (colour.all { it == 1f }) return picture
        val rLut = srgbTimesShifted(colour[0], RED_SHIFT)
        val gLut = srgbTimesShifted(colour[1], GREEN_SHIFT)
        val bLut = srgbTimes(colour[2])
        val from = picture.pixels
        return madePixels(picture.file?.name.orEmpty(), picture.width, picture.height) { out ->
            for (i in from.indices) {
                val px = from[i]
                out[i] = (px and ALPHA_MASK) or rLut[px.red] or gLut[px.green] or bLut[px.blue]
            }
        }
    }

    private suspend fun bumps(material: ImportedMaterial): Texture2D? {
        val picture = picture(material.normalPicture) ?: return null
        val scale = material.normalScale
        if (scale == 1f) return picture
        val xLut = IntArray(BYTE_MAX + 1) { (FLAT + (it - FLAT) * scale).roundToInt().inByte() shl RED_SHIFT }
        val yLut = IntArray(BYTE_MAX + 1) { (FLAT + (it - FLAT) * scale).roundToInt().inByte() shl GREEN_SHIFT }
        val from = picture.pixels
        return madePixels(picture.file?.name.orEmpty(), picture.width, picture.height) { out ->
            for (i in from.indices) {
                val px = from[i]
                out[i] = (px and ALPHA_BLUE_MASK) or xLut[px.red] or yLut[px.green]
            }
        }
    }

    /** Occlusion, roughness and metal, which a file may have in two pictures. */
    private suspend fun surface(material: ImportedMaterial): Texture2D? {
        val metalRough = picture(material.metalRoughPicture)
        val occlusion = picture(material.occlusionPicture)
        val finest = listOfNotNull(metalRough, occlusion).maxByOrNull { it.width * it.height } ?: return null
        val strength = material.occlusionStrength
        val asItIs = metalRough != null && material.roughness == 1f && material.metallic == 1f &&
            if (occlusion == null) metalRough.pixels.all { it.red == BYTE_MAX } else occlusion === metalRough && strength == 1f
        if (asItIs) return metalRough
        val w = finest.width
        val h = finest.height
        val luts = SurfaceLuts(
            occ = IntArray(BYTE_MAX + 1) { (BYTE_MAX + (it - BYTE_MAX) * strength).roundToInt().inByte() shl RED_SHIFT },
            rough = IntArray(BYTE_MAX + 1) { (it * material.roughness).roundToInt().inByte() shl GREEN_SHIFT },
            metal = IntArray(BYTE_MAX + 1) { (it * material.metallic).roundToInt().inByte() },
        )
        val sameSize = (metalRough == null || (metalRough.width == w && metalRough.height == h)) &&
            (occlusion == null || (occlusion.width == w && occlusion.height == h))
        return if (sameSize) {
            packSurfaceDirect(finest, metalRough?.pixels, occlusion?.pixels, luts)
        } else {
            packSurfaceScaled(finest, metalRough, occlusion, luts)
        }
    }

    private suspend fun packSurfaceScaled(finest: Texture2D, metalRough: Texture2D?, occlusion: Texture2D?, luts: SurfaceLuts): Texture2D? {
        val w = finest.width
        val h = finest.height
        val mr = metalRough?.scaledTo(w, h)
        val occ = occlusion?.scaledTo(w, h)
        return madePixels(finest.file?.name.orEmpty(), w, h) { out ->
            val neutralA = NEUTRAL_HEIGHT shl ALPHA_SHIFT
            var dst = 0
            for (y in 0 until h) {
                val mrRow = mr?.rowOffset(y) ?: 0
                val occRow = occ?.rowOffset(y) ?: 0
                for (x in 0 until w) {
                    val look = mr?.at(mrRow, x) ?: WHITE
                    val shade = occ?.at(occRow, x)?.red ?: BYTE_MAX
                    out[dst++] = neutralA or luts.occ[shade] or luts.rough[look.green] or luts.metal[look.blue]
                }
            }
        }
    }

    private suspend fun packSurfaceDirect(finest: Texture2D, mrPixels: IntArray?, occPixels: IntArray?, luts: SurfaceLuts): Texture2D? =
        madePixels(finest.file?.name.orEmpty(), finest.width, finest.height) { out ->
            val neutralA = NEUTRAL_HEIGHT shl ALPHA_SHIFT
            val defaultOcc = luts.occ[BYTE_MAX]
            val defaultLook = luts.rough[BYTE_MAX] or luts.metal[BYTE_MAX]
            when {
                mrPixels != null && occPixels != null -> for (i in out.indices) {
                    val look = mrPixels[i]
                    out[i] = neutralA or luts.occ[occPixels[i].red] or luts.rough[look.green] or luts.metal[look.blue]
                }
                mrPixels != null -> {
                    val head = neutralA or defaultOcc
                    for (i in out.indices) {
                        val look = mrPixels[i]
                        out[i] = head or luts.rough[look.green] or luts.metal[look.blue]
                    }
                }
                occPixels != null -> {
                    val fixed = neutralA or defaultLook
                    for (i in out.indices) {
                        out[i] = fixed or luts.occ[occPixels[i].red]
                    }
                }
                else -> out.fill(neutralA or defaultOcc or defaultLook)
            }
        }

    /** Occlusion, roughness and metal from a picture for each. */
    private suspend fun joined(beside: PicturesBeside): Texture2D? {
        val (_, occlusion, roughness, metal) = beside
        val finest = listOfNotNull(occlusion, roughness, metal).maxByOrNull { it.width * it.height } ?: return null
        val w = finest.width
        val h = finest.height
        val sameSize = (occlusion == null || (occlusion.width == w && occlusion.height == h)) &&
            (roughness == null || (roughness.width == w && roughness.height == h)) &&
            (metal == null || (metal.width == w && metal.height == h))
        return if (sameSize) {
            joinDirect(w, h, occlusion?.pixels, roughness?.pixels, metal?.pixels)
        } else {
            joinScaled(w, h, occlusion, roughness, metal)
        }
    }

    private suspend fun joinDirect(w: Int, h: Int, occPx: IntArray?, rghPx: IntArray?, metPx: IntArray?): Texture2D? =
        madePixels("AORM", w, h) { out ->
            val neutralA = NEUTRAL_HEIGHT shl ALPHA_SHIFT
            if (occPx != null && rghPx != null && metPx != null) {
                for (i in out.indices) {
                    out[i] = neutralA or (occPx[i].red shl RED_SHIFT) or (rghPx[i].red shl GREEN_SHIFT) or metPx[i].red
                }
            } else {
                for (i in out.indices) {
                    val o = occPx?.get(i)?.red ?: BYTE_MAX
                    val r = rghPx?.get(i)?.red ?: HALF
                    val m = metPx?.get(i)?.red ?: 0
                    out[i] = neutralA or (o shl RED_SHIFT) or (r shl GREEN_SHIFT) or m
                }
            }
        }

    private suspend fun joinScaled(w: Int, h: Int, occlusion: Texture2D?, roughness: Texture2D?, metal: Texture2D?): Texture2D? {
        val occ = occlusion?.scaledTo(w, h)
        val rgh = roughness?.scaledTo(w, h)
        val met = metal?.scaledTo(w, h)
        return madePixels("AORM", w, h) { out ->
            val neutralA = NEUTRAL_HEIGHT shl ALPHA_SHIFT
            var dst = 0
            for (y in 0 until h) {
                val occRow = occ?.rowOffset(y) ?: 0
                val rghRow = rgh?.rowOffset(y) ?: 0
                val metRow = met?.rowOffset(y) ?: 0
                for (x in 0 until w) {
                    val o = occ?.at(occRow, x)?.red ?: BYTE_MAX
                    val r = rgh?.at(rghRow, x)?.red ?: HALF
                    val m = met?.at(metRow, x)?.red ?: 0
                    out[dst++] = neutralA or (o shl RED_SHIFT) or (r shl GREEN_SHIFT) or m
                }
            }
        }
    }

    private suspend fun madePixels(name: String, width: Int, height: Int, fill: (IntArray) -> Unit): Texture2D? {
        val texture = withContext(Dispatchers.Default) {
            val out = IntArray(width * height)
            fill(out)
            Texture2D(width, height, out)
        }
        val bytes = encodePng(texture) ?: return texture
        return Texture2D(width, height, texture.pixels, file = PictureFile("${name.substringBeforeLast('.')}.png", bytes))
    }
}

private class ScaledMap(val pixels: IntArray, val width: Int, val xs: IntArray, val ys: IntArray) {
    fun rowOffset(y: Int): Int = ys[y] * width
    fun at(rowOffset: Int, x: Int): Int = pixels[rowOffset + xs[x]]
}

private fun Texture2D.scaledTo(dstW: Int, dstH: Int): ScaledMap =
    ScaledMap(pixels, width, IntArray(dstW) { it * width / dstW }, IntArray(dstH) { it * height / dstH })

private fun Texture2D.renamed(ending: String): Texture2D {
    val from = file
    if (ending.isEmpty() || from == null) return this
    val name = "${from.name.substringBeforeLast('.')}$ending.${from.name.substringAfterLast('.')}"
    return Texture2D(width, height, pixels, file = PictureFile(name, from.bytes))
}

/**
 * Occlusion, roughness and metal of other programs without a height. ditto3D has one in their alpha, which is opacity elsewhere and would
 * lift the whole surface.
 */
internal class LevelSurfaces {
    private val made = HashMap<Texture2D, Texture2D>()

    suspend fun of(surface: Texture2D?): Texture2D? = surface?.let {
        made.getOrPut(it) {
            withContext(Dispatchers.Default) {
                val from = it.pixels
                val level = IntArray(from.size) { index -> (NEUTRAL_HEIGHT shl ALPHA_SHIFT) or (from[index] and ScenePaintLayers.RGB_MASK) }
                Texture2D(it.width, it.height, level, file = it.file)
            }
        }
    }
}

private fun ImportedMaterial.plainBase(): Int {
    val (red, green, blue, opacity) = baseColor
    return argb(if (opaque) BYTE_MAX else byteOf(opacity), srgbByte(red), srgbByte(green), srgbByte(blue))
}

/** Null for one that the file says nothing about. */
private fun ImportedMaterial.plainSurface(): Int? {
    val unknown = ImportedMaterial()
    if (metallic == unknown.metallic && roughness == unknown.roughness) return null
    return argb(NEUTRAL_HEIGHT, BYTE_MAX, byteOf(roughness), byteOf(metallic))
}

/** Null for none. */
private fun ImportedMaterial.plainGlow(): Int? {
    if (emissive.all { it <= 0f }) return null
    val (red, green, blue) = emissive.withinOne()
    return argb(BYTE_MAX, srgbByte(red), srgbByte(green), srgbByte(blue))
}

private fun List<Float>.withinOne(): List<Float> = maxOf(1f, max()).let { strongest -> map { it / strongest } }

/** What the name of a glow ends in that is brighter than its picture can be. */
private fun ImportedMaterial.glowEnding(): String = emissive.max().takeIf {
    it > 1f
}?.let { PbrTextureSet.glowEnding(formatFourDigits(it.coerceAtMost(PbrTextureSet.STRONGEST_GLOW))) }.orEmpty()

private const val BYTE_MAX = 0xFF
private const val ALPHA_MASK = 0xFF000000.toInt()
private const val ALPHA_BLUE_MASK = 0xFF0000FF.toInt()
private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val COLOURS = 3
private const val WHITE = -1
private const val NEUTRAL_HEIGHT = 0x80
private const val HALF = 0x80

/** The byte of a normal that leans to neither side. */
private const val FLAT = 127.5f

private val Int.alpha: Int get() = this ushr ALPHA_SHIFT
private val Int.red: Int get() = (this ushr RED_SHIFT) and BYTE_MAX
private val Int.green: Int get() = (this ushr GREEN_SHIFT) and BYTE_MAX
private val Int.blue: Int get() = this and BYTE_MAX

private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
    (alpha.inByte() shl ALPHA_SHIFT) or (red.inByte() shl RED_SHIFT) or (green.inByte() shl GREEN_SHIFT) or blue.inByte()

private fun Int.inByte() = coerceIn(0, BYTE_MAX)

private fun byteOf(value: Float) = (value * BYTE_MAX).roundToInt().inByte()

private fun srgbByte(linear: Float) = byteOf(linearToSrgb(linear.coerceIn(0f, 1f)))

private class SurfaceLuts(val occ: IntArray, val rough: IntArray, val metal: IntArray)

/** What every sRGB byte becomes when its light is multiplied by [factor]. */
private fun srgbTimes(factor: Float) = IntArray(BYTE_MAX + 1) { srgbByte(srgbToLinear(it.toFloat() / BYTE_MAX) * factor) }

private fun srgbTimesShifted(factor: Float, shift: Int) =
    IntArray(BYTE_MAX + 1) { srgbByte(srgbToLinear(it.toFloat() / BYTE_MAX) * factor) shl shift }
