package com.isycat.ditto3d.core.brushes

import com.isycat.ditto3d.core.exchange.spp.forEachOnAllCores
import com.isycat.ditto3d.core.exchange.spp.inParts
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val MIDDLE = 0.5f
private const val SEED = 2411
private const val USUAL_TURN = 15f
private const val BUNDLE_SEED = SEED + 90
private const val SCRATCH_SEED = SEED + 91
private const val PRESSURE_SEED = SEED + 92

/**
 * An even ground with long, torn bands of a nearly dry brush, dust, and bundles of scratches as thin as a hair. It repeats without a
 * seam. More [balance] leaves less dark, [contrast] goes from soft to black and white, and [turnVariation] (in degrees) says how much it
 * all bends.
 */
internal class ScrapedPattern(
    val balance: Float = 0.5f,
    val contrast: Float = 0f,
    val turnVariation: Float = USUAL_TURN,
    private val isInverted: Boolean = false,
) {
    /** The picture has [size] rows from the top down. */
    suspend fun draw(size: Int): FloatArray = shaded(ground(size))

    /** What takes long about a picture. It is the same for all patterns with this [turnVariation]. */
    suspend fun ground(size: Int): FloatArray {
        val ground = FloatArray(size * size)
        val invSize = 1f / size
        inParts(ground.size) { part ->
            val scraped = ScrapedGround(turnVariation)
            var y = part.first / size
            var x = part.first - y * size
            var vy = (y + MIDDLE) * invSize
            scraped.prepareRow(vy)
            for (i in part) {
                ground[i] = scraped.at((x + MIDDLE) * invSize, vy)
                if (++x == size) {
                    x = 0
                    y++
                    vy = (y + MIDDLE) * invSize
                    scraped.prepareRow(vy)
                }
            }
        }
        return ground
    }

    /** The picture on a [ground]. */
    suspend fun shaded(ground: FloatArray): FloatArray {
        val invSoftness = 1f / ((1f - contrast.coerceIn(0f, 1f)).pow(0.6f) + SHARPEST)
        val bias = balance - 1f
        val picture = FloatArray(ground.size)
        forEachOnAllCores(picture.size) {
            val shade = ((ground[it] + bias) * invSoftness + MIDDLE).coerceIn(0f, 1f)
            picture[it] = if (isInverted) 1f - shade else shade
        }
        return picture
    }

    private companion object {
        const val SHARPEST = 0.01f
    }
}

/** Remembers cells of the last place, so it is quick from one pixel to the next, and only one thread may use it. */
private class ScrapedGround(turnVariation: Float) {
    private val bend = 0.06f * turnVariation / USUAL_TURN
    private val halfBend = abs(bend) * MIDDLE + 1e-4f
    private val aside = LayeredNoise(3, SEED + 1, layers = 4)
    private val down = LayeredNoise(3, SEED + 11, layers = 4)

    /** Mostly upright strokes, and rarer ones that lean further. */
    private val strokes = arrayOf(
        DryStrokes(4, 1, rarity = 0f, seed = SEED + 100),
        DryStrokes(3, -1, rarity = 0.03f, seed = SEED + 200),
        DryStrokes(5, 2, rarity = 0.05f, seed = SEED + 300),
        DryStrokes(2, -1, rarity = 0.07f, seed = SEED + 400),
        DryStrokes(1, 1, rarity = 0.09f, seed = SEED + 500),
    )
    private val finestDust = UprightNoise(1150, 1000, SEED + 30)
    private val fineDust = UprightNoise(600, 400, SEED + 29)
    private val fineCrumbs = UprightNoise(270, 230, SEED + 28)
    private val crumbs = UprightNoise(120, 105, SEED + 27)
    private val activeBundles = arrayOfNulls<ScratchBundle>(bundles.size)
    private var activeBundleCount = 0

    fun prepareRow(y: Float) {
        aside.prepareRow(y)
        down.prepareRow(y)
        var count = 0
        for (i in bundles.indices) {
            val bundle = bundles[i]
            if (bundle.mayReachRow(y, halfBend)) activeBundles[count++] = bundle
        }
        activeBundleCount = count
    }

    fun at(x: Float, y: Float): Float {
        val bentX = x + (aside.atRow(x) - MIDDLE) * bend
        val bentY = y + (down.atRow(x) - MIDDLE) * bend
        var darkest = Float.MAX_VALUE
        for (i in strokes.indices) darkest = strokes[i].darker(bentX, bentY, darkest)
        val dark = (darkest + dust(bentX, bentY)) * 0.62f
        var maxWorn = 0f
        for (i in 0 until activeBundleCount) {
            val v = activeBundles[i]!!.at(bentX, bentY)
            if (v > maxWorn) maxWorn = v
        }
        return AVERAGE + dark - maxWorn * WORN_STRENGTH
    }

    /** Crumbs and specks that break the strokes up. */
    private fun dust(x: Float, y: Float): Float {
        val specks = (finestDust.at(x, y) - MIDDLE) + (fineDust.at(x, y) - MIDDLE) * 0.9f
        val larger = (fineCrumbs.at(x, y) - MIDDLE) * 0.8f + (crumbs.at(x, y) - MIDDLE) * 0.6f
        val strength = 0.9f
        return (specks + larger) * strength
    }

    private companion object {
        const val AVERAGE = 0.91f
        const val WORN_STRENGTH = 0.9f
        val bundles = Array(18) { ScratchBundle(it) }
    }
}

/** Bands of dry-brush strokes in one direction, which is [right] steps across and [down] steps down. The lower, the darker. */
private class DryStrokes(right: Int, down: Int, private val rarity: Float, seed: Int) {
    private class Layer(right: Int, down: Int, across: Float, along: Float, val strength: Float, seed: Int) {
        val halfStrength = strength * MIDDLE
        val noise = TurnedNoise(right, down, across, along, seed)
    }

    private val layers = arrayOf(
        Layer(right, down, across = 13f, along = 3.5f, strength = 1.5f, seed + 1),
        Layer(right, down, across = 30f, along = 7f, strength = 1.3f, seed + 2),
        Layer(right, down, across = 70f, along = 14f, strength = 0.9f, seed + 3),
        Layer(right, down, across = 150f, along = 24f, strength = 0.56f, seed + 4),
        Layer(right, down, across = 330f, along = 50f, strength = 0.72f, seed + 5),
        Layer(right, down, across = 680f, along = 110f, strength = 0.8f, seed + 6),
    )

    private val most = layers.sumOf { it.strength.toDouble() }.toFloat() / 2

    /** The darker one of these strokes and [other]. Stops as soon as the layers that are left can't make it darker than that. */
    fun darker(x: Float, y: Float, other: Float): Float {
        var sum = rarity
        var left = most
        for (i in layers.indices) {
            val layer = layers[i]
            if (sum - left > other) return other
            sum += (layer.noise.at(x, y) - MIDDLE) * layer.strength
            left -= layer.halfStrength
        }
        return min(sum, other)
    }
}

/** A few thin, slightly bent scratches that run nearly side by side and break off here and there. */
private class ScratchBundle(private val number: Int) {
    private val x = part(1)
    private val y = part(2)
    private val length = 0.07f + 0.13f * part(3)
    private val curve = (part(4) - MIDDLE) * 1.6f
    private val turn = 0.1f + (part(0) - MIDDLE) * 2.4f
    private val cos = cos(turn)
    private val sin = sin(turn)
    private val reach = length * 1.5f + 0.05f
    private val more = part(5) * 6
    private val scratches = Array(3 + more.toInt()) { Scratch(number * 16 + it, length) }
    private val minAlong = scratches.minOf { it.minAlong }
    private val maxAlong = scratches.maxOf { it.maxAlong }
    private val maxBeside = scratches.maxOf { it.maxBeside(curve) }

    private fun part(use: Int) = random(number, use, BUNDLE_SEED)

    fun mayReachRow(rowY: Float, margin: Float): Boolean = abs(nearest(rowY - y)) <= reach + margin

    fun at(atX: Float, atY: Float): Float {
        val fromX = nearest(atX - x)
        val fromY = nearest(atY - y)
        if (abs(fromX) > reach || abs(fromY) > reach) return 0f
        val along = fromX * cos + fromY * sin
        val beside = fromY * cos - fromX * sin
        if (along <= minAlong || along >= maxAlong || abs(beside) >= maxBeside) return 0f
        var strongest = 0f
        for (i in scratches.indices) {
            val v = scratches[i].at(along, beside, curve)
            if (v > strongest) strongest = v
        }
        return strongest
    }

    /** The shorter way round, as the pattern repeats. */
    private fun nearest(way: Float) = way - floorOf(way + MIDDLE)
}

private class Scratch(private val number: Int, bundleLength: Float) {
    private val start = (part(0) - MIDDLE) * bundleLength
    private val aside = (part(1) - MIDDLE) * 0.05f
    private val lean = (part(2) - MIDDLE) * 0.12f
    private val halfLength = bundleLength * (0.45f + 0.55f * part(3))
    private val fadeLength = halfLength * 0.7f
    private val invFadeSpan = 1f / (fadeLength - halfLength)
    private val breaks = part(4) * 50f

    val minAlong: Float get() = start - halfLength
    val maxAlong: Float get() = start + halfLength

    fun maxBeside(curve: Float): Float = abs(aside) + abs(lean) * halfLength + abs(curve) * halfLength * halfLength + THIN_FROM

    private fun part(use: Int) = random(number, use, SCRATCH_SEED)

    fun at(bundleAlong: Float, bundleBeside: Float, curve: Float): Float {
        val along = bundleAlong - start
        val absAlong = abs(along)
        if (absAlong >= halfLength) return 0f
        val absBeside = abs(bundleBeside - aside - lean * along + curve * along * along)
        if (absBeside >= THIN_FROM) return 0f
        val thin = ((absBeside - THIN_FROM) * INV_THIN_SPAN).coerceIn(0f, 1f)
        val place = along * 70f + breaks
        val here = floorOf(place)
        val pressure = mix(random(here, number, PRESSURE_SEED), random(here + 1, number, PRESSURE_SEED), place - here)
        return if (pressure > BROKEN) thin * ((absAlong - halfLength) * invFadeSpan).coerceIn(0f, 1f) else 0f
    }

    private companion object {
        const val THIN_FROM = 0.0009f
        const val THIN_TO = 0.00035f
        const val INV_THIN_SPAN = 1f / (THIN_TO - THIN_FROM)
        const val BROKEN = 0.38f
    }
}
