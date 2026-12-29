package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.Vec3

private const val ANGLE_DECIMALS = 1

/** A change of a length with its sign, as "+12 cm". */
internal fun SceneLength.change(metres: Float): String = "${signed(shown(metres), decimals)} ${measure.symbol}"

/** The change of a place, by the axes that it changed on: "X +12 cm · Z -3 cm". */
internal fun SceneLength.change(metres: Vec3): String = byAxis(metres, ::change)

/** A change of an angle with its sign, as "+35°". */
internal fun angleChange(degrees: Float): String = signed(degrees.toDouble(), ANGLE_DECIMALS) + "°"

/** The change of three angles, by the axes that they changed on. */
internal fun angleChange(degrees: Vec3): String = byAxis(degrees, ::angleChange)

private fun byAxis(change: Vec3, written: (Float) -> String): String {
    val none = written(0f)
    return listOf("X" to change.x, "Y" to change.y, "Z" to change.z)
        .map { (axis, by) -> axis to written(by) }
        .filter { (_, by) -> by != none }
        .joinToString(" · ") { (axis, by) -> "$axis $by" }
        .ifEmpty { none }
}

private fun signed(value: Double, decimals: Int): String =
    NumberFormatter.decimal(value, decimals).let { if (it.startsWith("-") || it == "0") it else "+$it" }
