package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PenPoint
import kotlin.math.pow

/**
 * Steadies a stroke by letting its point trail behind the pointer.
 *
 * How far it trails depends on time and not on how often the pointer reports or the display refreshes, so the same
 * setting feels the same on any tablet and screen.
 */
internal class StrokeSmoother {
    private var at: PenPoint? = null
    private var pointer: PenPoint? = null
    private var movedAtNanos = 0L

    fun begin(point: PenPoint, nowNanos: Long) {
        at = point
        pointer = point
        movedAtNanos = nowNanos
    }

    /** The stroke's points for a pointer that passed [points] since the last call, at a smoothing of 0 (none) to 1. */
    fun follow(points: List<PenPoint>, smoothing: Float, nowNanos: Long): List<PenPoint> {
        val frames = ((nowNanos - movedAtNanos) / FRAME_NANOS).coerceIn(MIN_FRAMES, MAX_FRAMES)
        movedAtNanos = nowNanos
        val kept = if (smoothing > MIN_SMOOTHING) smoothing.coerceAtMost(1f).pow(frames / points.size) else 0f
        return points.map { target ->
            val from = at ?: target
            val next = PenPoint(target.x + (from.x - target.x) * kept, target.y + (from.y - target.y) * kept, target.pressure)
            pointer = target
            at = next
            next
        }
    }

    /** The last stretch from the stroke's point to the pointer, for when it is lifted; null where it is already there. */
    fun catchUp(): PenPoint? = pointer.takeIf { it != at }.also { at = pointer }

    private companion object {
        const val FRAME_NANOS = 1e9f / 60f
        const val MIN_FRAMES = 0.05f
        const val MAX_FRAMES = 6f
        const val MIN_SMOOTHING = 0.01f
    }
}
