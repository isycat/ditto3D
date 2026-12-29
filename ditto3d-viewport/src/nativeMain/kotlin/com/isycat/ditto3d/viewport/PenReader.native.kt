package com.isycat.ditto3d.viewport

/**
 * Reads the pen from the system. Compose's native windows know no pens: they get the mouse events that the system makes
 * of a pen's.
 *
 * Called on the main thread, while Compose hands on a pointer event.
 */
internal interface PenReader {
    /** The pen that made the pointer event being handled, or null where a mouse or a finger did. */
    fun reading(): StylusReading?
}

/** The system's pens, or null where they can't be read: a pen then stays a mouse. */
internal expect fun openPenReader(): PenReader?

/**
 * What one pen last reported.
 *
 * The mouse events of a quick tap can arrive after the pen has left the surface again, so a hovering pen keeps the
 * pressure of its last touch.
 */
internal class PenState(var isEraser: Boolean = false) {
    private var pressure = 0f

    fun touched(pressure: Float) {
        this.pressure = pressure.coerceIn(0f, 1f)
    }

    fun reading(): StylusReading = StylusReading(pressure, isStylus = true, isEraser = isEraser)
}
