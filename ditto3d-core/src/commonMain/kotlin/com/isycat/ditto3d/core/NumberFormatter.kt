package com.isycat.ditto3d.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Single user-facing number & unit formatter.
 *
 * Rounds to display precision so floating-point noise never reaches the UI, formats coordinates
 * with the unit stated once (`"90, -18, 0 mm"`), and formats angles with `°` (`"45°"`).
 */
object NumberFormatter {
    private const val DEFAULT_DECIMALS = 2
    private const val ZERO_SNAP = 1e-9
    private const val GROUP_SIZE = 3

    fun decimal(value: Double, maxDecimals: Int = DEFAULT_DECIMALS, decimalSeparator: Char = '.'): String {
        val clean = if (abs(value) < ZERO_SNAP) 0.0 else value
        val factor = 10.0.pow(maxDecimals)
        val scaled = (clean * factor).roundToLong()
        if (scaled == 0L) return "0"
        val negative = scaled < 0L
        val absScaled = abs(scaled)
        val factorLong = factor.roundToLong()
        val whole = absScaled / factorLong
        val frac = absScaled % factorLong
        val prefix = if (negative) "-" else ""
        if (frac == 0L) return "$prefix$whole"
        val fracStr = frac.toString().padStart(maxDecimals, '0').trimEnd('0')
        return "$prefix$whole$decimalSeparator$fracStr"
    }

    fun length(meters: Double, unit: LengthUnit = LengthUnit.Millimeters, maxDecimals: Int = DEFAULT_DECIMALS): String {
        val converted = meters / unit.metersPerUnit
        return "${decimal(converted, maxDecimals)} ${unit.suffix}"
    }

    fun coordinates(vec: Vec3, unit: LengthUnit = LengthUnit.Millimeters, maxDecimals: Int = DEFAULT_DECIMALS): String {
        val sx = decimal(vec.x.toDouble() / unit.metersPerUnit, maxDecimals)
        val sy = decimal(vec.y.toDouble() / unit.metersPerUnit, maxDecimals)
        val sz = decimal(vec.z.toDouble() / unit.metersPerUnit, maxDecimals)
        return "$sx, $sy, $sz ${unit.suffix}"
    }

    fun degrees(value: Double, maxDecimals: Int = 1): String = "${decimal(value, maxDecimals)}°"

    fun count(value: Int): String {
        val digits = value.toString()
        if (digits.length <= GROUP_SIZE) return digits
        val out = StringBuilder(digits.length + digits.length / GROUP_SIZE)
        val start = if (digits[0] == '-') 1 else 0
        if (start == 1) out.append('-')
        val body = digits.substring(start)
        body.forEachIndexed { idx, ch ->
            if (idx > 0 && (body.length - idx) % GROUP_SIZE == 0) out.append(',')
            out.append(ch)
        }
        return out.toString()
    }
}
