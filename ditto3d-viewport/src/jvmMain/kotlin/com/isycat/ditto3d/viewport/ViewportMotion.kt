package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.ditto3d.core.Flight
import com.isycat.ditto3d.core.SixAxis
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.flow.collectLatest

/**
 * Six-axis controller input state ported directly from dittoCAD's `Motion.kt`.
 * Updated on a dedicated HID daemon thread; only still/moving transitions touch Compose state.
 */
class MotionInput {
    var device: String? by mutableStateOf(null)
        private set

    var moving: Boolean by mutableStateOf(false)
        private set

    @Volatile
    private var latest: SixAxis = SixAxis.STILL

    fun motion(): SixAxis = latest

    fun report(motion: SixAxis) {
        latest = motion
        val pushed = !motion.still
        if (pushed != moving) moving = pushed
    }

    fun connected(name: String?) {
        device = name
        if (name == null) report(SixAxis.STILL)
    }
}

class Motion(val input: MotionInput, val flight: Flight = Flight())

val LocalMotion = staticCompositionLocalOf<Motion?> { null }

/**
 * Drives smooth per-frame SpaceMouse flight while the cap is pushed and the window is focused.
 * Calls [onFly] with `(motion, dtSeconds, lockedPivot)` — zero work when the cap is at rest.
 */
@Composable
fun FlyEachFrame(
    motion: Motion?,
    findPivot: () -> Vec3,
    onFly: (motion: SixAxis, seconds: Double, pivot: Vec3, flight: Flight) -> Unit,
    onFlightEnd: () -> Unit = {},
) {
    val activeMotion = motion ?: return
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(activeMotion, windowFocused) {
        snapshotFlow { activeMotion.input.moving }.collectLatest { moving ->
            if (!moving) {
                onFlightEnd()
                return@collectLatest
            }
            val appActive = windowFocused ||
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null
            if (!appActive) return@collectLatest
            val pivot = findPivot()
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val seconds = ((now - last) / NANOS_PER_SECOND).coerceAtMost(LONGEST_STEP)
                onFly(activeMotion.input.motion(), seconds, pivot, activeMotion.flight)
                last = now
            }
        }
    }
}

private const val NANOS_PER_SECOND = 1e9
private const val LONGEST_STEP = 0.1
