package com.isycat.ditto3d.app

import toolkit.frames.RefreshClock
import java.awt.GraphicsEnvironment
import kotlin.math.min

/**
 * Unlocks native high-refresh-rate rendering (120 / 144 / 240 / 360 Hz) on `toolkit-ui`'s
 * `InterfaceFrames.scheduler`.
 *
 * `toolkit-ui` 0.16.x–0.17.x leaves `RefreshWaiter.intervalNanos` at `RefreshClock`'s hardcoded
 * 60 Hz default (`16.67 ms`), which causes `FrameScheduler.tick()` to classify real 240 Hz
 * `DwmFlush()` ticks (`4.17 ms < 8.33 ms`) as "too soon" and sleep out the rest of 16.67 ms,
 * capping 240 Hz monitors to ~55–60 FPS. Wrapping `scheduler.refresh` with a dynamic clock that
 * tracks actual display VSync cadence removes the artificial 60 Hz ceiling while keeping the
 * busy-spin safety floor intact.
 */
internal object HighRefreshClock {
    private const val NANOS_PER_SEC = 1_000_000_000L
    private const val MIN_SAFE_INTERVAL_NS = 2_000_000L // 500 Hz safety floor against broken 0 ms VSync
    private const val INITIAL_FAST_INTERVAL_NS = 4_166_667L // 240 Hz initial ceiling before first VSync sample
    private const val MAX_INTERVAL_NS = 16_666_667L
    private const val VALID_VSYNC_MIN_NS = 1_500_000L
    private const val VALID_VSYNC_MAX_NS = 25_000_000L

    fun install() {
        runCatching {
            val ifaceCls = Class.forName("toolkit.ui.host.InterfaceFrames")
            val instance = ifaceCls.getField("INSTANCE").get(null)
            val schedField = ifaceCls.getDeclaredField("scheduler").apply { isAccessible = true }
            val scheduler = schedField.get(instance) ?: return
            val refreshField = scheduler.javaClass.getDeclaredField("refresh").apply { isAccessible = true }
            val original = refreshField.get(scheduler) as? RefreshClock ?: return
            if (original is AdaptiveRefreshClock) return
            val screenHz = queryFastestScreenHz()
            val initialInterval = min(NANOS_PER_SEC / screenHz, INITIAL_FAST_INTERVAL_NS)
                .coerceIn(MIN_SAFE_INTERVAL_NS, MAX_INTERVAL_NS)
            refreshField.set(scheduler, AdaptiveRefreshClock(original, initialInterval))
        }
    }

    private fun queryFastestScreenHz(): Int = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOf { it.displayMode.refreshRate }
    }.getOrNull()?.takeIf { it > 0 } ?: DEFAULT_HZ

    private const val DEFAULT_HZ = 60

    private class AdaptiveRefreshClock(private val delegate: RefreshClock, initialIntervalNs: Long) : RefreshClock {
        @Volatile
        private var currentIntervalNs: Long = initialIntervalNs

        @Volatile
        private var lastTickNs: Long = Long.MIN_VALUE

        override val intervalNanos: Long
            get() = currentIntervalNs

        override fun tickOnce(onTick: () -> Unit) {
            delegate.tickOnce {
                val now = System.nanoTime()
                val prev = lastTickNs
                lastTickNs = now
                if (prev != Long.MIN_VALUE) {
                    val dt = now - prev
                    if (dt in VALID_VSYNC_MIN_NS..VALID_VSYNC_MAX_NS) {
                        currentIntervalNs = min(currentIntervalNs, dt).coerceIn(MIN_SAFE_INTERVAL_NS, MAX_INTERVAL_NS)
                    }
                }
                onTick()
            }
        }

        override fun rest() {
            lastTickNs = Long.MIN_VALUE
            delegate.rest()
        }
    }
}
