package com.isycat.ditto3d.viewport

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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

private class GestureTracker(
    private val dragThresholdPx: Float,
    private val onPrimaryClick: (Float, Float, Boolean) -> Unit,
    private val onSecondaryClick: (Float, Float) -> Unit,
) {
    var pressX: Float = 0f
    var pressY: Float = 0f
    var lastX: Float = 0f
    var lastY: Float = 0f
    var pressedButtons: Int = 0
    var dragged: Boolean = false

    fun onEvent(event: PointerEvent, coalescer: PerFrameCoalescer) {
        val change = event.changes.firstOrNull() ?: return
        val pos = change.position
        val mods = event.keyboardModifiers
        val btnMask = buttonMask(event)
        when (event.type) {
            PointerEventType.Press -> handlePress(pos.x, pos.y, btnMask)
            PointerEventType.Move -> handleMove(pos.x, pos.y, btnMask, mods, coalescer)
            PointerEventType.Release -> handleRelease(pos.x, pos.y, btnMask, mods.isShiftPressed)
            PointerEventType.Scroll -> handleScroll(pos.x, pos.y, change.scrollDelta.y, mods, coalescer)
            else -> Unit
        }
    }

    private fun buttonMask(event: PointerEvent): Int = (if (event.buttons.isPrimaryPressed) PointerSteps.PRIMARY else 0) or
        (if (event.buttons.isSecondaryPressed) PointerSteps.SECONDARY else 0) or
        (if (event.buttons.isTertiaryPressed) PointerSteps.MIDDLE else 0)

    private fun handlePress(x: Float, y: Float, btnMask: Int) {
        pressX = x
        pressY = y
        lastX = x
        lastY = y
        pressedButtons = btnMask
        dragged = false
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

    private fun handleRelease(x: Float, y: Float, btnMask: Int, shift: Boolean) {
        if (!dragged) {
            when {
                (pressedButtons and PointerSteps.PRIMARY) != 0 -> onPrimaryClick(x, y, shift)
                (pressedButtons and PointerSteps.SECONDARY) != 0 -> onSecondaryClick(x, y)
            }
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
): Modifier = composed {
    val coalescer = remember { PerFrameCoalescer() }
    val dragThresholdPx = with(LocalDensity.current) { 3.dp.toPx() }

    LaunchedEffect(coalescer, onStep) {
        while (true) {
            withFrameNanos {
                coalescer.flushFrame()?.let(onStep)
            }
        }
    }

    pointerInput(coalescer, dragThresholdPx, onPrimaryClick, onSecondaryClick) {
        val tracker = GestureTracker(dragThresholdPx, onPrimaryClick, onSecondaryClick)
        awaitPointerEventScope {
            while (true) {
                tracker.onEvent(awaitPointerEvent(), coalescer)
            }
        }
    }
}
