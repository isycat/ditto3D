package com.isycat.ditto3d.core.brushes

import com.isycat.ditto3d.core.PaintAlphaPreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Edge of a built-in tip. Its smallest specks still keep their shape at this size. */
const val TIP_SIZE = 256

private val DRAWN_TIPS = SHAPE_TIPS + GROWN_TIPS

private val BUILT_IN = PaintAlphaPreset.entries.associateWith { preset -> lazy { drawTip(preset, TIP_SIZE) } }

/** The built-in tip [preset], or null for a plain round dab. The first call draws it, which takes some milliseconds. */
fun builtInTip(preset: PaintAlphaPreset): FloatArray? = BUILT_IN.getValue(preset).value

/** Draws the tip [preset] at any [size], in rows from the bottom up. */
fun drawTip(preset: PaintAlphaPreset, size: Int): FloatArray? = when (preset) {
    PaintAlphaPreset.None -> null
    PaintAlphaPreset.Blot -> DirtTip().draw(size).fromBelow(size)
    PaintAlphaPreset.FineLines -> ScratchesTip().draw(size).fromBelow(size)
    PaintAlphaPreset.SpongeBlots -> SpongeTip.draw(size).fromBelow(size)
    PaintAlphaPreset.Drops -> DropsTip.draw(size).fromBelow(size)
    else -> PAINTED_TIPS[preset]?.draw(size)?.fromBelow(size) ?: drawBuiltInTip(size, DRAWN_TIPS[preset] ?: { x, y -> tipAt(preset, x, y) })
}

private fun drawBuiltInTip(size: Int, tip: (x: Float, y: Float) -> Float): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        for (col in 0 until size) {
            out[idx++] = tip(col * scale - 1f, y).coerceIn(0f, 1f)
        }
    }
    return out
}

/** How strongly the tip paints at a place in the dab, where both [x] and [y] go from -1 to 1. */
private fun tipAt(preset: PaintAlphaPreset, x: Float, y: Float): Float = when (preset) {
    PaintAlphaPreset.HardRound -> ramp(from = 1f, to = 0.85f, length2(x, y))
    PaintAlphaPreset.Square -> ramp(from = 0.86f, to = 0.78f, max(abs(x), abs(y)))
    PaintAlphaPreset.Grunge -> grunge(x, y)
    PaintAlphaPreset.Splatter -> splatter(x, y)
    PaintAlphaPreset.Scratches -> scratches(x, y)
    PaintAlphaPreset.Bolts -> bolt(x, y)
    PaintAlphaPreset.Weave -> weave(x, y)
    PaintAlphaPreset.Dirt -> dirt(x, y)
    PaintAlphaPreset.Specks -> specks(x, y)
    PaintAlphaPreset.Smears -> smears(x, y)
    PaintAlphaPreset.Bark -> bark(x, y)
    PaintAlphaPreset.BarkCracks -> barkCracks(x, y)
    else -> 1f
}

private fun length2(x: Float, y: Float): Float = sqrt(x * x + y * y)

private fun scratches(x: Float, y: Float): Float {
    val wave = abs(sin((x * 11f + sin(y * 4f)) * 0.5f))
    val crest = 0.86f
    return if (wave > crest) ramp(from = 1f, to = 0.55f, length2(x, y)) else 0f
}

private fun weave(x: Float, y: Float): Float {
    val threads = 5f * PI.toFloat()
    return ramp(from = 1f, to = 0.8f, length2(x, y)) * (1f + sin(x * threads) * sin(y * threads)) / 2
}

/** A bolt head with six sides and a shallow hollow. */
private fun bolt(x: Float, y: Float): Float {
    val r = length2(x, y)
    val rim = 0.76f * (0.92f + 0.08f * cos(atan2(y, x) * 6f))
    val hollow = 0.34f
    val depth = 0.25f
    return when {
        r >= rim -> 0f
        r < hollow -> depth
        else -> 1f
    }
}

/** Worn patches with a fine grain. */
private fun grunge(x: Float, y: Float): Float {
    val patches = layered(x * 2.6f + 3f, y * 2.6f, 11, 5) * 0.72f + layered(x * 12f, y * 12f, 23, 3) * 0.28f
    val grain = 0.5f + 0.5f * smooth(0.3f, 0.62f, layered(x * 17f, y * 17f, 31, 4))
    return smooth(from = 0.44f, to = 0.6f, patches) * grain * ragged(x, y, seed = 41, rough = 0.3f, soft = 0.35f)
}

/** Crumbs of three sizes on a thin film. */
private fun dirt(x: Float, y: Float): Float {
    val wx = x + bend(x * 9f, y * 9f, 51) * 0.13f
    val wy = y + bend(x * 9f, y * 9f, 57) * 0.13f
    val crumbs = maxOf(
        grains(wx * 3.6f, wy * 3.6f, 61, share = 0.45f, radii = 0.14f..0.5f),
        grains(wx * 8f + 0.4f, wy * 8f, 67, share = 0.55f, radii = 0.14f..0.55f) * 0.92f,
        grains(wx * 18f, wy * 18f + 0.7f, 73, share = 0.5f, radii = 0.15f..0.5f) * 0.8f,
    )
    val film = smooth(0.45f, 0.7f, layered(x * 4f, y * 4f, 79, 4)) * 0.35f
    return max(crumbs, film) * thinning(x, y, seed = 83, from = 0.55f)
}

/** Loose specks, for dust and fine dirt. */
private fun specks(x: Float, y: Float): Float {
    val wx = x + bend(x * 24f, y * 24f, 91) * 0.05f
    val wy = y + bend(x * 24f, y * 24f, 97) * 0.05f
    val specks = max(
        grains(wx * 11f, wy * 11f, 101, share = 0.4f, radii = 0.1f..0.42f),
        grains(wx * 24f, wy * 24f, 107, share = 0.35f, radii = 0.16f..0.48f) * 0.85f,
    )
    return specks * thinning(x, y, seed = 113, from = 0.5f)
}

/** A drop that burst, with small ones around it. */
private fun splatter(x: Float, y: Float): Float {
    val wx = x + bend(x * 5f, y * 5f, 121) * 0.16f
    val wy = y + bend(x * 5f, y * 5f, 127) * 0.16f
    val wr = length2(wx, wy)
    val dirX = if (wr > 0f) wx / wr else 1f
    val dirY = if (wr > 0f) wy / wr else 0f
    val reach = noise(dirX * 4.5f + 9f, dirY * 4.5f + 9f, 131).pow(2.2f)
    val core = smooth(0f, 0.05f, 0.2f + 0.42f * reach - wr)
    val drops = max(
        grains(wx * 4.5f, wy * 4.5f, 137, share = 0.4f, radii = 0.08f..0.4f),
        grains(wx * 10f, wy * 10f, 139, share = 0.3f, radii = 0.12f..0.4f),
    )
    return max(core, smooth(from = 0.05f, to = 0.35f, drops) * smooth(from = 0.99f, to = 0.9f, length2(x, y)))
}

/** Something wiped off upwards or downwards. */
private fun smears(x: Float, y: Float): Float {
    val wx = x + bend(x * 1.5f, y * 1.5f, 151) * 0.35f
    val streaks = layered(wx * 9f, y * 1.3f, 157, 4) * 0.6f + layered(wx * 26f, y * 2.4f, 163, 3) * 0.4f
    val gaps = layered(x * 4f, y * 4f, 167, 4)
    val hairs = 0.6f + 0.4f * layered(wx * 40f, y * 5f, 173, 2)
    val worn = streaks * 0.75f + gaps * 0.25f
    return smooth(from = 0.42f, to = 0.62f, worn) * hairs * ragged(x, y, seed = 179, rough = 0.35f, soft = 0.45f)
}

/** Upright plates of bark with fibers in them. */
private fun bark(x: Float, y: Float): Float {
    val furrows = Furrows(x, y)
    val plates = smooth(0.03f, 0.3f, furrows.edge) * (0.68f + 0.32f * furrows.tone)
    val fibers = 0.45f + 0.55f * smooth(0.25f, 0.65f, layered(furrows.x * 22f, y * 2.6f, 211, 4))
    return plates * fibers * ragged(x, y, seed = 223, rough = 0.4f, soft = 0.3f)
}

/** The furrows between the plates of [bark]. */
private fun barkCracks(x: Float, y: Float) =
    smooth(from = 0.13f, to = 0.02f, Furrows(x, y).edge) * ragged(x, y, seed = 229, rough = 0.35f, soft = 0.35f)

/** The plate of bark at a place: how far its edge is, and a shade of its own. */
private class Furrows(atX: Float, atY: Float) {
    val x = atX + bend(atX * 2f, atY * 2.2f, 191) * 0.28f + bend(atX * 9f, atY * 7f, 193) * 0.07f
    val edge: Float
    val tone: Float

    init {
        val across = x * 4.6f
        val along = (atY + bend(atX * 3f, atY * 3f, 197) * 0.3f) * 1.35f + 0.37f
        var nearestSq = Float.MAX_VALUE
        var secondSq = Float.MAX_VALUE
        var shade = 0f
        aroundCell(across, along) { column, row ->
            val dx = across - column - placeInCell(column, row, seed = 199, margin = 0.1f)
            val dy = along - row - placeInCell(column, row, seed = 200, margin = 0.1f)
            val d2 = dx * dx + dy * dy
            if (d2 < nearestSq) {
                secondSq = nearestSq
                nearestSq = d2
                shade = random(column, row, seed = 201)
            } else if (d2 < secondSq) {
                secondSq = d2
            }
        }
        edge = sqrt(secondSq) - sqrt(nearestSq)
        tone = shade
    }
}

/** Full in the middle of the dab, with an uneven edge that is [soft] wide and [rough] deep. */
private fun ragged(x: Float, y: Float, seed: Int, rough: Float, soft: Float): Float {
    val uneven = length2(x, y) + layered(x * 3.5f, y * 3.5f, seed, 4) * rough
    return smooth(from = 1f, to = 1f - soft, uneven)
}

/** Fades away unevenly from the distance [from] outwards. */
private fun thinning(x: Float, y: Float, seed: Int, from: Float): Float {
    val r = length2(x, y)
    val uneven = r + bend(x * 5f, y * 5f, seed) * 0.6f
    return smooth(from = 1f, to = from, uneven) * smooth(from = 1f, to = 0.85f, r)
}

/** Round grains in a [share] of the cells of a grid, each with its own place, strength and one of the [radii]. */
private fun grains(x: Float, y: Float, seed: Int, share: Float, radii: ClosedFloatingPointRange<Float>): Float {
    var strongest = 0f
    aroundCell(x, y) { column, row ->
        if (random(column, row, seed) < share) {
            val rRand = random(column, row, seed + 1)
            val radius = mix(radii.start, radii.endInclusive, rRand * rRand)
            val dx = x - column - placeInCell(column, row, seed = seed + 2, margin = 0.2f)
            val dy = y - row - placeInCell(column, row, seed = seed + 3, margin = 0.2f)
            val d2 = dx * dx + dy * dy
            if (d2 < radius * radius) {
                val strength = 0.55f + 0.45f * random(column, row, seed + 4)
                val v = ramp(from = radius, to = radius * 0.65f, sqrt(d2)) * strength
                if (v > strongest) strongest = v
            }
        }
    }
    return strongest
}

/** The same picture with its rows in the opposite order. */
private fun FloatArray.fromBelow(size: Int): FloatArray {
    val out = FloatArray(this.size)
    for (row in 0 until size) {
        val srcOff = (size - 1 - row) * size
        copyInto(out, destinationOffset = row * size, startIndex = srcOff, endIndex = srcOff + size)
    }
    return out
}
