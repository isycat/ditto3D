package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.painting.PictureDepth
import com.isycat.ditto3d.core.painting.bottomUp
import com.isycat.ditto3d.core.painting.resizedTo
import com.isycat.ditto3d.viewport.linearToSrgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A picture of a single texel, the same everywhere. */
internal val PLAIN_WHITE = PaintingPixels(1, 1, components = 1, PictureDepth.Bits8, byteArrayOf(-1))

/** The channels that the maps of a fill have a place for. */
internal val FILL_MAPS = setOf(
    Standard.BaseColor,
    Standard.Metallic,
    Standard.Roughness,
    Standard.Height,
    Standard.Occlusion,
    Standard.Emissive,
)

/** What a fill shows in a channel where it has no picture, as a picture of a single texel. Null where it has no value. */
internal fun FillLayerConfig.valueOf(channel: PaintingChannel): PaintingPixels? = when (channel) {
    Standard.BaseColor -> texel(floatArrayOf(linearToSrgb(baseR), linearToSrgb(baseG), linearToSrgb(baseB)))
    Standard.Metallic -> texel(floatArrayOf(metallic))
    Standard.Roughness -> texel(floatArrayOf(roughness))
    Standard.Height -> texel(floatArrayOf((height * HALF + HALF).coerceIn(0f, 1f)))
    Standard.Emissive -> texel(floatArrayOf(emissiveR * emissiveStrength, emissiveG * emissiveStrength, emissiveB * emissiveStrength))
    Standard.Opacity -> texel(floatArrayOf(opacity))
    Standard.Normal, Standard.Occlusion -> null
    is PaintingChannel.Custom -> customValues[channel.name]?.let { value -> texel(FloatArray(channel.components) { value }) }
}

private fun texel(values: FloatArray): PaintingPixels {
    val bytes = ByteArray(values.size * Float.SIZE_BYTES) {
        val bits = values[it / Float.SIZE_BYTES].toRawBits()
        (bits ushr (it % Float.SIZE_BYTES * Byte.SIZE_BITS)).toByte()
    }
    return PaintingPixels(1, 1, values.size, PictureDepth.Float32, bytes)
}

private const val HALF = 0.5f

/** This picture, whose first row is at v = 0, in the first of several UV tiles. The others stay empty. */
internal fun PaintingPixels.inFirstTile(columns: Int, rows: Int): PaintingPixels {
    if (columns * rows == 1) return this
    val row = bytes.size / height
    val wide = ByteArray(bytes.size * columns * rows)
    for (y in 0 until height) bytes.copyInto(wide, y * row * columns, y * row, (y + 1) * row)
    return PaintingPixels(width * columns, height * rows, components, depth, wide)
}

/** The pictures of a fill in the form that the kernel lays over a surface, which has 8 bits for each value. */
internal suspend fun fillMaps(content: LayerContent.Fill): FillMapPixels = withContext(Dispatchers.Default) {
    val width = content.maps.values.maxOf { it.width }
    val height = content.maps.values.maxOf { it.height }
    val alpha = IntArray(width * height) { ScenePaintLayers.OPAQUE_ALPHA }
    val maps = FillMapPixels(width, height, baseArgb = alpha, aormArgb = IntArray(width * height), emissiveArgb = alpha.copyOf())
    for (channel in FILL_MAPS) {
        val source = content.maps[channel]?.load() ?: content.config.valueOf(channel) ?: PLAIN_WHITE
        val pixels = source.resizedTo(width, height).bottomUp()
        when (channel) {
            Standard.BaseColor -> pixels.into(maps.baseArgb, RED, GREEN, BLUE)
            Standard.Emissive -> pixels.into(maps.emissiveArgb, RED, GREEN, BLUE)
            Standard.Height -> pixels.into(maps.aormArgb, ALPHA)
            Standard.Occlusion -> pixels.into(maps.aormArgb, RED)
            Standard.Roughness -> pixels.into(maps.aormArgb, GREEN)
            else -> pixels.into(maps.aormArgb, BLUE)
        }
    }
    maps
}

private const val ALPHA = 24
private const val RED = 16
private const val GREEN = 8
private const val BLUE = 0
private const val BYTE_MAX = 255

/** Adds the components of each texel to [argb], each at one of [places]. */
private fun PaintingPixels.into(argb: IntArray, vararg places: Int) {
    for (at in argb.indices) {
        places.forEachIndexed { component, place ->
            val byte = (value(at % width, at / width, component).coerceIn(0f, 1f) * BYTE_MAX).roundToInt()
            argb[at] = argb[at] or (byte shl place)
        }
    }
}
