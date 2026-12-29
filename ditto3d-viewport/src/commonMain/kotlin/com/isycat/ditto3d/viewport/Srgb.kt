package com.isycat.ditto3d.viewport

import kotlin.math.pow

// The curve of the sRGB standard: a straight line in the darkest part, a power above it.
private const val LINE_END = 0.0031308f
private const val LINE_SLOPE = 12.92f
private const val OFFSET = 0.055f
private const val POWER = 2.4f

fun srgbToLinear(value: Float): Float =
    if (value <= LINE_END * LINE_SLOPE) value / LINE_SLOPE else ((value + OFFSET) / (1f + OFFSET)).pow(POWER)

fun linearToSrgb(value: Float): Float = if (value <= LINE_END) value * LINE_SLOPE else (1f + OFFSET) * value.pow(1f / POWER) - OFFSET
