package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.strokes.StrokeAmounts
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun

/**
 * What the kernel painted, for steps that come again: in the next channels, in the next look, or in a copy of the layer, which has the
 * same strokes in objects of its own. With [isRenewed], new steps take the place of all before them once there is no more room.
 */
internal class SppPaintedRuns(private val isRenewed: Boolean) {
    private val byStrokes = HashMap<StrokeRun, HashMap<StrokePaint, StrokeAmounts>>()

    /** The same by the step, whose strokes then don't have to be looked at. */
    private val byAction = HashMap<SppObject, HashMap<StrokePaint, StrokeAmounts>>()
    private var room = MOST_TEXELS

    /** What [action] adds up to for each of [paints], if all of that is known. */
    fun find(action: SppObject, paints: List<StrokePaint>): List<StrokeAmounts>? {
        val found = byAction[action] ?: return null
        return paints.map { found[it] ?: return null }
    }

    /** The same if [action] is a copy of another step. */
    fun find(action: SppObject, run: StrokeRun): List<StrokeAmounts>? {
        byAction[action] = byStrokes[run.strokesOnly()] ?: return null
        return find(action, run.paints)
    }

    /** Keeps those of the [painted] amounts that hold no colors, which would take much more room. */
    fun keep(action: SppObject, run: StrokeRun, painted: List<StrokeAmounts>) {
        val plain = run.paints.zip(painted).filter { (_, amounts) -> amounts.colors.isEmpty() }.toMap()
        val size = plain.values.sumOf { it.texels.size.toLong() }
        if (isRenewed && size > room) {
            byStrokes.clear()
            byAction.clear()
            room = MOST_TEXELS
        }
        if (plain.isEmpty() || size > room) return
        room -= size
        byAction[action] = byStrokes.getOrPut(run.strokesOnly()) { HashMap() }.also { it += plain }
    }

    private fun StrokeRun.strokesOnly() = copy(paints = emptyList())

    private companion object {
        /** 128 MB. */
        const val MOST_TEXELS = 16L * 1024 * 1024
    }
}
