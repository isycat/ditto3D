package com.isycat.dittomat

import kotlin.math.ln

private const val HALF = 0.5f
private const val MIN_MIDDLE = 0.01f
private const val MAX_MIDDLE = 0.99f
private const val MIDDLE_EDGE = 0.05f
private const val BLUE = 2

/** Filters that change the values of an image, but not where they are. */
internal val SBS_COLOR_FILTERS: Map<String, SbsDraft.() -> Unit> = mapOf(
    "levels" to SbsDraft::levels,
    "curve" to SbsDraft::curve,
    "gradient" to SbsDraft::gradientMap,
    "hsl" to SbsDraft::hsl,
    "grayscaleconversion" to SbsDraft::grayscaleConversion,
    "shuffle" to SbsDraft::shuffle,
)

private fun SbsDraft.level(name: String, usual: Float): Float {
    val values = numbers(name) ?: return usual
    if (values.take(BLUE + 1).distinct().size > 1) similar = true
    return values.firstOrNull() ?: usual
}

private fun SbsDraft.levels() {
    val (low, high) = level("levelinlow", 0f) to level("levelinhigh", 1f)
    val (outLow, outHigh) = level("leveloutlow", 0f) to level("levelouthigh", 1f)
    val middle = level("levelinmid", HALF).coerceIn(MIN_MIDDLE, MAX_MIDDLE)
    val inverted = low > high
    // In Substance the middle is the input that becomes 0.5. Here it is the inverse of the exponent.
    val inverseExponent = ln(if (inverted) 1f - middle else middle) / ln(HALF)
    add(
        MatGraphNodeKind.Levels,
        minOf(low, high),
        inverseExponent,
        maxOf(low, high),
        if (inverted) outHigh else outLow,
        if (inverted) outLow else outHigh,
    )
    input("input1")
}

private fun SbsDraft.curve() {
    val points = sbsCurvePoints(source.lists["curveluminance"].orEmpty())
    val fit = fitCurve(points)
    if (fit.isClose || !source.isGray) {
        add(MatGraphNodeKind.Curve, fit.values)
        similar = !fit.isClose
    } else {
        add(MatGraphNodeKind.Function, name = "Curve")
        edit { it.copy(formula = curveFormula(points)) }
    }
    input("input1")
}

private class GradientStop(val position: Float, val color: List<Float>)

private fun SbsDraft.gradientMap() {
    val stops = source.lists["gradientrgba"].orEmpty().mapNotNull { cell ->
        val color = cell["value"]?.value(emptyMap())?.takeIf { it.size > BLUE } ?: return@mapNotNull null
        GradientStop(cell["position"]?.value(emptyMap())?.firstOrNull() ?: 0f, color)
    }.sortedBy { it.position }
    val (first, last) = (stops.firstOrNull() ?: BLACK) to (stops.lastOrNull() ?: WHITE)
    val middle = stops.getOrNull(1)?.takeIf { stops.size == GRADIENT_STOPS }
    val isMiddle = middle != null && middle.position in MIDDLE_EDGE..1f - MIDDLE_EDGE
    val isWhole = first.position == 0f && last.position == 1f
    val isPlain = stops.isEmpty() || (isWhole && (stops.size == 2 || isMiddle))
    if (isPlain) {
        val between = middle ?: GradientStop(HALF, first.color.zip(last.color) { a, b -> (a + b) / 2 })
        val colors = listOf(first, between, last).flatMap { it.color.take(BLUE + 1) } + between.position
        add(MatGraphNodeKind.GradientMap, colors)
        input("input1")
    } else {
        val channels = (0..BLUE).map { channel ->
            val node = add(MatGraphNodeKind.Function, name = "Gradient ${"RGB"[channel]}")
            edit { it.copy(formula = curveFormula(stops.map { stop -> CurvePoint(stop.position, stop.color[channel]) })) }
            input("input1")
            node
        }
        val merge = add(MatGraphNodeKind.RgbaMerge)
        channels.forEachIndexed { slot, node -> connect(node, merge, slot) }
    }
}

private const val GRADIENT_STOPS = 3
private val BLACK = GradientStop(0f, listOf(0f, 0f, 0f))
private val WHITE = GradientStop(1f, listOf(1f, 1f, 1f))

/** All three values are neutral at 0.5 in Substance. Here a saturation of 1 leaves the color as it is, and is the most. */
private fun SbsDraft.hsl() {
    val saturation = number("saturation", HALF) * 2
    if (saturation > 1f) similar = true
    add(MatGraphNodeKind.Hsl, number("hue", HALF) - HALF, saturation.coerceAtMost(1f), (number("luminosity", HALF) - HALF) * 2)
    input("input1")
}

private fun SbsDraft.grayscaleConversion() {
    val weights = numbers("channelsweights") ?: listOf(1f / 3, 1f / 3, 1f / 3)
    add(MatGraphNodeKind.Function, name = "Grayscale")
    weights.take(FORMULA_VALUE_COUNT).forEachIndexed { index, weight -> edit { it.withParam(FORMULA_VALUE_START + index, weight) } }
    edit { it.copy(formula = "a.r * p1 + a.g * p2 + a.b * p3 + a.a * p4") }
    input("input1")
}

private fun SbsDraft.shuffle() {
    val channels = listOf("channelred", "channelgreen", "channelblue", "channelalpha").mapIndexed { index, name ->
        val picked = number(name, index.toFloat()).toInt()
        add(MatGraphNodeKind.ChannelSplit, (picked % FORMULA_VALUE_COUNT).toFloat())
            .also { input(if (picked < FORMULA_VALUE_COUNT) "input1" else "input2") }
    }
    val merge = add(MatGraphNodeKind.RgbaMerge)
    channels.forEachIndexed { slot, node -> connect(node, merge, slot) }
}
