package com.isycat.ditto3d.viewport

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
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
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoMotion
import com.isycat.compose.ditto.Pinch
import com.isycat.compose.ditto.pinches
import kotlinx.coroutines.channels.Channel
import toolkit.ui.wheelNotches
import kotlin.math.abs
import kotlin.math.hypot

object PointerSteps {
    const val PRIMARY: Int = 1
    const val SECONDARY: Int = 2
    const val MIDDLE: Int = 4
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

/** What two fingers did in a frame: the view goes along by [moved], then becomes [zoom] times as large about [at], in its pixels. */
data class PinchStep(val at: Offset, val moved: Offset, val zoom: Float)

/** Joins the pinches of a frame. Each keeps what lies between the fingers there, so all of them together are one pinch too. */
private class PinchCoalescer {
    private var waiting: PinchStep? = null

    fun record(pinch: Pinch) {
        val before = waiting
        waiting = PinchStep(pinch.at, (before?.moved ?: Offset.Zero) + pinch.moved, (before?.zoom ?: 1f) * pinch.zoom)
    }

    fun flushFrame(): PinchStep? = waiting.also { waiting = null }
}

private data class MoveInput(
    val x: Float,
    val y: Float,
    val btnMask: Int,
    val mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers,
    val stylus: StylusReading,
    val passed: List<PenPoint>,
)

private fun PointerEvent.readStylus(change: PointerInputChange?): StylusReading {
    if (change == null) return StylusReading(1f, isStylus = false, isEraser = false)
    systemPen()?.let { return it }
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
    (change != null && change.pressed && (change.type == PointerType.Touch || systemPen()?.isEraser == true))

private class ButtonCallbacks(
    val hold: HoldCallbacks,
    val onPress: (PointerPressInfo) -> Unit,
    val onRelease: (x: Float, y: Float, button: Int, wasDrag: Boolean, shift: Boolean, ctrl: Boolean) -> Unit,
    val onGiveUp: () -> Unit,
)

private class GestureCallbacks(
    val onPrimaryClick: (Float, Float, Boolean, Boolean) -> Unit,
    val onSecondaryClick: (Float, Float) -> Unit,
    val onPrimaryPress: (PointerPressInfo) -> Unit,
    val onPrimaryRelease: (x: Float, y: Float, wasDrag: Boolean, shift: Boolean) -> Unit,
    val buttons: ButtonCallbacks,
    val onExit: () -> Unit,
)

private class HoldCallbacks(val onBegin: (Offset) -> Unit, val onEnd: (goesOn: Boolean) -> Unit)

private class GestureTracker(private val dragThresholdPx: Float, private val callbacks: GestureCallbacks) {
    var pressX: Float = 0f
    var pressY: Float = 0f
    var lastX: Float = 0f
    var lastY: Float = 0f
    var pressedButtons: Int = 0
    var dragged: Boolean = false
    private var pressedPointer: PointerId? = null

    /** When the press that may become a held one began, and when it was last heard of, while it is neither held yet nor over. */
    private var waitsSince: Long? = null
    private var heardAt: Long = 0
    private var held: Boolean = false

    /** From the second finger's press until the last one is lifted, when the fingers move the view and nothing else. */
    private var pinching: Boolean = false

    /** How long the press has to stay still from now on to be a held one, or null where it can't become one. */
    fun untilHeld(): Long? = waitsSince?.let { (DittoMotion.HOLD - (heardAt - it)).coerceAtLeast(1) }

    fun hold() {
        waitsSince = null
        held = true
        callbacks.buttons.hold.onBegin(Offset(pressX, pressY))
    }

    private fun endHold(goesOn: Boolean) {
        waitsSince = null
        if (!held) return
        held = false
        callbacks.buttons.hold.onEnd(goesOn)
    }

    /** A second finger came down: what the first one began is given up, without a click. */
    fun beginPinch(coalescer: PerFrameCoalescer, flushNow: () -> Unit) {
        flushNow()
        endHold(goesOn = true)
        pinching = true
        if (pressedButtons != 0) callbacks.buttons.onGiveUp()
        pressedButtons = 0
        dragged = false
        pressedPointer = null
        coalescer.forgetPath()
    }

    fun onEvent(event: PointerEvent, coalescer: PerFrameCoalescer, scheduleFlush: () -> Unit, flushNow: () -> Unit) {
        if (pinching) {
            pinching = event.changes.any { it.pressed }
            return
        }
        val pressed = event.changes.firstOrNull { it.id == pressedPointer }
        if (event.changes.count { it.pressed } > 1) endHold(goesOn = true)
        if (pressed != null && isBesideFinger(event, pressed)) return
        onChange(event, pressed ?: event.changes.firstOrNull(), coalescer, scheduleFlush, flushNow)
    }

    /** A pen pressed or lifted beside the [held] finger that began the gesture, which leaves the gesture as it is. */
    private fun isBesideFinger(event: PointerEvent, held: PointerInputChange): Boolean {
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
        heardAt = change?.uptimeMillis ?: heardAt
        when (event.type) {
            PointerEventType.Press -> {
                flushNow()
                endHold(goesOn = true)
                pressedPointer = change?.id
                if (btnMask == PointerSteps.PRIMARY && !mods.isAltPressed) waitsSince = heardAt
                if (pos != null) handlePress(pos.x, pos.y, btnMask, mods, stylus)
            }
            PointerEventType.Move, PointerEventType.Enter -> if (pos != null) {
                handleMove(MoveInput(pos.x, pos.y, btnMask, mods, stylus, event.passedPoints(pos)), coalescer)
                scheduleFlush()
            }
            PointerEventType.Release -> {
                flushNow()
                if (pos != null) handleRelease(pos.x, pos.y, btnMask, mods.isShiftPressed, mods.isCtrlPressed)
                endHold(goesOn = btnMask != 0)
                if (btnMask == 0) {
                    pressedPointer = null
                    coalescer.forgetPath()
                }
            }
            // A pinch on a touchpad scrolls too, and is consumed.
            PointerEventType.Scroll -> if (pos != null && !change.isConsumed) {
                endHold(goesOn = true)
                handleScroll(pos.x, pos.y, event.wheelNotches().y, mods, coalescer)
                scheduleFlush()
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
            endHold(goesOn = true)
        }
        if (dragged || input.btnMask == 0) {
            if (input.btnMask != 0) input.passed.forEach(coalescer::recordPassed)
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
 *
 * Two fingers move and zoom the view, by [onPinch]. When the second one comes down, [onGiveUp] takes back what the first
 * one's press and drag did, for which neither a release nor a click comes any more. [onPinchStart] and [onPinchEnd] frame what
 * fingers do. A pinch on a touchpad has neither.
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
    onHold: (Offset) -> Unit = {},
    onHoldEnd: (goesOn: Boolean) -> Unit = {},
    onGiveUp: () -> Unit = {},
    onPinchStart: () -> Unit = {},
    onPinch: (PinchStep) -> Unit = {},
    onPinchEnd: () -> Unit = {},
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
    val currentHold by rememberUpdatedState(onHold)
    val currentHoldEnd by rememberUpdatedState(onHoldEnd)
    val currentGiveUp by rememberUpdatedState(onGiveUp)

    LaunchedEffect(coalescer) {
        while (true) {
            pendingSignal.receive()
            withFrameNanos {
                coalescer.flushFrame()?.let(currentStep)
            }
        }
    }

    val tracker = remember(dragThresholdPx) {
        GestureTracker(
            dragThresholdPx = dragThresholdPx,
            callbacks = GestureCallbacks(
                onPrimaryClick = { x, y, shift, ctrl -> currentClick(x, y, shift, ctrl) },
                onSecondaryClick = { x, y -> currentSecondary(x, y) },
                onPrimaryPress = { info -> currentPress(info) },
                onPrimaryRelease = { x, y, wasDrag, shift -> currentRelease(x, y, wasDrag, shift) },
                buttons = ButtonCallbacks(
                    hold = HoldCallbacks({ currentHold(it) }, { currentHoldEnd(it) }),
                    onPress = { info -> currentBtnPress(info) },
                    onRelease = { x, y, btn, wasDrag, shift, ctrl -> currentBtnRelease(x, y, btn, wasDrag, shift, ctrl) },
                    onGiveUp = { currentGiveUp() },
                ),
                onExit = { currentExit() },
            ),
        )
    }
    val flushNow: () -> Unit = { coalescer.flushFrame()?.let(currentStep) }

    val begins = {
        tracker.beginPinch(coalescer, flushNow)
        onPinchStart()
    }
    pinchSteps(begins, onPinch, onPinchEnd).pointerInput(coalescer, tracker) {
        awaitPointerEventScope {
            while (true) {
                val event = nextEvent(tracker) ?: continue
                tracker.onEvent(event, coalescer, scheduleFlush = { pendingSignal.trySend(Unit) }, flushNow = flushNow)
            }
        }
    }
}

/** What comes next, or null where nothing did for so long that the press is a held one now. */
private suspend fun AwaitPointerEventScope.nextEvent(tracker: GestureTracker): PointerEvent? {
    val wait = tracker.untilHeld() ?: return awaitPointerEvent()
    return withTimeoutOrNull(wait) { awaitPointerEvent() }.also { if (it == null) tracker.hold() }
}

/** The pinches over a view, one for each frame at most. */
@Composable
private fun Modifier.pinchSteps(onStart: () -> Unit, onStep: (PinchStep) -> Unit, onEnd: () -> Unit): Modifier {
    val coalescer = remember { PinchCoalescer() }
    val pending = remember { Channel<Unit>(Channel.CONFLATED) }
    val currentStep by rememberUpdatedState(onStep)
    LaunchedEffect(coalescer) {
        while (true) {
            pending.receive()
            withFrameNanos { coalescer.flushFrame()?.let(currentStep) }
        }
    }
    return pinches(
        onStart = onStart,
        onEnd = {
            coalescer.flushFrame()?.let(currentStep)
            onEnd()
        },
        onPinch = { pinch ->
            coalescer.record(pinch)
            pending.trySend(Unit)
        },
    )
}

/**
 * Keeps the pointer on a surface that floats over the viewport, its blank space included: Compose gives an event to what
 * lies beneath unless something on top takes pointer input.
 */
fun Modifier.keepsPointer(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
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
 * Scrolls the area around this by dragging up or down with the left button or a pen, which has no wheel. A finger
 * already does. What lies inside comes first: a slider that drags sideways, or a row that is carried elsewhere.
 */
fun Modifier.dragsScroll(): Modifier = composed {
    val dispatcher = remember { NestedScrollDispatcher() }
    val slop = with(LocalDensity.current) { DRAG_SCROLL_SLOP.toPx() }
    nestedScroll(NoScrollOfItsOwn, dispatcher).pointerInput(slop) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type == PointerType.Touch || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            var last = down.position
            var change = awaitDragUpOrDown(down, slop)
            while (change != null) {
                val by = Offset(0f, change.position.y - last.y)
                val scrolled = dispatcher.dispatchPostScroll(Offset.Zero, by, NestedScrollSource.UserInput)
                // What scrolled away under the pointer took this area along with it.
                last = change.position - scrolled
                change.consume()
                change = awaitHeld(down.id)
            }
        }
    }
}

/** Where a press has gone further than [slop], or null if it ended first, went sideways or belongs to something inside. */
private suspend fun AwaitPointerEventScope.awaitDragUpOrDown(down: PointerInputChange, slop: Float): PointerInputChange? {
    var change: PointerInputChange
    do change = awaitHeld(down.id) ?: return null while ((change.position - down.position).getDistance() <= slop)
    val gone = change.position - down.position
    return change.takeIf { abs(gone.y) > abs(gone.x) }
}

private suspend fun AwaitPointerEventScope.awaitHeld(id: PointerId): PointerInputChange? =
    awaitPointerEvent().changes.firstOrNull { it.id == id && it.pressed && !it.isConsumed }

private object NoScrollOfItsOwn : NestedScrollConnection

/** Further than the 8 after which a row of a list is carried, which so has the first word. */
private val DRAG_SCROLL_SLOP = 10.dp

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

/** Lets what lies under a floating surface have the pointer too, which it keeps otherwise. */
fun Modifier.pointerGoesThrough(): Modifier = this then PointerGoesThrough

private data object PointerGoesThrough : ModifierNodeElement<PointerGoesThrough.Node>() {
    override fun create() = Node()
    override fun update(node: Node) = Unit

    class Node :
        Modifier.Node(),
        PointerInputModifierNode {
        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit
        override fun onCancelPointerInput() = Unit
        override fun sharePointerInputWithSiblings() = true
    }
}
