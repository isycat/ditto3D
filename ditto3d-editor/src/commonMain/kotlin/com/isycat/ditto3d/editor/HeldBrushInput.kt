package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent

/** What the pointer did with a brush, at the time in nanoseconds when it did. */
internal sealed interface BrushInput {
    class Press(val event: ViewportPressEvent, val paintMode: Boolean, val nanos: Long) : BrushInput
    class Drag(val event: ViewportDragEvent, val paintMode: Boolean, val nanos: Long) : BrushInput
    class Release(val wasDrag: Boolean) : BrushInput
}

/** Strokes that were begun while the kernel was still busy with the one before them. They wait here until it is done. */
internal class HeldBrushInput {
    private val waiting = ArrayDeque<BrushInput>()

    /** Whether the stroke of the button that is down now was dropped, so that the rest of it counts for nothing. */
    private var dropped = false

    val isEmpty: Boolean get() = waiting.isEmpty()

    /** Keeps [input] if it has to wait, which it does behind other input and, for a press, while a stroke is [busy]. */
    fun hold(input: BrushInput, busy: Boolean): Boolean {
        if (input is BrushInput.Press) dropped = false
        if (dropped) {
            if (input is BrushInput.Release) dropped = false
            return true
        }
        val waits = waiting.isNotEmpty() || (busy && input is BrushInput.Press)
        if (waits) waiting.addLast(input)
        return waits
    }

    /** Drops the last stroke that waits, if any does. */
    fun dropLast(): Boolean {
        if (waiting.isEmpty()) return false
        dropped = waiting.last() !is BrushInput.Release
        val press = waiting.indexOfLast { it is BrushInput.Press }.coerceAtLeast(0)
        repeat(waiting.size - press) { waiting.removeLast() }
        return true
    }

    /** The next input in line. A press only comes when no stroke is [busy]. */
    fun next(busy: Boolean): BrushInput? = if (busy && waiting.firstOrNull() is BrushInput.Press) null else waiting.removeFirstOrNull()
}

/** Takes back what the press under way began and ends it, for a second finger that came down. */
internal fun Ditto3dInteractionController.giveUpPress() {
    givenUp = true
    cancelActiveDrag()
    onPrimaryRelease(wasDrag = false)
    doc.sculptCursor = null
}
