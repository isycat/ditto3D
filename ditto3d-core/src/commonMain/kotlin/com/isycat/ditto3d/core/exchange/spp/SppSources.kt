package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.brushes.stockTip
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException

/** What a step paints with, and how strongly. */
internal sealed interface SppPaint {
    val opacity: Float

    class Plain(override val opacity: Float, val value: FloatArray) : SppPaint

    /** One that [isOwn] only takes the place of a similar one. */
    class Picture(override val opacity: Float, val picture: RawPicture, val reading: SppReading, val isOwn: Boolean = false) :
        SppPaint
}

/** Reads what brushes and fills paint with, each thing only once. */
internal class SppSources(
    private val place: SppWorkplace,
    /** Leaves out ditto3D's own pictures, for comparisons that look for the plain values that fit best. */
    private val isPlain: Boolean = false,
) {
    private val stock = SppStock(place.pictures)
    private val tips = HashMap<List<Any?>, SppTip>()

    /** The shape of a brush. A soft round one takes the place of what can't be drawn. */
    suspend fun tip(source: SppObject?): SppTip {
        fun setting(name: String, usual: Float) = source?.tweak(name)?.takeIf { it.isFinite() } ?: usual

        val hardness = setting("hardness", 0f).coerceIn(0f, 1f)
        val picture = when {
            source?.className == SppNames.BITMAP -> source
            source?.isPictureTip == true -> source.find(SppNames.BITMAP)
            else -> null
        }
        val key =
            listOf(
                source?.className,
                source?.child("procedural")?.text("urlToSbsRes"),
                picture?.let {
                    pathOf(it) ?: nameOf(it)
                },
                source?.child("procedural")?.children("tweaks")?.map(::tweakOf),
            )
        return tips[key] ?: when {
            source?.className == SppNames.UNIFORM -> SppTip.Square
            picture != null -> {
                val roundness = setting("roundness", 1f).coerceIn(LEAST_ROUNDNESS, 1f)
                pictureOf(picture)?.toTip(hardness, roundness) ?: stock.tip(nameOf(picture), hardness, roundness)
            }
            else -> source?.let { stockTipOf(it) }
        }.let { it ?: roundTipOf(source, hardness) }.also { tips[key] = it }
    }

    private fun roundTipOf(source: SppObject?, hardness: Float): SppTip {
        val procedural = source?.child("procedural")
        val file = SppReference.of(procedural?.text("urlToSbsRes"))?.path?.substringAfterLast('/')
        val size = procedural?.children("tweaks")?.firstOrNull { it.text("identifier") == "\$outputsize" }?.ints("value")?.firstOrNull()
        return SppTip.round(
            hardness,
            if (file?.startsWith(SppNames.TIP_ROUND_SOFT) == true) SppTip.SOFT_RIM else SppTip.THIN_RIM,
            if (size == null) SppTip.ROUND_SIZE else 1 shl size.coerceIn(LEAST_TIP_SIZE, LARGEST_TIP_SIZE),
        )
    }

    private fun tweakOf(tweak: SppObject): String = "${tweak.text(
        "identifier",
    )} ${tweak.floats("value")?.toList() ?: tweak.ints("value")?.toList() ?: tweak.int("value") ?: tweak.flag("value")}"

    private fun RawPicture.toTip(hardness: Float, roundness: Float): SppTip {
        val sampler = SppSampler(this, SppReading.Gray, components = 1)
        val values = FloatArray(width * height) { at ->
            sampler.sample((at % width + HALF) / width, 1f - (at / width + HALF) / height)
            SppTip.harden(sampler.color[0] * sampler.alpha, hardness)
        }
        return SppTip.Picture(width, height, values, roundness)
    }

    /** The paint for [channel] out of the sources of strokes, or null if they leave the channel alone. */
    suspend fun strokePaint(step: SppObject, channel: SppChannel?): SppPaint? = step.children("sourceColor").let { sources ->
        ownSurface(sources, channel) ?: paint(sources, channel)
    }

    /** The paint for [channel] out of the sources of a fill, or null if it leaves the channel alone. */
    suspend fun fillPaint(fill: SppObject, channel: SppChannel?): SppPaint? {
        val sources = fill.children("sources")
        val found = ownSurface(sources, channel) ?: paint(sources, channel)
        return found ?: if (isPlain || channel != null) null else sources.sourceFor(null)?.let { stock.maskPaint(it) }
    }

    /** What ditto3D has in place of a material that the project only names. */
    private suspend fun ownSurface(sources: List<SppObject>, channel: SppChannel?): SppPaint? {
        val source = if (isPlain || channel == null) null else sources.sourceFor(channel)
        return source?.let { stock.surfacePaint(it, checkNotNull(channel), place.guesses.find(it, channel)) }
    }

    private fun List<SppObject>.sourceFor(channel: SppChannel?): SppObject? =
        firstOrNull { concerns(it.long("channelTypes"), channel?.bit) }

    private suspend fun paint(sources: List<SppObject>, channel: SppChannel?): SppPaint? {
        val source = sources.sourceFor(channel) ?: return null
        val opacity = opacityOf(source)
        val color = if (source.className == SppNames.UNIFORM) source.floats("color") else null
        if (color != null) return SppPaint.Plain(opacity, FloatArray(componentsOf(channel)) { color.getOrElse(it) { 0f } })
        val picture = if (source.className == SppNames.BITMAP) pictureOf(source) else null
        if (picture != null) return SppPaint.Picture(opacity, picture, channel?.reading ?: SppReading.Gray)
        // Without a guess, a mask is better left as it is than covered with something else.
        return (place.guesses.find(source, channel) ?: channel?.let { place.average(it) })?.let { SppPaint.Plain(opacity, it) }
    }

    private fun nameOf(source: SppObject): String = SppReference.of(source.child("bitmap")?.text("urlToBitmapRes"))?.name.orEmpty()

    private fun pathOf(source: SppObject): String? = SppReference.of(source.child("bitmap")?.text("urlToBitmapRes"))?.path

    private suspend fun pictureOf(source: SppObject): RawPicture? {
        val path = pathOf(source) ?: return null
        return place.pictures.get(path) {
            try {
                place.file.read(path)?.let { readSppImage(it) }
            } catch (_: UnreadableFileException) {
                null
            }
        }
    }

    /** What ditto3D's own tips call a setting, and what can be drawn with it. */
    private class StockSetting(val name: String, val range: ClosedFloatingPointRange<Float>)

    companion object {
        /** ditto3D's own tip in place of one that a graph draws, if there is one alike. */
        fun stockTipOf(source: SppObject): SppTip? {
            val settings = stockSettings.mapNotNull { (name, setting) ->
                source.tweak(name)?.takeIf { it.isFinite() }?.let { setting.name to it.coerceIn(setting.range) }
            }
            return stockTip(source.graphName, settings.toMap(), STOCK_SIZE)
                ?.let { SppTip.Picture(STOCK_SIZE, STOCK_SIZE, it, isOwn = true) }
        }

        /** Whether ditto3D has a tip of its own that is like the one that [graph] draws. */
        fun hasStockTip(graph: String): Boolean = stockTip(graph, emptyMap(), size = 1) != null

        private const val HALF = 0.5f
        private const val LEAST_ROUNDNESS = 0.01f

        private const val STOCK_SIZE = 256
        private val stockSettings = mapOf(
            "hardness" to StockSetting("hardness", 0f..1f),
            "shape" to StockSetting("shape", 0f..1f),
            "invert" to StockSetting("invert", 0f..1f),
            "number" to StockSetting("number", 0f..100f),
            "size_x" to StockSetting("width", LEAST_ROUNDNESS..1f),
            "size_y" to StockSetting("length", LEAST_ROUNDNESS..2f),
            "rotation" to StockSetting("turn", -1f..1f),
            "rotation_variation" to StockSetting("turnVariation", 0f..1f),
        )

        // How wide the round tip is drawn, as powers of two.
        private const val LEAST_TIP_SIZE = 4
        private const val LARGEST_TIP_SIZE = 11
    }
}
