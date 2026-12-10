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

    fun flushFrame(): PointerFrameStep? {
        if (!hasPending) return null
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
    }
}
