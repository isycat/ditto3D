package com.isycat.ditto3d.app

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import com.isycat.ditto3d.viewport.PointerSteps
import kotlinx.coroutines.channels.Channel
import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Global AWT pointer polling-rate regulator adopted directly from `dittoCAD`'s `PointerPace`:
 * coalesces high-polling-rate mouse moves and wheel turns to at most once per display frame across
 * the entire application before Compose or Swing processes them, while flushing immediately before
 * any press, release, enter, or exit event so nothing is ever reordered or lost.
 */
internal class PointerPace(
    private val frameNanos: Long,
    private val post: (Runnable) -> Unit = EventQueue::invokeLater,
    @Volatile var suppressWheel: () -> Boolean = { false },
) : EventQueue() {
    private var heldMove: MouseEvent? = null
    private var heldWheel: MouseWheelEvent? = null
    private val handing = HandOn(frameNanos)
    private val kept = Channel<Unit>(Channel.CONFLATED)
    private val pumping = AtomicBoolean(false)
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { run ->
        Thread(run, "pointer pace").apply { isDaemon = true }
    }

    @Volatile
    private var lateFuture: ScheduledFuture<*>? = null

    @Volatile var came: Long = 0L
        private set

    @Volatile var handed: Long = 0L
        private set

    public override fun dispatchEvent(event: AWTEvent) {
        when {
            event is MouseWheelEvent -> if (!suppressWheel()) keep(event)
            event is MouseEvent && (event.id == MouseEvent.MOUSE_MOVED || event.id == MouseEvent.MOUSE_DRAGGED) -> keep(event)
            event is MouseEvent -> {
                handKept()
                super.dispatchEvent(event)
            }
            else -> super.dispatchEvent(event)
        }
    }

    private fun keep(event: MouseEvent) {
        came++
        if (event is MouseWheelEvent) {
            if (heldMove != null) handKept()
            val adding = heldWheel?.takeIf { it.source === event.source && it.modifiersEx == event.modifiersEx }
            if (adding == null) handKept()
            heldWheel = adding?.let { added(it, event) } ?: event
        } else {
            if (heldWheel != null || heldMove?.let { it.source !== event.source || it.id != event.id } == true) handKept()
            heldMove = event
        }
        val now = System.nanoTime()
        when (handing.kept(now, TimeUnit.MILLISECONDS.toNanos(event.`when`))) {
            HandOn.At.NOW -> handKept().also { handing.handed(now) }
            HandOn.At.FRAME -> {
                kept.trySend(Unit)
                lateFuture?.cancel(false)
                lateFuture = timer.schedule({ post { handLate(System.nanoTime()) } }, 2 * frameNanos, TimeUnit.NANOSECONDS)
            }
            HandOn.At.WAITING -> Unit
        }
    }

    suspend fun handOnFrames() {
        if (!pumping.compareAndSet(false, true)) return
        try {
            while (true) {
                kept.receive()
                // Deliver coalesced pointer motion directly inside withFrameNanos (on EDT, right
                // before SceneWindow.render) and flush snapshot notifications immediately so camera
                // orbit and brush cursor render on the SAME VSync with zero extra-frame lag.
                withFrameNanos {
                    handing.drawn()
                    handFrame(System.nanoTime())
                    Snapshot.sendApplyNotifications()
                }
            }
        } finally {
            pumping.set(false)
        }
    }

    private fun handFrame(now: Long) {
        lateFuture?.cancel(false)
        lateFuture = null
        if (handing.frame()) handKept().also { handing.handed(now) }
    }

    private fun handLate(now: Long) {
        if (handing.late(now)) handKept().also { handing.handed(now) }
    }

    private fun handKept() {
        val move = heldMove
        val wheel = heldWheel
        heldMove = null
        heldWheel = null
        if (move == null && wheel == null) return
        handed++
        move?.let { super.dispatchEvent(it) }
        wheel?.let { super.dispatchEvent(it) }
    }

    companion object {
        fun install(): PointerPace {
            installed?.let { return it }
            return PointerPace(NANOS_PER_SECOND / fastestScreen()).also {
                Toolkit.getDefaultToolkit().systemEventQueue.push(it)
                PointerSteps.externalPacerInstalled = true
                installed = it
            }
        }

        @Volatile
        var installed: PointerPace? = null
            private set

        private fun fastestScreen(): Int = runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOf { it.displayMode.refreshRate }
        }.getOrNull()?.takeIf { it > 0 } ?: DEFAULT_RATE
    }
}

private fun added(first: MouseWheelEvent, then: MouseWheelEvent): MouseWheelEvent = MouseWheelEvent(
    then.component,
    then.id,
    then.`when`,
    then.modifiersEx,
    then.x,
    then.y,
    then.xOnScreen,
    then.yOnScreen,
    then.clickCount,
    then.isPopupTrigger,
    then.scrollType,
    then.scrollAmount,
    first.wheelRotation + then.wheelRotation,
    first.preciseWheelRotation + then.preciseWheelRotation,
)

internal class HandOn(private val frameNanos: Long) {
    enum class At { NOW, FRAME, WAITING }

    private var last = Long.MIN_VALUE / 2
    private var lastCame = Long.MIN_VALUE / 2
    private var waiting = false
    private var drawn = 0L
    private var drawnWhenKept = 0L

    fun kept(now: Long, came: Long): At {
        val rested = came - lastCame >= frameNanos
        lastCame = came
        return when {
            waiting -> At.WAITING
            rested && now - last >= frameNanos -> At.NOW
            else -> At.FRAME.also {
                waiting = true
                drawnWhenKept = drawn
            }
        }
    }

    fun drawn() {
        drawn++
    }

    fun frame(): Boolean = waiting

    fun late(now: Long): Boolean = waiting && drawn == drawnWhenKept && now - last >= 2 * frameNanos

    fun handed(now: Long) {
        waiting = false
        last = now
    }
}

private const val NANOS_PER_SECOND = 1_000_000_000L
private const val DEFAULT_RATE = 60
