package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.ditto3d.core.Flight
import com.isycat.ditto3d.core.SixAxis
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.flow.collectLatest
import kotlin.concurrent.Volatile
import kotlin.math.exp

/**
 * Six-axis controller input state ported directly from dittoCAD's `Motion.kt`.
 * Updated on a dedicated thread ([MotionReader]); only still/moving transitions touch Compose state.
 */
class MotionInput {
    var device: String? by mutableStateOf(null)
        private set

    var moving: Boolean by mutableStateOf(false)
        private set

    @Volatile
    private var latest: SixAxis = SixAxis.STILL

    @Volatile
    private var lastMovingNanos: Long = 0L

    @Volatile
    private var lastReportNanos: Long = 0L

    fun motion(nowNanos: Long = motionTimeNanos()): SixAxis {
        val current = latest
        if (!current.still && lastReportNanos != 0L && nowNanos - lastReportNanos > STALE_MOTION_NANOS) {
            return SixAxis.STILL
        }
        return current
    }

    fun clearIfStale(nowNanos: Long = motionTimeNanos()): Boolean {
        if (!moving) return false
        if (lastReportNanos != 0L && nowNanos - lastReportNanos > STALE_MOTION_NANOS) {
            latest = SixAxis.STILL
            moving = false
            return true
        }
        return false
    }

    // True while the cap is pushed or within a brief tail window so trailing 3DxWare synthetic
    // wheel notches (which 3DxWare emits on zoom/pitch for apps without a profile) are ignored.
    val recentlyFlying: Boolean
        get() = (moving && !motion().still) ||
            (lastMovingNanos != 0L && motionTimeNanos() - lastMovingNanos < WHEEL_SUPPRESS_NANOS)

    fun report(motion: SixAxis, nowNanos: Long = motionTimeNanos()) {
        latest = motion
        lastReportNanos = nowNanos
        val pushed = !motion.still
        if (pushed) lastMovingNanos = nowNanos
        if (pushed != moving) moving = pushed
    }

    fun connected(name: String?) {
        device = name
        if (name == null) report(SixAxis.STILL)
    }
}

class Motion(val input: MotionInput, val flight: Flight = Flight())

/** The controller of the program that runs the editor, set before its window opens; none where it reads no such device. */
object HostMotion {
    var motion: Motion? = null
}

val LocalMotion = staticCompositionLocalOf<Motion?> { HostMotion.motion }

/**
 * Drives smooth per-frame SpaceMouse flight while the cap is pushed and the window is active.
 * Calls [onFly] with `(motion, dtSeconds, lockedPivot)` — zero work when the cap is at rest,
 * and never triggers async re-aiming on zero-crossings (matching dittoCAD's `Motion.kt` 1:1).
 */
@Composable
fun FlyEachFrame(motion: Motion?, findPivot: () -> Vec3, onFly: (motion: SixAxis, seconds: Double, pivot: Vec3, flight: Flight) -> Unit) {
    val activeMotion = motion ?: return
    val currentPivot by rememberUpdatedState(findPivot)
    val currentFly by rememberUpdatedState(onFly)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(activeMotion, windowFocused) {
        snapshotFlow { activeMotion.input.moving }.collectLatest { moving ->
            if (!moving) return@collectLatest
            val appActive = windowFocused ||
                platformWindowFocused()
            if (!appActive) return@collectLatest
            val pivot = currentPivot()
            var last = withFrameNanos { it }
            var smooth = SixAxis.STILL
            while (true) {
                val now = withFrameNanos { it }
                if (activeMotion.input.clearIfStale()) break
                val raw = activeMotion.input.motion()
                val seconds = ((now - last) / NANOS_PER_SECOND).coerceIn(0.0, LONGEST_STEP)
                last = now
                if (raw.still) {
                    smooth = SixAxis.STILL
                    continue
                }
                val blend = 1.0 - exp(-seconds / MOTION_SMOOTH_TAU_SEC)
                smooth = if (smooth.still) {
                    raw
                } else {
                    SixAxis(
                        tx = smooth.tx + (raw.tx - smooth.tx) * blend,
                        ty = smooth.ty + (raw.ty - smooth.ty) * blend,
                        tz = smooth.tz + (raw.tz - smooth.tz) * blend,
                        rx = smooth.rx + (raw.rx - smooth.rx) * blend,
                        ry = smooth.ry + (raw.ry - smooth.ry) * blend,
                        rz = smooth.rz + (raw.rz - smooth.rz) * blend,
                    )
                }
                if (seconds > 0.0) {
                    currentFly(smooth, seconds, pivot, activeMotion.flight)
                }
            }
        }
    }
}

private const val NANOS_PER_SECOND = 1e9
private const val LONGEST_STEP = 0.033
private const val MOTION_SMOOTH_TAU_SEC = 0.016
private const val STALE_MOTION_NANOS = 200_000_000L
private const val WHEEL_SUPPRESS_NANOS = 260_000_000L
