package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Measure
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.NumberFormatter

private const val FINEST_STEP_METRES = 0.01

/** How panels show the scene's lengths, which are kept in metres: in the project's own unit, or that of Preferences. */
internal class SceneLength private constructor(private val unit: LengthUnit, val measure: Measure, val decimals: Int) {
    /** One step of the arrows or of a drag, 1 cm of the scene whichever the unit. */
    val step: Double = FINEST_STEP_METRES / unit.metersPerUnit

    fun shown(metres: Float): Double = metres / unit.metersPerUnit

    /** [metres] with its unit. Small lengths keep three digits that say something. */
    fun text(metres: Float): String {
        val shown = shown(metres)
        return "${NumberFormatter.decimal(shown, maxOf(decimals, decimalsFor(shown)))} ${measure.symbol}"
    }

    fun kept(shown: Double): Float = (shown * unit.metersPerUnit).toFloat()

    companion object {
        fun of(unit: LengthUnit): SceneLength = when (unit) {
            LengthUnit.Millimeters -> SceneLength(unit, Measure.Millimetres, decimals = 1)
            LengthUnit.Centimeters -> SceneLength(unit, Measure.Centimetres, decimals = 2)
            LengthUnit.Meters -> SceneLength(unit, Measure.Metres, decimals = 3)
            LengthUnit.Kilometers -> SceneLength(unit, Measure.Kilometres, decimals = 5)
            LengthUnit.Inches -> SceneLength(unit, Measure.Inches, decimals = 2)
        }
    }
}

internal fun SceneEditorDocument.sceneLength(): SceneLength =
    SceneLength.of(state.projectSettings.lengthUnitOverride ?: state.viewportPrefs.lengthUnit)
