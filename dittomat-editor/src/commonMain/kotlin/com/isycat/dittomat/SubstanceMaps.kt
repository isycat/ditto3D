package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceDescription
import com.isycat.ditto3d.core.substance.SubstanceException
import com.isycat.ditto3d.core.substance.SubstanceFile
import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/**
 * The maps that `.sbsar` materials are made of. A graph can take a minute, so it is rendered ahead with [render], and what
 * evaluates a material at once gets [ready] maps, or a single pixel of the material's color while there are none.
 */
object SubstanceMaps {
    private data class Key(val source: SubstanceSource, val edge: Int)

    private class Made(val maps: PbrTextureSet, val time: Duration)

    /** The one that was used last is at the end. */
    private val made = MutableStateFlow(emptyMap<Key, Made>())
    private val described = MutableStateFlow(emptyMap<SubstanceFile, SubstanceDescription>())

    suspend fun describe(file: SubstanceFile): SubstanceDescription = described.value[file]
        ?: Substances.describe(file).also { description -> described.update { (it + (file to description)).newest(MAX_FILES) { 1 } } }

    /** What is known of a file without reading it again. */
    fun described(file: SubstanceFile): SubstanceDescription? = described.value[file]

    fun known(source: SubstanceSource): SubstanceGraph? = described(source.file)?.graphs?.getOrNull(source.graph)

    /** The maps in squares of [edge] pixels, a power of two. */
    suspend fun render(source: SubstanceSource, edge: Int, onStep: (done: Int, all: Int) -> Unit = { _, _ -> }): PbrTextureSet {
        val key = Key(source, edge)
        made.value[key]?.let { return it.maps }
        val graph = describe(source.file).graphs[source.graph]
        val (maps, time) = measureTimedValue {
            val parts = source.perChannel(graph)
            val made = parts.mapIndexed { part, one ->
                val results = Substances.render(one, edge.countTrailingZeroBits(), graph.channels().values.toList()) { done, all ->
                    onStep(part * all + done, parts.size * all)
                }
                substanceTextures(graph, results, edge)
            }
            if (made.size == 1) made.single() else made.joined()
        }
        made.update { all -> (all - key + (key to Made(maps, time))).newest(MAX_PIXELS) { it.edge.toLong() * it.edge } }
        return maps
    }

    /** The maps of [source] in squares of [size] pixels, made from the ones that are nearest to that. Null while there are none. */
    fun ready(source: SubstanceSource, size: Int): PbrTextureSet? {
        val sizes = made.value.filterKeys { it.source == source }
        val (key, best) = sizes.entries.minByOrNull { (key, _) -> if (key.edge >= size) key.edge else Int.MAX_VALUE - key.edge }
            ?: return null
        return if (key.edge == size) best.maps else best.maps.resampled(size)
    }

    /** Whether what evaluates [material] at once shows it and not only its color. */
    fun isReady(material: DittoMatData): Boolean = material.substance?.let { source -> made.value.keys.any { it.source == source } } ?: true

    /**
     * Renders the graph of [material], if it has one, for maps of about [size] pixels: small first, which tells whether more
     * would take too long. False if that fails.
     */
    suspend fun prepare(material: DittoMatData, size: Int): Boolean {
        val source = material.substance ?: return true
        return try {
            if (!isReady(material)) render(source, minOf(size, QUICK_EDGE))
            val edge = affordableEdge(source, size)
            if (edge > QUICK_EDGE) render(source, edge)
            true
        } catch (_: SubstanceException) {
            false
        }
    }

    /** The largest edge up to [limit] that takes no longer than a person waits for detail, judged by the maps that are there. */
    fun affordableEdge(source: SubstanceSource, limit: Int): Int {
        val (key, best) = made.value.entries.filter { it.key.source.file == source.file && it.key.source.graph == source.graph }
            .maxByOrNull { it.key.edge } ?: return limit
        var edge = key.edge
        var time = best.time
        while (edge * 2 <= limit && time * STEP <= PATIENCE) {
            edge *= 2
            time *= STEP
        }
        return edge
    }

    private fun <K, V> Map<K, V>.newest(room: Long, size: (K) -> Long): Map<K, V> {
        var used = 0L
        return entries.reversed().takeWhile { (key, _) ->
            (used == 0L || used + size(key) <= room).also { used += size(key) }
        }.reversed().associate { it.key to it.value }
    }

    /** Even the slowest graphs come in this size within a minute. */
    private const val QUICK_EDGE = 256
    private const val MAX_FILES = 64L

    /** Four maps of 2048 pixels. Each pixel takes 8 bytes, or 12 with a glow. */
    private const val MAX_PIXELS = 4L * 2048 * 2048

    /** How much longer twice the edge takes. */
    private const val STEP = 4
    private val PATIENCE = 60.seconds
}

/** A filter for gray pictures changes the red, green and blue of a color picture one after the other. */
private fun SubstanceSource.perChannel(graph: SubstanceGraph): List<SubstanceSource> {
    val setting = graph.filtered?.takeIf { it.gray } ?: return listOf(this)
    val picture = pictures[setting.id]?.takeIf { it.channels > 1 } ?: return listOf(this)
    return List(RGB) { with(setting, picture.channel(it)) }
}

/** The red of the first color, the green of the second and the blue of the third. The rest is the first one's. */
private fun List<PbrTextureSet>.joined(): PbrTextureSet {
    val (red, green, blue) = map { checkNotNull(it.baseColor) }
    val pixels = IntArray(red.pixels.size) {
        (red.pixels[it] and GREEN_BLUE.inv()) or (green.pixels[it] and GREEN) or (blue.pixels[it] and BLUE)
    }
    return first().copy(baseColor = Texture2D(red.width, red.height, pixels))
}

private const val RGB = 3
private const val GREEN = 0xFF00
private const val BLUE = 0xFF
private const val GREEN_BLUE = GREEN or BLUE

private fun PbrTextureSet.resampled(size: Int): PbrTextureSet = PbrTextureSet(
    baseColor = baseColor?.resampled(size),
    aorm = aorm?.resampled(size),
    emissive = emissive?.resampled(size),
)

private const val ALPHA_SHIFT = 24
private const val BYTE_SHIFT = 8
private const val HALF_WORD_SHIFT = 16
private const val WORD_MASK = 0xFFFF
private const val RB_MASK = 0x00FF00FF
private const val STEP_2X2 = 2
private const val SHIFT_2X2 = 2
private const val SWAR_HALF_2X2 = 0x00020002
private const val SWAR_MAX_STEP = 16

/** Each pixel is the mean of those that it covers, or the one that covers it. */
internal fun Texture2D.resampled(size: Int): Texture2D {
    if (width == size && height == size) return this
    val src = pixels
    val step = (width / size).coerceAtLeast(1)
    val out = IntArray(size * size)
    if (step == STEP_2X2 && width == size * STEP_2X2 && height == size * STEP_2X2) {
        downsample2x2Exact(src, width, size, out)
        return Texture2D(size, size, out)
    }
    if (step > STEP_2X2 && width == size * step && height == size * step) {
        BlockDownsampler(src, width, step).downsampleExact(size, out)
        return Texture2D(size, size, out)
    }
    val srcX = IntArray(size) { it * width / size }
    when (step) {
        1 -> resampleNearest(size, srcX, out)
        STEP_2X2 -> downsample2x2(size, srcX, out)
        else -> BlockDownsampler(src, width, step).downsampleScaled(height, size, srcX, out)
    }
    return Texture2D(size, size, out)
}

private fun Texture2D.resampleNearest(size: Int, srcX: IntArray, out: IntArray) {
    val src = pixels
    for (outY in 0 until size) {
        val srcRow = (outY * height / size) * width
        val dstRow = outY * size
        for (outX in 0 until size) out[dstRow + outX] = src[srcRow + srcX[outX]]
    }
}

private fun average2x2(p0: Int, p1: Int, p2: Int, p3: Int): Int {
    val rb = ((p0 and RB_MASK) + (p1 and RB_MASK) + (p2 and RB_MASK) + (p3 and RB_MASK) + SWAR_HALF_2X2) ushr SHIFT_2X2 and RB_MASK
    val ag0 = (p0 ushr BYTE_SHIFT) and RB_MASK
    val ag1 = (p1 ushr BYTE_SHIFT) and RB_MASK
    val ag2 = (p2 ushr BYTE_SHIFT) and RB_MASK
    val ag3 = (p3 ushr BYTE_SHIFT) and RB_MASK
    val ag = (ag0 + ag1 + ag2 + ag3 + SWAR_HALF_2X2) ushr SHIFT_2X2 and RB_MASK
    return (ag shl BYTE_SHIFT) or rb
}

private fun downsample2x2Exact(src: IntArray, width: Int, size: Int, out: IntArray) {
    for (outY in 0 until size) {
        val row0 = (outY shl 1) * width
        val row1 = row0 + width
        val dstRow = outY * size
        var sx = 0
        for (outX in 0 until size) {
            out[dstRow + outX] = average2x2(src[row0 + sx], src[row0 + sx + 1], src[row1 + sx], src[row1 + sx + 1])
            sx += STEP_2X2
        }
    }
}

private fun Texture2D.downsample2x2(size: Int, srcX: IntArray, out: IntArray) {
    val src = pixels
    for (outY in 0 until size) {
        val row0 = (outY * height / size) * width
        val row1 = row0 + width
        val dstRow = outY * size
        for (outX in 0 until size) {
            val sx = srcX[outX]
            out[dstRow + outX] = average2x2(src[row0 + sx], src[row0 + sx + 1], src[row1 + sx], src[row1 + sx + 1])
        }
    }
}

private class BlockDownsampler(private val src: IntArray, private val width: Int, private val step: Int) {
    private val area = step * step
    private val half = area ushr 1
    private val halfPair = (half shl HALF_WORD_SHIFT) or half
    private val pow2 = area and (area - 1) == 0
    private val shift = area.countTrailingZeroBits()
    private val swarSafe = step <= SWAR_MAX_STEP

    fun downsampleExact(size: Int, out: IntArray) = when {
        swarSafe && pow2 -> downsampleExactWith(size, out) { l, t -> sampleSwarPow2(l, t) }
        swarSafe -> downsampleExactWith(size, out) { l, t -> sampleSwarDiv(l, t) }
        pow2 -> downsampleExactWith(size, out) { l, t -> sampleWidePow2(l, t) }
        else -> downsampleExactWith(size, out) { l, t -> sampleWideDiv(l, t) }
    }

    fun downsampleScaled(height: Int, size: Int, srcX: IntArray, out: IntArray) = when {
        swarSafe && pow2 -> downsampleScaledWith(height, size, srcX, out) { l, t -> sampleSwarPow2(l, t) }
        swarSafe -> downsampleScaledWith(height, size, srcX, out) { l, t -> sampleSwarDiv(l, t) }
        pow2 -> downsampleScaledWith(height, size, srcX, out) { l, t -> sampleWidePow2(l, t) }
        else -> downsampleScaledWith(height, size, srcX, out) { l, t -> sampleWideDiv(l, t) }
    }

    private inline fun downsampleExactWith(size: Int, out: IntArray, sample: (Int, Int) -> Int) {
        var top = 0
        for (outY in 0 until size) {
            val dstRow = outY * size
            var left = 0
            for (outX in 0 until size) {
                out[dstRow + outX] = sample(left, top)
                left += step
            }
            top += step
        }
    }

    private inline fun downsampleScaledWith(height: Int, size: Int, srcX: IntArray, out: IntArray, sample: (Int, Int) -> Int) {
        for (outY in 0 until size) {
            val top = outY * height / size
            val dstRow = outY * size
            for (outX in 0 until size) out[dstRow + outX] = sample(srcX[outX], top)
        }
    }

    private fun sampleSwarPow2(left: Int, top: Int): Int {
        var sumRb = 0
        var sumAg = 0
        var row = top * width + left
        repeat(step) {
            for (x in 0 until step) {
                val px = src[row + x]
                sumRb += px and RB_MASK
                sumAg += (px ushr BYTE_SHIFT) and RB_MASK
            }
            row += width
        }
        val rb = ((sumRb + halfPair) ushr shift) and RB_MASK
        val ag = ((sumAg + halfPair) ushr shift) and RB_MASK
        return (ag shl BYTE_SHIFT) or rb
    }

    private fun sampleSwarDiv(left: Int, top: Int): Int {
        var sumRb = 0
        var sumAg = 0
        var row = top * width + left
        repeat(step) {
            for (x in 0 until step) {
                val px = src[row + x]
                sumRb += px and RB_MASK
                sumAg += (px ushr BYTE_SHIFT) and RB_MASK
            }
            row += width
        }
        val a = ((sumAg ushr HALF_WORD_SHIFT) + half) / area
        val r = ((sumRb ushr HALF_WORD_SHIFT) + half) / area
        val g = ((sumAg and WORD_MASK) + half) / area
        val b = ((sumRb and WORD_MASK) + half) / area
        return (a shl ALPHA_SHIFT) or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b
    }

    private fun sampleWidePow2(left: Int, top: Int): Int {
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        var row = top * width + left
        repeat(step) {
            for (x in 0 until step) {
                val px = src[row + x]
                sumA += (px ushr ALPHA_SHIFT) and BYTE_MAX
                sumR += (px ushr RED_SHIFT) and BYTE_MAX
                sumG += (px ushr GREEN_SHIFT) and BYTE_MAX
                sumB += px and BYTE_MAX
            }
            row += width
        }
        return (((sumA + half) ushr shift) shl ALPHA_SHIFT) or
            (((sumR + half) ushr shift) shl RED_SHIFT) or
            (((sumG + half) ushr shift) shl GREEN_SHIFT) or
            ((sumB + half) ushr shift)
    }

    private fun sampleWideDiv(left: Int, top: Int): Int {
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        var row = top * width + left
        repeat(step) {
            for (x in 0 until step) {
                val px = src[row + x]
                sumA += (px ushr ALPHA_SHIFT) and BYTE_MAX
                sumR += (px ushr RED_SHIFT) and BYTE_MAX
                sumG += (px ushr GREEN_SHIFT) and BYTE_MAX
                sumB += px and BYTE_MAX
            }
            row += width
        }
        return (((sumA + half) / area) shl ALPHA_SHIFT) or
            (((sumR + half) / area) shl RED_SHIFT) or
            (((sumG + half) / area) shl GREEN_SHIFT) or
            ((sumB + half) / area)
    }
}

/** A material that shows a graph of a `.sbsar` file. [edge] pixels of it are rendered for its color. */
suspend fun substanceMaterial(name: String, source: SubstanceSource, edge: Int): DittoMatData {
    val maps = SubstanceMaps.render(source, edge)
    val channels = SubstanceMaps.describe(source.file).graphs[source.graph].channels()
    val color = checkNotNull(maps.baseColor).resampled(1).pixels[0]
    val surface = checkNotNull(maps.aorm).resampled(1).pixels[0]
    fun share(pixel: Int, shift: Int) = ((pixel ushr shift) and BYTE_MAX).toFloat() / BYTE_MAX
    val layer = MatLayer(
        id = "substance",
        name = name,
        kind = MatLayerKind.Fill,
        baseR = share(color, RED_SHIFT),
        baseG = share(color, GREEN_SHIFT),
        baseB = share(color, 0),
        roughness = share(surface, GREEN_SHIFT),
        metallic = share(surface, 0),
        enableBaseColor = SubstanceChannel.BaseColor in channels || SubstanceChannel.Diffuse in channels,
        enableRoughness = SubstanceChannel.Roughness in channels || SubstanceChannel.Glossiness in channels,
        enableMetallic = SubstanceChannel.Metallic in channels || SubstanceChannel.Specular in channels,
        enableHeight = SubstanceChannel.Height in channels,
        enableEmissive = SubstanceChannel.Emissive in channels,
    )
    return DittoMatData(name = name, layers = listOf(layer), customChannels = emptyList(), substance = source)
}

/** What stands for a material while its graph isn't rendered yet: its color in a single pixel. */
internal fun DittoMatData.plainMaps(): PbrTextureSet {
    val plain = layers.first()
    val base = argb(1f, plain.baseR, plain.baseG, plain.baseB)
    val surface = argb(NO_HEIGHT, 1f, plain.roughness, plain.metallic)
    return PbrTextureSet(baseColor = Texture2D(1, 1, intArrayOf(base)), aorm = Texture2D(1, 1, intArrayOf(surface)))
}
