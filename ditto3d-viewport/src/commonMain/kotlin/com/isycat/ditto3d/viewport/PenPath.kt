package com.isycat.ditto3d.viewport

import kotlin.math.abs
import kotlin.math.hypot

/** One reading of the pointer along a drag, in the units of the drag that carries it. */
data class PenPoint(val x: Float, val y: Float, val pressure: Float = 1f)

/**
 * The points of one display frame's drag that a straight line at an even pressure would miss.
 *
 * A pointer reports far more often than the display refreshes, so a quick curve bends between two frames. The path holds
 * at most [CAPACITY] points whatever the report rate, and [take] hands on only those the stroke needs: none for a
 * straight drag, so its cost is that of the frame's single step.
 */
internal class PenPath {
    private val points = ArrayList<PenPoint>(CAPACITY)

    /** Every how many reports one is kept, doubled each time the path fills up. */
    private var stride = 1
    private var skipped = 0

    fun add(point: PenPoint) {
        if (++skipped < stride) return
        skipped = 0
        if (points.size == CAPACITY) {
            for (i in 0 until CAPACITY / 2) points[i] = points[i * 2 + 1]
            points.subList(CAPACITY / 2, CAPACITY).clear()
            stride *= 2
        }
        points.add(point)
    }

    /** The points between [from] and [to] that the line between them misses, in order, and an empty path after. */
    fun take(from: PenPoint, to: PenPoint): List<PenPoint> {
        val kept = if (points.isEmpty()) emptyList() else simplify(listOf(from) + points + to)
        clear()
        return kept
    }

    fun clear() {
        points.clear()
        stride = 1
        skipped = 0
    }

    private fun simplify(all: List<PenPoint>): List<PenPoint> {
        val keep = BooleanArray(all.size)
        markBends(all, 0, all.lastIndex, keep)
        return all.filterIndexed { i, _ -> keep[i] }
    }

    private fun markBends(all: List<PenPoint>, first: Int, last: Int, keep: BooleanArray) {
        var worst = 1f
        var bend = -1
        for (i in first + 1 until last) {
            val miss = missOf(all[first], all[last], all[i])
            if (miss > worst) {
                worst = miss
                bend = i
            }
        }
        if (bend < 0) return
        keep[bend] = true
        markBends(all, first, bend, keep)
        markBends(all, bend, last, keep)
    }

    /** How far [p] is from the line [a] to [b], where 1 is as far as goes unnoticed in place or in pressure. */
    private fun missOf(a: PenPoint, b: PenPoint, p: PenPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq > 0f) (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSq).coerceIn(0f, 1f) else 0f
        val away = hypot(p.x - (a.x + dx * t), p.y - (a.y + dy * t))
        val harder = abs(p.pressure - (a.pressure + (b.pressure - a.pressure) * t))
        return maxOf(away / MAX_MISS_PX, harder / MAX_PRESSURE_MISS)
    }

    companion object {
        const val CAPACITY = 32
        const val MAX_MISS_PX = 0.75f
        const val MAX_PRESSURE_MISS = 0.04f
    }
}
