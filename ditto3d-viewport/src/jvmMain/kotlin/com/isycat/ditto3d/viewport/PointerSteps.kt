package com.isycat.ditto3d.viewport

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

object PointerSteps {
    const val PRIMARY: Int = 1
    const val SECONDARY: Int = 2
    const val MIDDLE: Int = 4
}

data class PointerPressInfo(val x: Float, val y: Float, val buttons: Int, val shift: Boolean, val alt: Boolean, val ctrl: Boolean)

private class ButtonCallbacks(
    val onPress: (PointerPressInfo) -> Unit,
    val onRelease: (x: Float, y: Float, button: Int, wasDrag: Boolean, shift: Boolean, ctrl: Boolean) -> Unit,
)

private class GestureCallbacks(
    val onPrimaryClick: (Float, Float, Boolean) -> Unit,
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

    fun onEvent(event: PointerEvent, coalescer: PerFrameCoalescer, flushNow: () -> Unit) {
        val change = event.changes.firstOrNull()
        val pos = change?.position
        val mods = event.keyboardModifiers
        val btnMask = buttonMask(event)
        when (event.type) {
            PointerEventType.Press -> {
                flushNow()
                if (pos != null) handlePress(pos.x, pos.y, btnMask, mods)
            }
            PointerEventType.Move, PointerEventType.Enter -> if (pos != null) handleMove(pos.x, pos.y, btnMask, mods, coalescer)
            PointerEventType.Release -> {
                flushNow()
                if (pos != null) handleRelease(pos.x, pos.y, btnMask, mods.isShiftPressed, mods.isCtrlPressed)
            }
            PointerEventType.Scroll -> if (pos != null) handleScroll(pos.x, pos.y, change.scrollDelta.y, mods, coalescer)
            PointerEventType.Exit -> {
                flushNow()
                callbacks.onExit()
            }
            else -> Unit
        }
    }

    private fun buttonMask(event: PointerEvent): Int = (if (event.buttons.isPrimaryPressed) PointerSteps.PRIMARY else 0) or
        (if (event.buttons.isSecondaryPressed) PointerSteps.SECONDARY else 0) or
        (if (event.buttons.isTertiaryPressed) PointerSteps.MIDDLE else 0)

    private fun handlePress(x: Float, y: Float, btnMask: Int, mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers) {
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
        )
        callbacks.buttons.onPress(info)
        if ((btnMask and PointerSteps.PRIMARY) != 0) {
            callbacks.onPrimaryPress(info)
        }
    }

    private fun handleMove(
        x: Float,
        y: Float,
        btnMask: Int,
        mods: androidx.compose.ui.input.pointer.PointerKeyboardModifiers,
        coalescer: PerFrameCoalescer,
    ) {
        val dx = x - lastX
        val dy = y - lastY
        lastX = x
        lastY = y
        if (pressedButtons != 0 && !dragged && hypot(x - pressX, y - pressY) >= dragThresholdPx) {
            dragged = true
        }
        if (dragged || btnMask == 0) {
            coalescer.recordMove(x, y, dx, dy, btnMask, mods.isShiftPressed, mods.isAltPressed, mods.isCtrlPressed)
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
            if (!wasDrag) callbacks.onPrimaryClick(x, y, shift)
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
    onPrimaryClick: (x: Float, y: Float, shift: Boolean) -> Unit,
    onSecondaryClick: (x: Float, y: Float) -> Unit = { _, _ -> },
    onPrimaryPress: (PointerPressInfo) -> Unit = {},
    onPrimaryRelease: (x: Float, y: Float, wasDrag: Boolean, shift: Boolean) -> Unit = { _, _, _, _ -> },
    onButtonPress: (PointerPressInfo) -> Unit = {},
    onButtonRelease: (x: Float, y: Float, button: Int, wasDrag: Boolean, shift: Boolean, ctrl: Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    onExit: () -> Unit = {},
): Modifier = composed {
    val coalescer = remember { PerFrameCoalescer() }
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
            withFrameNanos {
                coalescer.flushFrame()?.let(currentStep)
            }
        }
    }

    pointerInput(coalescer, dragThresholdPx) {
        val tracker = GestureTracker(
            dragThresholdPx = dragThresholdPx,
            callbacks = GestureCallbacks(
                onPrimaryClick = { x, y, shift -> currentClick(x, y, shift) },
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
                tracker.onEvent(awaitPointerEvent(), coalescer) {
                    coalescer.flushFrame()?.let(currentStep)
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
