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
internal fun drawGrownTip(preset: PaintAlphaPreset, size: Int): FloatArray? = when (preset) {
    PaintAlphaPreset.Veins -> drawVeins(size)
    PaintAlphaPreset.Wrinkles -> drawWrinkles(size)
    PaintAlphaPreset.Leaks -> drawLeaks(size)
    PaintAlphaPreset.Fibers -> drawFibers(size)
    PaintAlphaPreset.SkinPores -> drawCircleTip(size) { x, y -> skinPores(x, y) }
    PaintAlphaPreset.Crystals -> drawBuiltInTip(size) { x, y -> crystals(x, y) }
    PaintAlphaPreset.Dots -> drawCircleTip(size) { x, y -> dots(x, y) }
    PaintAlphaPreset.Ink -> drawCircleTip(size) { x, y -> ink(x, y) }
    else -> null
}

private class Vein(val line: Line, val width: Float) {
    val widthSq = width * width
    val core = width * 0.3f
    val minX = min(line.fromX, line.fromX + line.wayX) - width
    val maxX = max(line.fromX, line.fromX + line.wayX) + width
    val minY = min(line.fromY, line.fromY + line.wayY) - width
    val maxY = max(line.fromY, line.fromY + line.wayY) + width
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

private fun drawVeins(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    val all = VEINS
    val active = arrayOfNulls<Vein>(all.size)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        var activeCount = 0
        for (i in all.indices) {
            val vein = all[i]
            if (y >= vein.minY && y <= vein.maxY) active[activeCount++] = vein
        }
        if (activeCount == 0) {
            idx += size
            continue
        }
        for (col in 0 until size) {
            val x = col * scale - 1f
            out[idx++] = veinsRowValue(x, y, active, activeCount).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun veinsRowValue(x: Float, y: Float, active: Array<Vein?>, activeCount: Int): Float {
    var strongest = 0f
    for (i in 0 until activeCount) {
        val vein = active[i]!!
        if (x < vein.minX || x > vein.maxX) continue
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
private const val FADE_OUTER = 0.97f
private const val FADE_OUTER_SQ = FADE_OUTER * FADE_OUTER
private const val FILLED_SOFT = 0.012f
private const val LEAK_TOP = 0.8f
private const val DROP_X_SCALE = 1.1f
private const val DROP_Y_SCALE = 0.7f
private const val LEAK_WAVE_NUMBER_SCALE = 7f
private const val LEAK_WAVE_Y_SCALE = 3f
private const val LEAK_WAVE_SEED = 5287
private const val LEAK_WAVE_HALF = 0.5f
private const val LEAK_WAVE_AMP = 0.05f
private const val FIBER_WIDTH = 0.02f
private const val FIBER_BOUND_EPS = 1e-4f

private class WrinkleSpec(val number: Int) {
    val baseX = -0.72f + number * 0.18f
    val start = -0.45f - 0.4f * random(number, 0, 5267)
    val end = 0.45f + 0.4f * random(number, 1, 5267)
    val strength = 0.55f + 0.45f * random(number, 2, 5267)
}

private val WRINKLES = Array(WRINKLE_COUNT) { WrinkleSpec(it) }

/** Creases side by side that run along y, fade out and meet now and then. */
private fun drawWrinkles(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    val mid = FloatArray(WRINKLE_COUNT)
    val halfW = FloatArray(WRINKLE_COUNT)
    val gain = FloatArray(WRINKLE_COUNT)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        if (y * y >= FADE_OUTER_SQ) {
            idx += size
            continue
        }
        val active = prepareWrinkleRow(y, mid, halfW, gain)
        if (active == 0) {
            idx += size
            continue
        }
        for (col in 0 until size) {
            val x = col * scale - 1f
            val fade = fading(x, y)
            if (fade > 0f) {
                out[idx] = (wrinkleRowPixel(x, active, mid, halfW, gain) * fade).coerceIn(0f, 1f)
            }
            idx++
        }
    }
    return out
}

private fun prepareWrinkleRow(y: Float, mid: FloatArray, halfW: FloatArray, gain: FloatArray): Int {
    var active = 0
    for (i in WRINKLES.indices) {
        val w = WRINKLES[i]
        val along = ramp(from = w.start, to = w.start + 0.4f, y) * ramp(from = w.end, to = w.end - 0.4f, y)
        if (along <= 0f) continue
        val hw = 0.05f * along * (0.6f + 0.6f * noise(w.number * 5f, y * 4f, 5273))
        if (hw <= 0f) continue
        val middle = w.baseX + bend(w.number * 3.1f, y * 1.4f, 5261) * 0.5f
        mid[active] = middle
        halfW[active] = hw
        gain[active] = w.strength * along
        active++
    }
    return active
}

private fun wrinkleRowPixel(x: Float, active: Int, mid: FloatArray, halfW: FloatArray, gain: FloatArray): Float {
    var strongest = 0f
    for (i in 0 until active) {
        val dx = abs(x - mid[i])
        val hw = halfW[i]
        if (dx < hw) {
            val v = gain[i] * ramp(from = hw, to = 0f, dx)
            if (v > strongest) strongest = v
        }
    }
    return strongest
}

private class LeakSpec(val number: Int) {
    val at = -0.72f + number * 0.18f + (random(number, 0, 5283) - 0.5f) * 0.12f
    val end = 0.55f - 1.35f * random(number, 1, 5283).pow(1.3f)
    val halfWidth = 0.018f + 0.035f * random(number, 2, 5283)
    val dropRadius = halfWidth * 1.5f
    val dropRadiusPlusSoft = dropRadius + FILLED_SOFT
    val dropLimit = dropRadiusPlusSoft / DROP_X_SCALE
}

private val LEAKS = Array(LEAK_COUNT) { LeakSpec(it) }

private class LeakRowState {
    val specs = arrayOfNulls<LeakSpec>(LEAK_COUNT)
    val waves = FloatArray(LEAK_COUNT)
    val runLimits = FloatArray(LEAK_COUNT)
    val yRunBounds = FloatArray(LEAK_COUNT)
    val dyDropSq = FloatArray(LEAK_COUNT)
    var count = 0

    fun prepare(y: Float, flare: Float) {
        var n = 0
        for (i in LEAKS.indices) {
            val lk = LEAKS[i]
            val yRunBound = max(lk.end - y, y - LEAK_TOP)
            val dyDrop = (y - lk.end) * DROP_Y_SCALE
            if (yRunBound >= FILLED_SOFT && abs(dyDrop) >= lk.dropRadiusPlusSoft) continue
            specs[n] = lk
            val waveNoise = noise(lk.number * LEAK_WAVE_NUMBER_SCALE, y * LEAK_WAVE_Y_SCALE, LEAK_WAVE_SEED)
            waves[n] = lk.at + (waveNoise - LEAK_WAVE_HALF) * LEAK_WAVE_AMP
            runLimits[n] = lk.halfWidth + flare + FILLED_SOFT
            yRunBounds[n] = yRunBound
            dyDropSq[n] = dyDrop * dyDrop
            n++
        }
        count = n
    }
}

/** Runs of a liquid from an uneven edge at the top, some with a drop at their end. */
private fun drawLeaks(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    val edges = FloatArray(size) { col ->
        val x = col * scale - 1f
        0.68f + bend(x * 3f, 0f, 5281) * 0.12f + 0.12f * x * x
    }
    val rowState = LeakRowState()
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        val flare = 0.08f * ramp(from = 0.35f, to = 0.75f, y).pow(2)
        rowState.prepare(y, flare)
        val yPoolBound = y - 0.86f
        for (col in 0 until size) {
            val x = col * scale - 1f
            val pool = filled(max(edges[col] - y, max(yPoolBound, abs(x) - 0.82f)))
            out[idx++] = max(pool, leakRunsPixel(x, flare, rowState)).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun leakRunsPixel(x: Float, flare: Float, state: LeakRowState): Float {
    var runs = 0f
    for (i in 0 until state.count) {
        val lk = state.specs[i]!!
        val dx = x - state.waves[i]
        val absDx = abs(dx)
        if (absDx >= state.runLimits[i] && absDx >= lk.dropLimit) continue
        val run = filled(max(absDx - lk.halfWidth - flare, state.yRunBounds[i]))
        val dxDrop = dx * DROP_X_SCALE
        val drop = filled(sqrt(dxDrop * dxDrop + state.dyDropSq[i]) - lk.dropRadius)
        runs = max(runs, max(run, drop))
    }
    return runs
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
    private val maxBeside = abs(bow) * length * length + FIBER_WIDTH
    private val extX = abs(cosA) * length + abs(sinA) * maxBeside + FIBER_BOUND_EPS
    private val extY = abs(sinA) * length + abs(cosA) * maxBeside + FIBER_BOUND_EPS
    val minX = originX - extX
    val maxX = originX + extX
    val minY = originY - extY
    val maxY = originY + extY
}

private val FIBERS = Array(FIBER_COUNT) { FiberSpec(it) }

/** Loose thin hairs in every direction, bent a little. */
private fun drawFibers(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    val active = arrayOfNulls<FiberSpec>(FIBER_COUNT)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        if (y * y >= FADE_OUTER_SQ) {
            idx += size
            continue
        }
        var activeCount = 0
        for (i in FIBERS.indices) {
            val f = FIBERS[i]
            if (y >= f.minY && y <= f.maxY) active[activeCount++] = f
        }
        if (activeCount == 0) {
            idx += size
            continue
        }
        for (col in 0 until size) {
            val x = col * scale - 1f
            val fade = fading(x, y)
            if (fade > 0f) {
                out[idx] = (fiberRowPixel(x, y, active, activeCount) * fade).coerceIn(0f, 1f)
            }
            idx++
        }
    }
    return out
}

private fun fiberRowPixel(x: Float, y: Float, active: Array<FiberSpec?>, activeCount: Int): Float {
    var strongest = 0f
    for (i in 0 until activeCount) {
        val f = active[i]!!
        if (x < f.minX || x > f.maxX) continue
        val fromX = x - f.originX
        val fromY = y - f.originY
        val along = fromX * f.cosA + fromY * f.sinA
        val end = ramp(from = f.length, to = f.fadeLength, abs(along))
        if (end <= 0f) continue
        val beside = fromY * f.cosA - fromX * f.sinA
        val hair = ramp(from = FIBER_WIDTH, to = 0.006f, abs(beside - f.bow * along * along))
        val v = f.strength * hair * end
        if (v > strongest) strongest = v
    }
    return strongest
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
    return if (r2 >= FADE_OUTER_SQ) 0f else smooth(from = FADE_OUTER, to = 0.55f, sqrt(r2))
}
