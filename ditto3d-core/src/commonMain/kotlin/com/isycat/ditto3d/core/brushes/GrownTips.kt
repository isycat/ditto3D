package com.isycat.ditto3d.core.brushes

import com.isycat.ditto3d.core.PaintAlphaPreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Tips for skin, liquids and other grown or spilled things. */
internal val GROWN_TIPS: Map<PaintAlphaPreset, (x: Float, y: Float) -> Float> = mapOf(
    PaintAlphaPreset.Veins to ::veins,
    PaintAlphaPreset.SkinPores to ::skinPores,
    PaintAlphaPreset.Wrinkles to ::wrinkles,
    PaintAlphaPreset.Leaks to ::leaks,
    PaintAlphaPreset.Fibers to ::fibers,
    PaintAlphaPreset.Crystals to ::crystals,
    PaintAlphaPreset.Dots to ::dots,
    PaintAlphaPreset.Ink to ::ink,
)

private class Vein(val line: Line, val width: Float) {
    val widthSq = width * width
    val core = width * 0.3f
    val minX = min(line.fromX, line.fromX + line.wayX) - width
    val maxX = max(line.fromX, line.fromX + line.wayX) + width
    val minY = min(line.fromY, line.fromY + line.wayY) - width
    val maxY = max(line.fromY, line.fromY + line.wayY) + width

    fun contains(x: Float, y: Float): Boolean = x in minX..maxX && y in minY..maxY
}

/** Where a vein begins, and the [angle] it sets out with. */
private class Sprout(val x: Float, val y: Float, val angle: Float)

private val VEINS by lazy {
    buildList { grow(Sprout(x = -0.1f, y = -0.85f, angle = 0.1f), width = 0.034f, steps = 15, seed = 5201) }.toTypedArray()
}

/** Adds a vein that winds upwards from a place, and lets thinner ones branch off. */
private fun MutableList<Vein>.grow(from: Sprout, width: Float, steps: Int, seed: Int) {
    val thinnest = 0.007f
    val reach = 0.9f
    val length = 0.115f
    if (width < thinnest) return
    var atX = from.x
    var atY = from.y
    for (step in 0 until steps) {
        val way = from.angle + (noise(step * 0.7f, 0f, seed) - 0.5f) * 1.9f
        val nextX = atX + length * sin(way)
        val nextY = atY + length * cos(way)
        if (nextX * nextX + nextY * nextY > reach * reach) return
        add(Vein(Line(atX, atY, nextX, nextY), width * (1f - step / (2f * steps))))
        atX = nextX
        atY = nextY
        if (step % 2 == 1) {
            val side = if (random(step, 1, seed) * 2 > 1f) 1f else -1f
            val aside = 0.6f + 0.5f * random(step, 2, seed)
            val thinner = width * 0.55f
            val shorter = steps * 2 / 3
            grow(Sprout(atX, atY, way + side * aside), thinner, shorter, seed + step + 1)
        }
    }
}

private fun veins(x: Float, y: Float): Float {
    var strongest = 0f
    for (i in VEINS.indices) {
        val vein = VEINS[i]
        if (!vein.contains(x, y)) continue
        val distSq = lineDistSq(x, y, vein.line)
        if (distSq >= vein.widthSq) continue
        val v = ramp(from = vein.width, to = vein.core, sqrt(distSq))
        if (v > strongest) strongest = v
    }
    return strongest
}

/** Pits between fine creases. */
private fun skinPores(x: Float, y: Float): Float {
    val fade = fading(x, y)
    if (fade == 0f) return 0f
    val cells = 11f
    val atX = x * cells + bend(x * 5f, y * 5f, 5231)
    val atY = y * cells + bend(x * 5f, y * 5f, 5237)
    var nearestSq = 81f
    var secondSq = 81f
    aroundCell(atX, atY) { column, row ->
        val dx = atX - column - placeInCell(column, row, 5241, 0.1f)
        val dy = atY - row - placeInCell(column, row, 5242, 0.1f)
        val d2 = dx * dx + dy * dy
        if (d2 < nearestSq) {
            secondSq = nearestSq
            nearestSq = d2
        } else if (d2 < secondSq) {
            secondSq = d2
        }
    }
    val nearest = sqrt(nearestSq)
    val second = sqrt(secondSq)
    val crease = ramp(from = 0.16f, to = 0.02f, second - nearest) * 0.45f
    val pore = ramp(from = 0.2f, to = 0.1f, nearest)
    return max(crease, pore) * fade
}

private const val WRINKLE_COUNT = 9
private const val LEAK_COUNT = 9
private const val FIBER_COUNT = 26

private class WrinkleSpec(val number: Int) {
    val baseX = -0.72f + number * 0.18f
    val start = -0.45f - 0.4f * random(number, 0, 5267)
    val end = 0.45f + 0.4f * random(number, 1, 5267)
    val strength = 0.55f + 0.45f * random(number, 2, 5267)
}

private val WRINKLES = Array(WRINKLE_COUNT) { WrinkleSpec(it) }

/** Creases side by side that run along y, fade out and meet now and then. */
private fun wrinkles(x: Float, y: Float): Float {
    val fade = fading(x, y)
    if (fade == 0f) return 0f
    var strongest = 0f
    for (i in WRINKLES.indices) {
        val w = WRINKLES[i]
        val along = ramp(from = w.start, to = w.start + 0.4f, y) * ramp(from = w.end, to = w.end - 0.4f, y)
        if (along <= 0f) continue
        val middle = w.baseX + bend(w.number * 3.1f, y * 1.4f, 5261) * 0.5f
        val halfWidth = 0.05f * along * (0.6f + 0.6f * noise(w.number * 5f, y * 4f, 5273))
        if (halfWidth > 0f) {
            val v = w.strength * along * ramp(from = halfWidth, to = 0f, abs(x - middle))
            if (v > strongest) strongest = v
        }
    }
    return strongest * fade
}

private class LeakSpec(val number: Int) {
    val at = -0.72f + number * 0.18f + (random(number, 0, 5283) - 0.5f) * 0.12f
    val end = 0.55f - 1.35f * random(number, 1, 5283).pow(1.3f)
    val halfWidth = 0.018f + 0.035f * random(number, 2, 5283)
    val dropRadius = halfWidth * 1.5f
}

private val LEAKS = Array(LEAK_COUNT) { LeakSpec(it) }

/** Runs of a liquid from an uneven edge at the top, some with a drop at their end. */
private fun leaks(x: Float, y: Float): Float {
    val edge = 0.68f + bend(x * 3f, 0f, 5281) * 0.12f + 0.12f * x * x
    val pool = filled(max(edge - y, max(y - 0.86f, abs(x) - 0.82f)))
    val flare = 0.08f * ramp(from = 0.35f, to = 0.75f, y).pow(2)
    var runs = 0f
    for (i in LEAKS.indices) {
        val lk = LEAKS[i]
        val wave = lk.at + (noise(lk.number * 7f, y * 3f, 5287) - 0.5f) * 0.05f
        val run = filled(max(abs(x - wave) - lk.halfWidth - flare, max(lk.end - y, y - 0.8f)))
        val dxDrop = (x - wave) * 1.1f
        val dyDrop = (y - lk.end) * 0.7f
        val drop = filled(sqrt(dxDrop * dxDrop + dyDrop * dyDrop) - lk.dropRadius)
        runs = max(runs, max(run, drop))
    }
    return max(pool, runs)
}

private class FiberSpec(number: Int) {
    private val angle = random(number, 0, 5297) * PI.toFloat()
    val originX = (random(number, 1, 5297) - 0.5f) * 1.1f
    val originY = (random(number, 2, 5297) - 0.5f) * 1.1f
    val cosA = cos(angle)
    val sinA = sin(angle)
    val bow = (random(number, 3, 5297) - 0.5f) * 1.6f
    val length = 0.25f + 0.35f * random(number, 4, 5297)
    val fadeLength = length * 0.7f
    val strength = 0.5f + 0.5f * random(number, 5, 5297)
}

private val FIBERS = Array(FIBER_COUNT) { FiberSpec(it) }

/** Loose thin hairs in every direction, bent a little. */
private fun fibers(x: Float, y: Float): Float {
    val fade = fading(x, y)
    if (fade == 0f) return 0f
    var strongest = 0f
    for (i in FIBERS.indices) {
        val f = FIBERS[i]
        val fromX = x - f.originX
        val fromY = y - f.originY
        val along = fromX * f.cosA + fromY * f.sinA
        val end = ramp(from = f.length, to = f.fadeLength, abs(along))
        if (end <= 0f) continue
        val beside = fromY * f.cosA - fromX * f.sinA
        val hair = ramp(from = 0.02f, to = 0.006f, abs(beside - f.bow * along * along))
        val v = f.strength * hair * end
        if (v > strongest) strongest = v
    }
    return strongest * fade
}

/** Flat facets with sharp edges, each lit from its own side. */
private fun crystals(x: Float, y: Float): Float {
    val edge = 0.96f
    val border = filled(max(abs(x), abs(y)) - edge)
    if (border == 0f) return 0f
    val cells = 4f
    val middle = 0.5f
    val within = 9f
    val sx = x * cells
    val sy = y * cells
    var nearest = 9f
    var bestCol = 0
    var bestRow = 0
    var bestAwayX = 0f
    var bestAwayY = 0f
    aroundCell(sx, sy) { column, row ->
        val awayX = sx - column - placeInCell(column, row, 5303, 0.05f)
        val awayY = sy - row - placeInCell(column, row, 5309, 0.05f)
        val away = max(abs(awayX) + abs(awayY) * 0.4f, abs(awayY))
        if (away < nearest) {
            nearest = away
            bestCol = column
            bestRow = row
            bestAwayX = awayX
            bestAwayY = awayY
        }
    }
    val cx = bestCol + middle
    val cy = bestRow + middle
    if (cx * cx + cy * cy >= within) return 0f
    val side = random(bestCol, bestRow, 5311) * 2 * PI.toFloat()
    val slope = (bestAwayX * cos(side) + bestAwayY * sin(side)) * 0.45f
    val tone = 0.25f + 0.6f * random(bestCol, bestRow, 5323)
    val darkest = 0.05f
    return (tone + slope).coerceIn(darkest, 1f) * border
}

/** A grid of dots that get smaller outwards. */
private fun dots(x: Float, y: Float): Float {
    val r2 = x * x + y * y
    if (r2 >= 1f) return 0f
    val radius = 0.4f * ramp(from = 1f, to = 0.35f, sqrt(r2))
    val smallest = 0.03f
    if (radius < smallest) return 0f
    val cells = 5.5f
    val atX = (x + y) * cells / 2
    val atY = (y - x) * cells / 2
    val dx = atX - floorOf(atX) - 0.5f
    val dy = atY - floorOf(atY) - 0.5f
    val away = sqrt(dx * dx + dy * dy)
    val soft = 0.05f
    return ramp(from = radius + soft, to = radius - soft, away)
}

/** A solid stroke of ink with a slightly uneven edge. */
private fun ink(x: Float, y: Float): Float {
    val r2 = x * x + y * y
    val innerSq = 0.632f * 0.632f
    val outerSq = 0.928f * 0.928f
    if (r2 <= innerSq) return 1f
    if (r2 >= outerSq) return 0f
    val edge = 0.78f + bend(x * 3f, y * 3f, 5333) * 0.2f + (noise(x * 24f, y * 24f, 5347) - 0.5f) * 0.07f
    return filled(sqrt(r2) - edge)
}

private fun fading(x: Float, y: Float): Float {
    val r2 = x * x + y * y
    val outer = 0.97f
    return if (r2 >= outer * outer) 0f else smooth(from = outer, to = 0.55f, sqrt(r2))
}
