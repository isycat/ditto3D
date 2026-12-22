package com.isycat.ditto3d.viewport

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.wheelNotches
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.hypot

object PointerSteps {
    const val PRIMARY: Int = 1
    const val SECONDARY: Int = 2
    const val MIDDLE: Int = 4

    /** Set by desktop `PointerPace.install()` so `viewportPointerSteps` avoids adding a second full-frame delay. */
    @Volatile
    var externalPacerInstalled: Boolean = false
}

data class PointerPressInfo(
    val x: Float,
    val y: Float,
    val buttons: Int,
    val shift: Boolean,
    val alt: Boolean,
    val ctrl: Boolean,
    val pressure: Float = 1f,
    val isStylus: Boolean = false,
    val isEraser: Boolean = false,
)

data class PenSample(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val isStylus: Boolean,
    val isEraser: Boolean,
    val pressed: Boolean,
    val secondary: Boolean = false,
)

internal data class StylusReading(val pressure: Float, val isStylus: Boolean, val isEraser: Boolean)

private data class MoveInput(
    val x: Float,
    val y: Float,
    val btnMask: Int,
    val mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers,
    val stylus: StylusReading,
)

private fun PointerEvent.readStylus(change: PointerInputChange?): StylusReading {
    if (change == null) return StylusReading(1f, isStylus = false, isEraser = false)
    browserPen()?.let { return it }
    val isEraser = change.type == PointerType.Eraser
    val isStylus = change.type == PointerType.Stylus || isEraser
    val pressure = if (isStylus) change.pressure.coerceIn(0f, 1f) else 1f
    return StylusReading(pressure, isStylus, isEraser)
}

/**
 * Whether the primary button is held, counting a finger on the screen and a pen's eraser end as one: a touch screen
 * has no buttons, so Compose reports none for it, and an eraser is a button of its own.
 */
private fun PointerEvent.isPrimaryHeld(change: PointerInputChange? = changes.firstOrNull()): Boolean = buttons.isPrimaryPressed ||
    (change != null && change.pressed && (change.type == PointerType.Touch || browserPen()?.isEraser == true))

private class ButtonCallbacks(
    val onPress: (PointerPressInfo) -> Unit,
    val onRelease: (x: Float, y: Float, button: Int, wasDrag: Boolean, shift: Boolean, ctrl: Boolean) -> Unit,
)

private class GestureCallbacks(
    val onPrimaryClick: (Float, Float, Boolean, Boolean) -> Unit,
    val onSecondaryClick: (Float, Float) -> Unit,
    val onPrimaryPress: (PointerPressInfo) -> Unit,
    val onPrimaryRelease: (x: Float, y: Float, wasDrag: Boolean, shift: Boolean) -> Unit,
    val buttons: ButtonCallbacks,
    val onExit: () -> Unit,
)

private class GestureTracker(private val dragThresholdPx: Float, private val callbacks: GestureCallbacks) {
    var pressX: Float = 0f
    var pressY: Float = 0f
    var lastX: Float = 0f
    var lastY: Float = 0f
    var pressedButtons: Int = 0
    var dragged: Boolean = false
    private var pressedPointer: PointerId? = null

    fun onEvent(event: PointerEvent, coalescer: PerFrameCoalescer, scheduleFlush: () -> Unit, flushNow: () -> Unit) {
        val held = event.changes.firstOrNull { it.id == pressedPointer }
        if (held != null && isOtherFinger(event, held)) return
        onChange(event, held ?: event.changes.firstOrNull(), coalescer, scheduleFlush, flushNow)
    }

    /** A finger pressed or lifted beside the [held] one that began the gesture, which leaves the gesture as it is. */
    private fun isOtherFinger(event: PointerEvent, held: PointerInputChange): Boolean {
        val pressesOrLifts = event.type == PointerEventType.Press || event.type == PointerEventType.Release
        return pressesOrLifts && held.type == PointerType.Touch && held.pressed && held.previousPressed
    }

    private fun onChange(
        event: PointerEvent,
        change: PointerInputChange?,
        coalescer: PerFrameCoalescer,
        scheduleFlush: () -> Unit,
        flushNow: () -> Unit,
    ) {
        val pos = change?.position
        val mods = event.keyboardModifiers
        val btnMask = buttonMask(event, change)
        val stylus = event.readStylus(change)
        when (event.type) {
            PointerEventType.Press -> {
                flushNow()
                pressedPointer = change?.id
                if (pos != null) handlePress(pos.x, pos.y, btnMask, mods, stylus)
            }
            PointerEventType.Move, PointerEventType.Enter -> if (pos != null) {
                handleMove(MoveInput(pos.x, pos.y, btnMask, mods, stylus), coalescer)
                if (PointerSteps.externalPacerInstalled) flushNow() else scheduleFlush()
            }
            PointerEventType.Release -> {
                flushNow()
                if (pos != null) handleRelease(pos.x, pos.y, btnMask, mods.isShiftPressed, mods.isCtrlPressed)
                if (btnMask == 0) pressedPointer = null
            }
            PointerEventType.Scroll -> if (pos != null) {
                handleScroll(pos.x, pos.y, event.wheelNotches().y, mods, coalescer)
                if (PointerSteps.externalPacerInstalled) flushNow() else scheduleFlush()
            }
            PointerEventType.Exit -> {
                flushNow()
                callbacks.onExit()
            }
            else -> Unit
        }
    }

    private fun buttonMask(event: PointerEvent, change: PointerInputChange?): Int =
        (if (event.isPrimaryHeld(change)) PointerSteps.PRIMARY else 0) or
            (if (event.buttons.isSecondaryPressed) PointerSteps.SECONDARY else 0) or
            (if (event.buttons.isTertiaryPressed) PointerSteps.MIDDLE else 0)

    private fun handlePress(
        x: Float,
        y: Float,
        btnMask: Int,
        mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers,
        stylus: StylusReading,
    ) {
        pressX = x
        pressY = y
        lastX = x
        lastY = y
        pressedButtons = btnMask
        dragged = false
        val info = PointerPressInfo(
            x = x,
            y = y,
            buttons = btnMask,
            shift = mods.isShiftPressed,
            alt = mods.isAltPressed,
            ctrl = mods.isCtrlPressed,
            pressure = stylus.pressure,
            isStylus = stylus.isStylus,
            isEraser = stylus.isEraser,
        )
        callbacks.buttons.onPress(info)
        if ((btnMask and PointerSteps.PRIMARY) != 0) {
            callbacks.onPrimaryPress(info)
        }
    }

    private fun handleMove(input: MoveInput, coalescer: PerFrameCoalescer) {
        val dx = input.x - lastX
        val dy = input.y - lastY
        lastX = input.x
        lastY = input.y
        if (pressedButtons != 0 && !dragged && hypot(input.x - pressX, input.y - pressY) >= dragThresholdPx) {
            dragged = true
        }
        if (dragged || input.btnMask == 0) {
            coalescer.recordMove(
                x = input.x,
                y = input.y,
                dx = dx,
                dy = dy,
                buttons = input.btnMask,
                shift = input.mods.isShiftPressed,
                alt = input.mods.isAltPressed,
                control = input.mods.isCtrlPressed,
                pressure = input.stylus.pressure,
                isStylus = input.stylus.isStylus,
                isEraser = input.stylus.isEraser,
            )
        }
    }

    private fun handleRelease(x: Float, y: Float, btnMask: Int, shift: Boolean, ctrl: Boolean) {
        val releasedButtons = pressedButtons
        val wasPrimary = (releasedButtons and PointerSteps.PRIMARY) != 0
        val wasSecondary = (releasedButtons and PointerSteps.SECONDARY) != 0
        val wasDrag = dragged
        callbacks.buttons.onRelease(x, y, releasedButtons, wasDrag, shift, ctrl)
        if (wasPrimary) {
            callbacks.onPrimaryRelease(x, y, wasDrag, shift)
            if (!wasDrag) callbacks.onPrimaryClick(x, y, shift, ctrl)
        } else if (wasSecondary && !wasDrag) {
            callbacks.onSecondaryClick(x, y)
        }
        pressedButtons = btnMask
        dragged = false
    }

    private fun handleScroll(
        x: Float,
        y: Float,
        scrollY: Float,
        mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers,
        coalescer: PerFrameCoalescer,
    ) {
        if (scrollY != 0f) {
            coalescer.recordWheel(x, y, scrollY, mods.isShiftPressed, mods.isAltPressed, mods.isCtrlPressed)
        }
    }
}

/**
 * Single pointer input gateway for ditto3D.
 *
 * All high-frequency move and wheel events are coalesced by [PerFrameCoalescer] and delivered at most
 * once per display frame (`withFrameNanos`), keeping UI work strictly invariant to mouse polling rate.
 */
fun Modifier.viewportPointerSteps(
    onStep: (PointerFrameStep) -> Unit,
    onPrimaryClick: (x: Float, y: Float, shift: Boolean, ctrl: Boolean) -> Unit,
    onSecondaryClick: (x: Float, y: Float) -> Unit = { _, _ -> },
    onPrimaryPress: (PointerPressInfo) -> Unit = {},
    onPrimaryRelease: (x: Float, y: Float, wasDrag: Boolean, shift: Boolean) -> Unit = { _, _, _, _ -> },
    onButtonPress: (PointerPressInfo) -> Unit = {},
    onButtonRelease: (x: Float, y: Float, button: Int, wasDrag: Boolean, shift: Boolean, ctrl: Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    onExit: () -> Unit = {},
): Modifier = composed {
    val coalescer = remember { PerFrameCoalescer() }
    val pendingSignal = remember { Channel<Unit>(Channel.CONFLATED) }
    val dragThresholdPx = with(LocalDensity.current) { 3.dp.toPx() }
    val currentStep by rememberUpdatedState(onStep)
    val currentClick by rememberUpdatedState(onPrimaryClick)
    val currentSecondary by rememberUpdatedState(onSecondaryClick)
    val currentPress by rememberUpdatedState(onPrimaryPress)
    val currentRelease by rememberUpdatedState(onPrimaryRelease)
    val currentBtnPress by rememberUpdatedState(onButtonPress)
    val currentBtnRelease by rememberUpdatedState(onButtonRelease)
    val currentExit by rememberUpdatedState(onExit)

    LaunchedEffect(coalescer) {
        while (true) {
            pendingSignal.receive()
            withFrameNanos {
                coalescer.flushFrame()?.let(currentStep)
            }
        }
    }

    pointerInput(coalescer, dragThresholdPx) {
        val tracker = GestureTracker(
            dragThresholdPx = dragThresholdPx,
            callbacks = GestureCallbacks(
                onPrimaryClick = { x, y, shift, ctrl -> currentClick(x, y, shift, ctrl) },
                onSecondaryClick = { x, y -> currentSecondary(x, y) },
                onPrimaryPress = { info -> currentPress(info) },
                onPrimaryRelease = { x, y, wasDrag, shift -> currentRelease(x, y, wasDrag, shift) },
                buttons = ButtonCallbacks(
                    onPress = { info -> currentBtnPress(info) },
                    onRelease = { x, y, btn, wasDrag, shift, ctrl -> currentBtnRelease(x, y, btn, wasDrag, shift, ctrl) },
                ),
                onExit = { currentExit() },
            ),
        )
        awaitPointerEventScope {
            while (true) {
                tracker.onEvent(
                    event = awaitPointerEvent(),
                    coalescer = coalescer,
                    scheduleFlush = { pendingSignal.trySend(Unit) },
                    flushNow = { coalescer.flushFrame()?.let(currentStep) },
                )
            }
        }
    }
}

/**
 * Gateway modifier for interactive 2D canvases (Pen & Tablet curve editor, live stylus test pad,
 * and HSV color picker) so all pointer input stays inside `PointerSteps.kt` (`PointerInputRuleTest`).
 */
fun Modifier.canvasPointerDrag(
    onPress: (PenSample) -> Unit = {},
    onDrag: (PenSample) -> Unit = {},
    onRelease: () -> Unit = {},
    onHover: ((Float, Float) -> Unit)? = null,
    onWheel: ((x: Float, y: Float, notches: Float) -> Unit)? = null,
): Modifier = composed {
    val curPress by rememberUpdatedState(onPress)
    val curDrag by rememberUpdatedState(onDrag)
    val curRelease by rememberUpdatedState(onRelease)
    val curHover by rememberUpdatedState(onHover)
    val curWheel by rememberUpdatedState(onWheel)
    pointerInput(Unit) {
        var active = false
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull() ?: continue
                val st = ev.readStylus(ch)
                val sec = ev.buttons.isSecondaryPressed
                val sample = PenSample(ch.position.x, ch.position.y, st.pressure, st.isStylus, st.isEraser, active, sec)
                when (ev.type) {
                    PointerEventType.Press -> {
                        ch.consume()
                        active = true
                        curPress(sample.copy(pressed = true))
                    }
                    PointerEventType.Move -> when {
                        active && !ch.pressed -> {
                            active = false
                            curRelease()
                        }
                        active -> {
                            ch.consume()
                            curDrag(sample.copy(pressed = true))
                        }
                        else -> curHover?.invoke(ch.position.x, ch.position.y)
                    }
                    PointerEventType.Release -> if (active) {
                        ch.consume()
                        active = false
                        curRelease()
                    }
                    PointerEventType.Scroll -> {
                        val wheelHandler = curWheel
                        if (wheelHandler != null) {
                            val notches = ev.wheelNotches().y
                            if (notches != 0f) {
                                ch.consume()
                                wheelHandler(ch.position.x, ch.position.y, notches)
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

/**
 * Single secondary-click (right-click) modifier routed through the pointer input gateway so UI rows
 * (such as Scene Hierarchy and Material Layers) can open context menus without touching `pointerInput`
 * outside this file.
 */
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier = composed {
    val currentClick by rememberUpdatedState(onClick)
    pointerInput(Unit) {
        var secondaryDown = false
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                when (ev.type) {
                    PointerEventType.Press -> if (ev.buttons.isSecondaryPressed) secondaryDown = true
                    PointerEventType.Release -> {
                        if (secondaryDown && !ev.buttons.isSecondaryPressed) {
                            secondaryDown = false
                            currentClick()
                        }
                    }
                    PointerEventType.Exit -> secondaryDown = false
                    else -> Unit
                }
            }
        }
    }
}

/**
 * Hold-or-right-click gateway for dittoCAD-style action-bar hold-menu buttons:
 * right-click or holding past `longPressTimeoutMillis` opens the menu and suppresses the release click.
 */
fun Modifier.holdOrSecondaryOpens(onOpen: () -> Unit): Modifier = composed {
    val currentOpen by rememberUpdatedState(onOpen)
    pointerInput(Unit) {
        val holdMs = viewConfiguration.longPressTimeoutMillis
        awaitPointerEventScope {
            while (true) {
                val press = awaitPointerEvent(PointerEventPass.Initial)
                if (press.type == PointerEventType.Press) {
                    handleHoldMenuPress(press, holdMs) { currentOpen() }
                }
            }
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.handleHoldMenuPress(
    press: PointerEvent,
    holdMs: Long,
    onOpen: () -> Unit,
) {
    if (press.buttons.isSecondaryPressed) {
        press.changes.forEach { it.consume() }
        onOpen()
        return
    }
    if (!press.isPrimaryHeld()) return
    val releasedEarly = withTimeoutOrNull(holdMs) { awaitReleaseOrExit(consume = false) }
    if (releasedEarly == null) {
        onOpen()
        awaitReleaseOrExit(consume = true)
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitReleaseOrExit(consume: Boolean): Boolean {
    var ev = awaitPointerEvent(PointerEventPass.Initial)
    while (ev.type != PointerEventType.Release && ev.type != PointerEventType.Exit) {
        ev = awaitPointerEvent(PointerEventPass.Initial)
    }
    if (consume) ev.changes.forEach { it.consume() }
    return true
}

/**
 * Non-focusable single-tap gateway for action-bar hold-menu corner triangles, avoiding Compose
 * `clickable`'s hover/focus box artifacts while keeping all pointer input inside `PointerSteps.kt`.
 */
fun Modifier.tapOpens(onOpen: () -> Unit): Modifier = composed {
    val currentOpen by rememberUpdatedState(onOpen)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val press = awaitPointerEvent(PointerEventPass.Initial)
                if (press.type == PointerEventType.Press && press.isPrimaryHeld()) {
                    press.changes.forEach { it.consume() }
                    awaitReleaseOrExit(consume = true)
                    currentOpen()
                }
            }
        }
    }
}

/**
 * Pen-friendly left-click vertical drag scrolling for scrollable panels, which a finger already scrolls through
 * Compose (kept inside `PointerSteps.kt` per `PointerInputRuleTest`): activates only once vertical travel exceeds touch
 * slop and dominates horizontal motion, so taps, dropdowns, and horizontal sliders stay untouched.
 */
fun Modifier.verticalDragScroll(state: ScrollableState): Modifier = composed {
    val currentState by rememberUpdatedState(state)
    val slopPx = with(LocalDensity.current) { DRAG_SCROLL_SLOP_DP.dp.toPx() }
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val press = awaitPointerEvent(PointerEventPass.Main)
                if (press.type == PointerEventType.Press && press.buttons.isPrimaryPressed) {
                    val ch = press.changes.firstOrNull()
                    if (ch != null && !ch.isConsumed) {
                        trackVerticalDragScroll(ch.position.x, ch.position.y, slopPx) { delta ->
                            currentState.dispatchRawDelta(delta)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.trackVerticalDragScroll(
    startX: Float,
    startY: Float,
    slopPx: Float,
    scrollBy: (Float) -> Unit,
) {
    var lastY = startY
    var scrolling = false
    var tracking = true
    while (tracking) {
        val ev = awaitPointerEvent(PointerEventPass.Main)
        val ch = ev.changes.firstOrNull()
        val ended = ch == null || ev.type == PointerEventType.Release || ev.type == PointerEventType.Exit || !ev.buttons.isPrimaryPressed
        if (ended) {
            if (scrolling) ch?.consume()
            tracking = false
        } else if (ev.type == PointerEventType.Move) {
            val dx = abs(ch.position.x - startX)
            val dy = abs(ch.position.y - startY)
            when {
                scrolling -> {
                    scrollBy(lastY - ch.position.y)
                    lastY = ch.position.y
                    ch.consume()
                }
                ch.isConsumed || (dx > slopPx && dx > dy) -> tracking = false
                dy > slopPx -> {
                    scrolling = true
                    scrollBy(startY - ch.position.y)
                    lastY = ch.position.y
                    ch.consume()
                }
            }
        }
    }
}

private const val DRAG_SCROLL_SLOP_DP = 6f

/**
 * Global non-consuming press observer (`PointerEventPass.Initial`) kept inside `PointerSteps.kt`
 * per `PointerInputRuleTest`: notifies on every mouse/pen press with its local (root) coordinates
 * so focus can be cleared immediately whenever the user clicks outside an active text input.
 */
fun Modifier.onInitialPress(onPress: (x: Float, y: Float) -> Unit): Modifier = composed {
    val currentPress by rememberUpdatedState(onPress)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                if (ev.type == PointerEventType.Press) {
                    val pos = ev.changes.firstOrNull()?.position
                    if (pos != null) currentPress(pos.x, pos.y)
                }
            }
        }
    }
}

/**
 * Intercepts mouse Back / Forward side buttons anywhere in the workspace (`PointerEventPass.Initial`,
 * matching dittoCAD's `stepOnSideButtons`) and consumes the press so nothing underneath reacts.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.onNavigationSideButtons(onBack: () -> Unit, onForward: () -> Unit): Modifier = composed {
    val currentBack by rememberUpdatedState(onBack)
    val currentForward by rememberUpdatedState(onForward)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                if (ev.type == PointerEventType.Press) {
                    when (ev.button) {
                        PointerButton.Back -> {
                            currentBack()
                            ev.changes.forEach { it.consume() }
                        }
                        PointerButton.Forward -> {
                            currentForward()
                            ev.changes.forEach { it.consume() }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

/**
 * Primary click handler delivering live `Shift` and `Ctrl` keyboard modifiers (kept inside
 * `PointerSteps.kt` per `PointerInputRuleTest`) for Hierarchy Shift-chain and Ctrl-toggle multi-select.
 */
fun Modifier.onModifiedPrimaryClick(onClick: (shift: Boolean, ctrl: Boolean) -> Unit): Modifier = composed {
    val currentClick by rememberUpdatedState(onClick)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                if (ev.type == PointerEventType.Press && ev.isPrimaryHeld()) {
                    val ch = ev.changes.firstOrNull()
                    if (ch != null && !ch.isConsumed) {
                        val mods = ev.keyboardModifiers
                        currentClick(mods.isShiftPressed, mods.isCtrlPressed)
                    }
                }
            }
        }
    }
}
