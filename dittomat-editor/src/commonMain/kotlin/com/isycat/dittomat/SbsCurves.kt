package com.isycat.dittomat

import kotlin.math.abs
import kotlin.math.roundToInt

internal class CurvePoint(val x: Float, val y: Float)

private const val SEGMENT_STEPS = 8
private const val FIT_TOLERANCE = 0.01f
private const val THIRD = 1f / 3f
private const val DECIMALS = 100_000
private const val DECIMAL_PLACES = 5

private fun Map<String, SbsParameter>.point(name: String): CurvePoint? =
    this[name]?.value(emptyMap())?.takeIf { it.size > 1 }?.let { CurvePoint(it[0], it[1]) }

/** Points on the curve that the keys and handles of a Substance curve describe, from left to right. */
internal fun sbsCurvePoints(keys: List<Map<String, SbsParameter>>): List<CurvePoint> {
    val sorted = keys.mapNotNull { key ->
        key.point("position")?.let { Triple(key.point("left") ?: it, it, key.point("right") ?: it) }
    }.sortedBy { it.second.x }
    if (sorted.isEmpty()) return listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
    val points = arrayListOf(sorted.first().second)
    for ((from, to) in sorted.zipWithNext()) {
        for (step in 1..SEGMENT_STEPS) {
            val t = step.toFloat() / SEGMENT_STEPS
            points += CurvePoint(
                x = bezier(from.second.x, from.third.x, to.first.x, to.second.x, t),
                y = bezier(from.second.y, from.third.y, to.first.y, to.second.y, t),
            )
        }
    }
    return points
}

private const val BEZIER_MIDDLE = 3f

private fun bezier(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
    val u = 1f - t
    return u * u * u * a + BEZIER_MIDDLE * u * t * (u * b + t * c) + t * t * t * d
}

private fun List<CurvePoint>.at(x: Float): Float {
    val next = indexOfFirst { it.x >= x }
    if (next < 0) return last().y
    if (next == 0) return first().y
    val (from, to) = this[next - 1] to this[next]
    return if (to.x <= from.x) to.y else from.y + (to.y - from.y) * (x - from.x) / (to.x - from.x)
}

/** The values of a curve node, and whether that node can follow the curve closely. */
internal class CurveFit(val values: List<Float>, val isClose: Boolean)

/** A curve node has four values. The outer two are its ends, and the inner ones follow from the curve at the thirds. */
internal fun fitCurve(points: List<CurvePoint>): CurveFit {
    val (start, first) = points.at(0f) to points.at(THIRD)
    val (second, end) = points.at(2 * THIRD) to points.at(1f)
    // The cubic Bernstein curve through four evenly spaced points.
    val values = listOf(
        start,
        (-5f * start + 18f * first - 9f * second + 2f * end) / 6f,
        (2f * start - 9f * first + 18f * second - 5f * end) / 6f,
        end,
    )
    val isClose = values.all { it in 0f..1f } && points.all { point ->
        point.x !in 0f..1f || abs(bezier(values[0], values[1], values[2], values[3], point.x) - point.y) <= FIT_TOLERANCE
    }
    return CurveFit(values.map { it.coerceIn(0f, 1f) }, isClose)
}

/** A formula for straight lines between the points. */
internal fun curveFormula(points: List<CurvePoint>): String {
    val lines = points.zipWithNext().filter { (from, to) -> decimal(to.x) != decimal(from.x) && decimal(to.y) != decimal(from.y) }
    return decimal(points.first().y) + lines.joinToString("") { (from, to) ->
        val slope = (to.y - from.y) / (to.x - from.x)
        " + (${decimal(slope)}) * (min(max(a, ${decimal(from.x)}), ${decimal(to.x)}) - ${decimal(from.x)})"
    }
}

private fun decimal(value: Float): String {
    val digits = (abs(value) * DECIMALS).roundToInt()
    val sign = if (value < 0f && digits > 0) "-" else ""
    return "$sign${digits / DECIMALS}.${(digits % DECIMALS).toString().padStart(DECIMAL_PLACES, '0')}"
}
