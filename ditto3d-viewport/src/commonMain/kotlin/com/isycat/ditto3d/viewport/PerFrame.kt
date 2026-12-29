package com.isycat.ditto3d.viewport

/**
 * Coalesced pointer delta delivered at most once per display frame.
 */
data class PointerFrameStep(
    val x: Float,
    val y: Float,
    val deltaX: Float,
    val deltaY: Float,
    val wheelDeltaY: Float,
    val buttons: Int,
    val shift: Boolean,
    val alt: Boolean,
    val control: Boolean,
    val pressure: Float = 1f,
    val isStylus: Boolean = false,
    val isEraser: Boolean = false,
    /** Where the pointer went on its way here from the last step, where that was not a straight line. */
    val path: List<PenPoint> = emptyList(),
)

/**
 * Pointer-rate-invariant coalescer.
 *
 * Accumulates arbitrary numbers of high-polling-rate move and wheel events (500 Hz, 8 kHz, 40 kHz)
 * and flushes at most one merged [PointerFrameStep] per display frame tick, guaranteeing identical
 * UI work regardless of mouse report rate.
 */
class PerFrameCoalescer {
    private var hasPending = false
    private var lastX = 0f
    private var lastY = 0f
    private var accumDx = 0f
    private var accumDy = 0f
    private var accumWheelY = 0f
    private var buttons = 0
    private var shift = false
    private var alt = false
    private var control = false
    private var pressure = 1f
    private var isStylus = false
    private var isEraser = false
    private val penPath = PenPath()
    private var pathStart: PenPoint? = null

    fun recordMove(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        buttons: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        control: Boolean = false,
        pressure: Float = 1f,
        isStylus: Boolean = false,
        isEraser: Boolean = false,
    ) {
        if (buttons == 0) {
            forgetPath()
        } else {
            if (pathStart == null) pathStart = PenPoint(x - dx, y - dy, pressure)
            penPath.add(PenPoint(x, y, pressure))
        }
        lastX = x
        lastY = y
        accumDx += dx
        accumDy += dy
        this.buttons = buttons
        this.shift = shift
        this.alt = alt
        this.control = control
        this.pressure = pressure
        this.isStylus = isStylus
        this.isEraser = isEraser
        hasPending = true
    }

    fun recordWheel(x: Float, y: Float, wheelDeltaY: Float, shift: Boolean = false, alt: Boolean = false, control: Boolean = false) {
        lastX = x
        lastY = y
        accumWheelY += wheelDeltaY
        this.shift = shift
        this.alt = alt
        this.control = control
        hasPending = true
    }

    /** A place the pointer passed on its way to the move recorded next, of which it is told only afterwards. */
    fun recordPassed(point: PenPoint) {
        if (pathStart == null) pathStart = point
        penPath.add(point)
    }

    /** Ends the path of a drag, so that the next one starts where it is pressed. */
    fun forgetPath() {
        penPath.clear()
        pathStart = null
    }

    fun flushFrame(): PointerFrameStep? {
        if (!hasPending) return null
        val end = PenPoint(lastX, lastY, pressure)
        val path = penPath.take(pathStart ?: end, end)
        if (buttons != 0) pathStart = end
        val step = PointerFrameStep(
            x = lastX,
            y = lastY,
            deltaX = accumDx,
            deltaY = accumDy,
            wheelDeltaY = accumWheelY,
            buttons = buttons,
            shift = shift,
            alt = alt,
            control = control,
            pressure = pressure,
            isStylus = isStylus,
            isEraser = isEraser,
            path = path,
        )
        hasPending = false
        accumDx = 0f
        accumDy = 0f
        accumWheelY = 0f
        return step
    }

    fun reset() {
        hasPending = false
        accumDx = 0f
        accumDy = 0f
        accumWheelY = 0f
        forgetPath()
    }
}
