package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Measure
import com.isycat.ditto3d.viewport.formatFixed
import kotlin.math.pow

/** How a number that the scene keeps in units of its own is shown: as [scale] times it, in [measure]. */
internal class Shown(val measure: Measure?, val scale: Double, val decimals: Int, val step: Double = 10.0.pow(-decimals)) {
    /** [value] as it is read, with its unit. */
    fun text(value: Float): String = formatFixed((value * scale).toFloat(), decimals) + measure?.symbol.orEmpty()

    companion object {
        val Percent = Shown(Measure.Percent, scale = 100.0, decimals = 1, step = 1.0)
        val Degrees = Shown(Measure.Degrees, scale = 1.0, decimals = 0)
        val Times = Shown(Measure.Times, scale = 1.0, decimals = 2)
        val Pixels = Shown(Measure.Pixels, scale = 1.0, decimals = 0)
        fun plain(decimals: Int = 2) = Shown(null, scale = 1.0, decimals = decimals)
    }
}

/** The scene's lengths, dragged a millimeter at a time, as a brush can be smaller than a centimeter. */
internal fun Ditto3dDocument.lengths(): Shown =
    sceneLength().let { Shown(it.measure, it.shown(1f), it.decimals, it.step / STEPS_PER_CENTIMETER) }

private const val STEPS_PER_CENTIMETER = 10
