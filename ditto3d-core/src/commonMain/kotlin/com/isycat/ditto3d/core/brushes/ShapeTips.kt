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

/** Tips that are one clear thing, such as a stitch or a leaf. A stroke that follows its path lays them along y. */
internal fun drawShapeTip(preset: PaintAlphaPreset, size: Int): FloatArray? = when (preset) {
    PaintAlphaPreset.Leaf -> drawLeaf(size)
    PaintAlphaPreset.Twig -> drawTwig(size)
    PaintAlphaPreset.Stitch -> drawCircleTip(size) { x, y -> stitch(x, y) }
    PaintAlphaPreset.CrossStitch -> drawCircleTip(size) { x, y -> crossStitch(x, y) }
    PaintAlphaPreset.Zigzag -> drawCircleTip(size) { x, y -> zigzag(x, y) }
    PaintAlphaPreset.Zipper -> drawCircleTip(size) { x, y -> zipper(x, y) }
    PaintAlphaPreset.Rope -> drawCircleTip(size) { x, y -> rope(x, y) }
    PaintAlphaPreset.Chain -> drawCircleTip(size) { x, y -> chain(x, y) }
    PaintAlphaPreset.Footprints -> drawBuiltInTip(size) { x, y -> footprints(x, y) }
    PaintAlphaPreset.Nail -> drawCircleTip(size) { x, y -> nail(x, y) }
    PaintAlphaPreset.Screw -> drawCircleTip(size) { x, y -> screw(x, y) }
    PaintAlphaPreset.Arrow -> drawCircleTip(size) { x, y -> arrow(x, y) }
    else -> null
}

private val STITCH_LINE = Line(0f, -0.42f, 0f, 0.42f)
private val CROSS_OVER_LINE = Line(-0.42f, -0.42f, 0.42f, 0.42f)
private val CROSS_UNDER_LINE = Line(0.42f, -0.42f, -0.42f, 0.42f)
private val ZIGZAG_THERE = Line(-0.45f, -0.5f, 0.45f, 0f)
private val ZIGZAG_BACK = Line(0.45f, 0f, -0.45f, 0.5f)
private val CHAIN_FRONT_LINE = Line(0f, -0.18f, 0f, 0.18f)
private val CHAIN_SIDE_LINE = Line(0f, 0.36f, 0f, 0.64f)
private val LEAF_STEM_LINE = Line(0f, -0.92f, 0f, -0.6f)

private fun stitch(x: Float, y: Float): Float {
    val mask = filled(line(x, y, STITCH_LINE) - 0.12f)
    if (mask == 0f) return 0f
    val twist = 0.8f + 0.2f * sin(y * 26f + x * 14f)
    return mask * twist
}

private fun crossStitch(x: Float, y: Float): Float {
    val toOver = line(x, y, CROSS_OVER_LINE)
    val over = filled(toOver - 0.1f)
    val under = filled(line(x, y, CROSS_UNDER_LINE) - 0.1f) * 0.75f
    val shadow = filled(toOver - 0.14f)
    return max(over, under * (1f - shadow))
}

private fun zigzag(x: Float, y: Float): Float {
    val there = line(x, y, ZIGZAG_THERE)
    val back = line(x, y, ZIGZAG_BACK)
    val thread = min(there, back) - 0.09f
    return filled(thread)
}

/** One tooth of each side, on the edge of the tape. */
private fun zipper(x: Float, y: Float): Float {
    val left = box(x + 0.16f, y + 0.25f, 0.28f, 0.1f) - 0.05f
    val right = box(x - 0.16f, y - 0.25f, 0.28f, 0.1f) - 0.05f
    val tape = filled(box(abs(x) - 0.62f, y, 0.12f, 0.55f)) * 0.35f
    return max(filled(min(left, right)), tape)
}

private fun rope(x: Float, y: Float): Float {
    val halfWidth = 0.42f
    val halfLength = 0.62f
    val inside = 1f - (x / halfWidth).pow(2)
    if (inside <= 0f || abs(y) > halfLength) return 0f
    val place = (y + x * 0.8f) * 2
    val besideStrand = (place - floorOf(place)) * 2 - 1f
    val round = sqrt(max(0f, 1f - besideStrand * besideStrand))
    val strand = 0.25f + 0.75f * round
    return strand * sqrt(inside)
}

/** A link seen from the front between two seen from the side. */
private fun chain(x: Float, y: Float): Float {
    val front = abs(line(x, y, CHAIN_FRONT_LINE) - 0.24f) - 0.075f
    val side = line(x, abs(y), CHAIN_SIDE_LINE) - 0.085f
    val link = filled(front) * 0.8f
    return max(filled(side), link)
}

private fun drawLeaf(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        val curve = 0.22f * y * y - 0.06f
        val along = (y + 0.7f) / 1.6f
        val hasBlade = along > 0f && along < 1f
        val halfWidth = if (hasBlade) 0.42f * sin(PI.toFloat() * along.pow(0.75f)).pow(0.9f) else 0f
        for (col in 0 until size) {
            val bx = col * scale - 1f - curve
            val stem = filled(line(bx, y, LEAF_STEM_LINE) - 0.025f) * 0.8f
            val body = if (hasBlade) bladeAtHalfWidth(bx, y, halfWidth) else 0f
            out[idx++] = max(body, stem).coerceIn(0f, 1f)
        }
    }
    return out
}

/** The flat part of a leaf from -0.7 to 0.9, with its veins drawn weaker. */
private fun blade(x: Float, y: Float): Float {
    val ax = abs(x)
    val maxHalfWidth = 0.432f
    val along = (y + 0.7f) / 1.6f
    if (ax >= maxHalfWidth || along <= 0f || along >= 1f) return 0f
    val halfWidth = 0.42f * sin(PI.toFloat() * along.pow(0.75f)).pow(0.9f)
    return bladeAtHalfWidth(x, y, halfWidth)
}

private fun bladeAtHalfWidth(x: Float, y: Float, halfWidth: Float): Float {
    val ax = abs(x)
    if (ax >= LEAF_BOUND_X) return 0f
    val body = filled(ax - halfWidth)
    if (body == 0f) return 0f
    val middleVein = 1f - filled(ax - 0.018f)
    val slanted = (y - ax * 0.8f) * 7f
    val sideVein = 1f - ramp(from = 0.12f, to = 0.04f, abs(slanted - floorOf(slanted) - 0.5f)) * 0.7f
    val veined = 0.35f + 0.65f * middleVein * sideVein
    return body * veined
}

private const val TWIG_LEAF_COUNT = 9
private const val LEAF_BOUND_X = 0.432f
private const val LEAF_BOUND_MIN_ALONG = 0.02f
private const val LEAF_BOUND_MAX_ALONG = 1.62f
private const val LEAF_BOUND_EPS = 1e-4f

private class TwigLeafSpec(number: Int) {
    val foot = -0.7f + number * 0.165f
    private val side = when {
        number == TWIG_LEAF_COUNT - 1 -> 0f
        number % 2 == 0 -> 1f
        else -> -1f
    }
    private val angle = side * (0.95f + 0.2f * random(number, 0, 5101))
    val stemX = 0.12f * sin(foot * 2.2f)
    val cosA = cos(angle)
    val sinA = sin(angle)
    private val leafScale = 0.27f - 0.008f * number
    val invScale = 1f / leafScale
    private val halfAcross = LEAF_BOUND_X * leafScale
    private val minAlong = LEAF_BOUND_MIN_ALONG * leafScale
    private val maxAlong = LEAF_BOUND_MAX_ALONG * leafScale
    private val xCenter = stemX + 0.5f * (minAlong + maxAlong) * sinA
    private val yCenter = foot + 0.5f * (minAlong + maxAlong) * cosA
    private val halfAlong = 0.5f * (maxAlong - minAlong)
    private val extX = abs(cosA) * halfAcross + abs(sinA) * halfAlong + LEAF_BOUND_EPS
    private val extY = abs(sinA) * halfAcross + abs(cosA) * halfAlong + LEAF_BOUND_EPS
    val minX = xCenter - extX
    val maxX = xCenter + extX
    val minY = yCenter - extY
    val maxY = yCenter + extY
}

private val TWIG_LEAVES = Array(TWIG_LEAF_COUNT) { TwigLeafSpec(it) }

/** A stem with small leaves on both sides and one at its end. */
private fun drawTwig(size: Int): FloatArray {
    val scale = 2f / (size - 1)
    val out = FloatArray(size * size)
    val active = arrayOfNulls<TwigLeafSpec>(TWIG_LEAF_COUNT)
    var idx = 0
    for (row in 0 until size) {
        val y = row * scale - 1f
        val bow = 0.12f * sin(y * 2.2f)
        val yExcess = max(0f, abs(y) - 0.8f)
        var activeCount = 0
        for (i in TWIG_LEAVES.indices) {
            val lf = TWIG_LEAVES[i]
            if (y >= lf.minY && y <= lf.maxY) active[activeCount++] = lf
        }
        for (col in 0 until size) {
            val x = col * scale - 1f
            val stem = filled(abs(x - bow) + yExcess - 0.018f)
            val leaves = twigLeavesPixel(x, y, active, activeCount)
            out[idx++] = max(stem, leaves).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun twigLeavesPixel(x: Float, y: Float, active: Array<TwigLeafSpec?>, activeCount: Int): Float {
    var leaves = 0f
    for (i in 0 until activeCount) {
        val lf = active[i]!!
        if (x < lf.minX || x > lf.maxX) continue
        val fromX = x - lf.stemX
        val fromY = y - lf.foot
        val across = fromX * lf.cosA - fromY * lf.sinA
        val along = fromX * lf.sinA + fromY * lf.cosA
        val v = blade(across * lf.invScale, along * lf.invScale - 0.72f)
        if (v > leaves) leaves = v
    }
    return leaves
}

/** A left and a right shoe, one step apart. */
private fun footprints(x: Float, y: Float): Float {
    val beside = 0.34f
    val ahead = 0.42f
    return max(sole(-(x + beside), y + ahead), sole(x - beside, y - ahead))
}

private fun sole(x: Float, y: Float): Float {
    val bx = (x - 0.01f) / 0.18f
    val by = (y - 0.17f) / 0.27f
    val ball = sqrt(bx * bx + by * by) - 1f
    val hx = x / 0.14f
    val hy = (y + 0.28f) / 0.15f
    val heel = sqrt(hx * hx + hy * hy) - 1f
    val arch = box(x + 0.02f, y + 0.08f, 0.085f, 0.2f) / 0.15f
    val shape = ramp(from = 0.06f, to = -0.06f, min(min(ball, heel), arch))
    if (shape == 0f) return 0f
    val tread = ramp(from = -0.7f, to = -0.2f, sin(y * 62f + abs(x) * 25f))
    return shape * tread
}

private fun nail(x: Float, y: Float): Float {
    val r2 = x * x + y * y
    val maxRadius = 0.612f
    if (r2 >= maxRadius * maxRadius) return 0f
    val away = sqrt(r2)
    val radius = 0.6f
    val mask = filled(away - radius)
    if (mask == 0f) return 0f
    val dents = 0.1f * noise(x * 6f, y * 6f, 5113)
    val raised = 0.75f + 0.25f * ramp(from = 0.4f, to = 0.55f, away)
    return mask * (raised - dents)
}

private fun screw(x: Float, y: Float): Float {
    val r2 = x * x + y * y
    val outer = 0.62f
    if (r2 >= outer * outer) return 0f
    val rim = ramp(from = outer, to = 0.5f, sqrt(r2))
    val slots = min(box(x, y, 0.36f, 0.07f), box(x, y, 0.07f, 0.36f))
    val slot = 0.9f * filled(slots)
    return rim * (1f - slot)
}

private fun arrow(x: Float, y: Float): Float {
    val shaft = box(x, y + 0.3f, 0.13f, 0.45f)
    val head = max(abs(x) * 0.8f + (y - 0.75f) * 0.6f, 0.1f - y)
    return filled(min(shaft, head))
}

/** 1 inside a shape and 0 outside, by the distance to its edge. */
internal fun filled(outside: Float) = ramp(from = 0.012f, to = -0.012f, outside)

internal class Line(val fromX: Float, val fromY: Float, toX: Float, toY: Float) {
    val wayX: Float = toX - fromX
    val wayY: Float = toY - fromY
    val invLenSq: Float = 1f / (wayX * wayX + wayY * wayY)
}

/** Squared distance from a place to [line]. */
internal fun lineDistSq(x: Float, y: Float, line: Line): Float {
    val along = (((x - line.fromX) * line.wayX + (y - line.fromY) * line.wayY) * line.invLenSq).coerceIn(0f, 1f)
    val dx = x - line.fromX - along * line.wayX
    val dy = y - line.fromY - along * line.wayY
    return dx * dx + dy * dy
}

/** How far a place is away from [line]. */
internal fun line(x: Float, y: Float, line: Line): Float = sqrt(lineDistSq(x, y, line))

/** How far a place is outside a box around the middle, below 0 inside. */
private fun box(x: Float, y: Float, halfWidth: Float, halfHeight: Float): Float {
    val beside = abs(x) - halfWidth
    val beyond = abs(y) - halfHeight
    val ox = max(beside, 0f)
    val oy = max(beyond, 0f)
    return sqrt(ox * ox + oy * oy) + min(max(beside, beyond), 0f)
}
