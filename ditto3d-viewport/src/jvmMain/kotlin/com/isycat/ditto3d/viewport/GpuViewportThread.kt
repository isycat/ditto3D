package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoScene
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

/**
 * Draws [bridge]'s frames on a thread of its own with [VulkanViewportRenderer], and only ever the newest
 * request: a request that arrives while a frame is drawn replaces the one still waiting. Without a scene or
 * a graphics device nothing is drawn.
 */
class GpuViewportThread(
    private val syncLock: ReentrantLock,
    private val bridge: DirectViewportBridge,
    private val sceneProvider: () -> DittoScene?,
) : AutoCloseable {
    private var vulkan: VulkanViewportRenderer? = null
    private var vulkanTried: Boolean = false
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "ditto3d-gpu").apply { isDaemon = true }
    }
    private val pending = AtomicReference<(() -> ViewportRenderRequest)?>(null)
    private val pendingAsync = AtomicBoolean(true)
    private val scheduled = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var flushTask: ScheduledFuture<*>? = null

    private fun resolveVulkan(): VulkanViewportRenderer? {
        vulkan?.let { return it }
        val scene = if (vulkanTried) null else sceneProvider()
        return scene?.let { activeScene ->
            vulkanTried = true
            val candidate = VulkanViewportRenderer(activeScene)
            if (candidate.isAvailable) {
                candidate.also { vulkan = it }
            } else {
                candidate.close()
                null
            }
        }
    }

    fun submit(asyncReadback: Boolean = true, requestProvider: () -> ViewportRenderRequest) {
        if (closed.get()) return
        pending.set(requestProvider)
        if (!asyncReadback) pendingAsync.set(false)
        if (scheduled.compareAndSet(false, true)) {
            executor.execute { drain() }
        }
    }

    private fun drain() {
        flushTask?.cancel(false)
        flushTask = null
        try {
            var drewAsync = false
            while (!closed.get()) {
                val provider = pending.getAndSet(null) ?: break
                val useAsync = pendingAsync.getAndSet(true)
                val drawn = resolveVulkan()?.renderToBridge(provider(), bridge, syncLock = syncLock, asyncReadback = useAsync) == true
                drewAsync = drawn && useAsync
            }
            if (drewAsync) scheduleIdleFlush()
        } finally {
            scheduled.set(false)
            if (!closed.get() && pending.get() != null && scheduled.compareAndSet(false, true)) {
                executor.execute { drain() }
            }
        }
    }

    private fun scheduleIdleFlush() {
        if (closed.get() || pending.get() != null) return
        flushTask = executor.schedule(
            {
                if (!closed.get() && pending.get() == null) {
                    vulkan?.flushPendingToBridge(bridge)
                }
            },
            IDLE_FLUSH_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        pending.set(null)
        flushTask?.cancel(false)
        runCatching {
            executor.submit {
                vulkan?.close(bridge)
                vulkan = null
            }.get()
        }
        executor.shutdown()
    }

    private companion object {
        const val IDLE_FLUSH_MS = 18L
    }
}
