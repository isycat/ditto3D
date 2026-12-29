package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.brushes.StockSurface
import com.isycat.ditto3d.core.brushes.stockPattern
import com.isycat.ditto3d.core.brushes.stockPicture
import com.isycat.ditto3d.core.brushes.stockSurface
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard

/** ditto3D's own pictures in place of those that a project only names. They are drawn once for the whole project. */
internal class SppStock(private val pictures: SppPictures) {
    /** What the material [source] shows in [channel], or null if there is nothing alike. A [guess] says how bright it is. */
    suspend fun surfacePaint(source: SppObject, channel: SppChannel, guess: FloatArray?): SppPaint? {
        if (!hasSurface(source)) return null
        val name = source.graphName
        val opacity = opacityOf(source)

        fun shown(picture: RawPicture?) = picture?.let { SppPaint.Picture(opacity, it, channel.reading, isOwn = true) }
        return when (channel.target) {
            Standard.BaseColor -> shown(pictures.get("$COLOR $name ${guess?.toList()}") { surface(name)?.colorPicture(guess) })
            Standard.Height -> shown(
                pictures.get("$HEIGHT $name") { surface(name)?.run { grayPicture(size) { height[it] * 2 - 1 } } },
            )
            Standard.Roughness -> {
                val average = guess?.let { channel.toTarget(it[0], 0) }
                val picture = pictures.get("$ROUGHNESS $name $average ${channel.toTarget(0f, 0)}") {
                    surface(name)?.roughnessPicture(average, channel)
                }
                shown(picture) ?: surface(name)?.let { SppPaint.Plain(opacity, guess ?: floatArrayOf(channel.toTarget(it.roughness, 0))) }
            }
            Standard.Metallic -> SppPaint.Plain(opacity, guess ?: floatArrayOf(0f))
            else -> null
        }
    }

    /** The pattern that [source] fills a mask with, or null if there is nothing alike. */
    suspend fun maskPaint(source: SppObject): SppPaint? {
        if (source.className != SppNames.PROCEDURAL) return null
        val settings = patternSettings.mapNotNull { (name, range) ->
            source.tweak(name)?.takeIf { it.isFinite() }?.let { name to it.coerceIn(range) }
        }.toMap()
        val picture = pictures.get("$PATTERN ${source.graphName} $settings") {
            stockPattern(source.graphName, settings)?.let { pattern ->
                val ground = pictures.grounds[pattern.turnVariation]
                    ?: pattern.ground(PATTERN_SIZE).also { pictures.grounds[pattern.turnVariation] = it }
                val values = pattern.shaded(ground)
                grayPicture(PATTERN_SIZE) { values[it] }
            }
        }
        return picture?.let { SppPaint.Picture(opacityOf(source), it, SppReading.Gray, isOwn = true) }
    }

    /** The tip that shows the picture called [name]. */
    fun tip(name: String, hardness: Float, roundness: Float): SppTip? = stockPicture(name.replace("%20", " "), TIP_SIZE)?.let { values ->
        SppTip.Picture(TIP_SIZE, TIP_SIZE, FloatArray(values.size) { SppTip.harden(values[it], hardness) }, roundness, isOwn = true)
    }

    private fun surface(name: String) = pictures.surfaces.getOrPut(name) { stockSurface(name, SURFACE_SIZE) }

    /** With a [guess], it is as bright as that on average, and in its color. */
    private fun StockSurface.colorPicture(guess: FloatArray?): RawPicture {
        val average = color.average().toFloat()
        return picture(size, COLORS) { pixel, component ->
            val shade = if (guess == null || average <= 0f) color[pixel] else guess[component] * color[pixel] / average
            (shade * tint(warmth?.get(pixel) ?: 0f, component)).coerceAtMost(1f)
        }
    }

    /** More red and less blue the higher the [warmth] is. */
    private fun tint(warmth: Float, component: Int): Float {
        val change = 0.13f * warmth
        return 1f + change * (1 - component)
    }

    /** As it is in the file. With an [average], it varies around that instead of its own. */
    private fun StockSurface.roughnessPicture(average: Float?, channel: SppChannel): RawPicture? = roughnessMap?.let { map ->
        val shift = if (average == null) 0f else average - roughness
        // Turning a glossiness into a roughness is the same as the other way round.
        grayPicture(size) { channel.toTarget((map[it] + shift).coerceIn(0f, 1f), 0) }
    }

    private inline fun grayPicture(size: Int, value: (Int) -> Float) = picture(size, 1) { pixel, _ -> value(pixel) }

    /** A picture out of numbers that aren't whole, in rows from the top down. */
    private inline fun picture(size: Int, components: Int, value: (pixel: Int, component: Int) -> Float): RawPicture {
        val bytes = ByteArray(size * size * components * Float.SIZE_BYTES)
        for (at in 0 until size * size * components) {
            val bits = value(at / components, at % components).toRawBits()
            for (byte in 0 until Float.SIZE_BYTES) bytes[at * Float.SIZE_BYTES + byte] = (bits shr byte * Byte.SIZE_BITS).toByte()
        }
        return RawPicture(size, size, components, Samples.Float32, bytes, bottomFirst = false)
    }

    companion object {
        /** Whether ditto3D has a surface of its own that is like the material [source]. */
        fun hasSurface(source: SppObject): Boolean =
            source.className == SppNames.PROCEDURAL && stockSurface(source.graphName, size = 1) != null

        /** Whether ditto3D has a pattern of its own that is like the one that [source] draws. */
        fun hasPattern(source: SppObject): Boolean =
            source.className == SppNames.PROCEDURAL && stockPattern(source.graphName, emptyMap()) != null

        private const val COLOR = "own color"
        private const val HEIGHT = "own height"
        private const val ROUGHNESS = "own roughness"
        private const val PATTERN = "own pattern"
        private const val COLORS = 3
        private const val TIP_SIZE = 256
        private const val SURFACE_SIZE = 1024
        private const val PATTERN_SIZE = 2048
        private const val MOST_TURN = 360f
        private val patternSettings =
            mapOf("balance" to 0f..1f, "contrast" to 0f..1f, "invert" to 0f..1f, "rotation_variation" to -MOST_TURN..MOST_TURN)
    }
}
