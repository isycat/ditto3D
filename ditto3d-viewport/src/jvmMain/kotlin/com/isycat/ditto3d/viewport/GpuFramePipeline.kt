package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.glReadPixels
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL15.GL_READ_ONLY
import org.lwjgl.opengl.GL15.GL_STREAM_READ
import org.lwjgl.opengl.GL15.glBindBuffer
import org.lwjgl.opengl.GL15.glBufferData
import org.lwjgl.opengl.GL15.glDeleteBuffers
import org.lwjgl.opengl.GL15.glGenBuffers
import org.lwjgl.opengl.GL15.glMapBuffer
import org.lwjgl.opengl.GL15.glUnmapBuffer
import org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER
import java.lang.foreign.MemorySegment
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import org.jetbrains.skia.Image as SkiaImage

/**
 * Double-buffered async PBO readback directly into immutable off-heap Skia [Data] via a single
 * SIMD `MemorySegment.copy` straight from the mapped GPU DMA buffer (`0` JVM `ByteArray` copies,
 * `0` GC heap allocations, `0` mutable cross-thread bitmap races).
 */
internal class AsyncPboReadback {
    private val pboIds = IntArray(2)
    private var width: Int = 0
    private var height: Int = 0
    private var pboIndex: Int = 0
    private var primed: Boolean = false
    private var hasPendingAsync: Boolean = false

    fun ensureSize(w: Int, h: Int) {
        val sameSize = width == w && height == h
        if (sameSize && pboIds[0] != 0) return
        release()
        val bytes = w.toLong() * h.toLong() * BYTES_PER_PIXEL
        for (i in 0..1) {
            val id = glGenBuffers()
            pboIds[i] = id
            glBindBuffer(GL_PIXEL_PACK_BUFFER, id)
            glBufferData(GL_PIXEL_PACK_BUFFER, bytes, GL_STREAM_READ)
        }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        width = w
        height = h
        pboIndex = 0
        primed = false
        hasPendingAsync = false
    }

    fun read(w: Int, h: Int, async: Boolean): ImageBitmap {
        ensureSize(w, h)
        val useAsync = async && primed
        val writePbo = pboIds[pboIndex]
        val readPbo = if (useAsync) pboIds[1 - pboIndex] else writePbo
        glBindBuffer(GL_PIXEL_PACK_BUFFER, writePbo)
        glReadPixels(0, 0, w, h, GL_BGRA, GL_UNSIGNED_BYTE, 0L)

        val img = mapImmutableImage(readPbo, w, h)
        pboIndex = 1 - pboIndex
        primed = true
        hasPendingAsync = useAsync
        return img
    }

    fun flushPending(): ImageBitmap? {
        if (!hasPendingAsync || width <= 0 || height <= 0) return null
        hasPendingAsync = false
        return mapImmutableImage(pboIds[1 - pboIndex], width, height)
    }

    private fun mapImmutableImage(readPbo: Int, w: Int, h: Int): ImageBitmap {
        val byteLen = w * h * BYTES_PER_PIXEL_INT
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        val data = Data.makeUninitialized(byteLen)
        try {
            glBindBuffer(GL_PIXEL_PACK_BUFFER, readPbo)
            val mapped = glMapBuffer(GL_PIXEL_PACK_BUFFER, GL_READ_ONLY)
            if (mapped != null) {
                val src = MemorySegment.ofBuffer(mapped)
                val dst = MemorySegment.ofAddress(data.writableData()).reinterpret(byteLen.toLong())
                MemorySegment.copy(src, 0L, dst, 0L, byteLen.toLong())
                glUnmapBuffer(GL_PIXEL_PACK_BUFFER)
            }
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            return SkiaImage.makeRaster(info, data, w * BYTES_PER_PIXEL_INT).toComposeImageBitmap()
        } finally {
            data.close()
        }
    }

    fun release() {
        for (i in 0..1) {
            if (pboIds[i] != 0) {
                glDeleteBuffers(pboIds[i])
                pboIds[i] = 0
            }
        }
        width = 0
        height = 0
        primed = false
        hasPendingAsync = false
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4L
        const val BYTES_PER_PIXEL_INT = 4
    }
}

/**
 * Dedicated single-threaded OpenGL viewport renderer thread decoupled from `ditto3d-kernel`:
 * coalesces rapid camera orbit / brush cursor / sculpt frame requests via an atomic latest-slot
 * so stale intermediate frames are dropped in O(1) and the kernel thread never blocks on GPU work.
 */
class GpuViewportThread(private val syncLock: ReentrantLock, private val onFrameReady: (ImageBitmap) -> Unit) : AutoCloseable {
    private val renderer = GpuViewportRenderer()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ditto3d-gpu").apply { isDaemon = true }
    }
    private val pending = AtomicReference<(() -> ViewportRenderRequest)?>(null)
    private val scheduled = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    fun submit(asyncPbo: Boolean = true, requestProvider: () -> ViewportRenderRequest) {
        if (closed.get()) return
        pending.set(requestProvider)
        if (scheduled.compareAndSet(false, true)) {
            executor.execute { drain(asyncPbo) }
        }
    }

    fun renderSync(request: ViewportRenderRequest): ImageBitmap = executor.submit<ImageBitmap> {
        renderer.renderToImageBitmap(request, syncLock = syncLock, asyncPbo = false)
    }.get()

    private fun drain(asyncPbo: Boolean) {
        try {
            while (!closed.get()) {
                val provider = pending.getAndSet(null) ?: break
                val req = provider()
                val frame = renderer.renderToImageBitmap(req, syncLock = syncLock, asyncPbo = asyncPbo)
                if (!closed.get()) onFrameReady(frame)
            }
            if (!closed.get() && pending.get() == null) {
                deliverFlushedFrame()
            }
        } finally {
            scheduled.set(false)
            if (!closed.get() && pending.get() != null && scheduled.compareAndSet(false, true)) {
                executor.execute { drain(asyncPbo) }
            }
        }
    }

    private fun deliverFlushedFrame() {
        val finalFrame = renderer.flushPendingAsyncFrame() ?: return
        if (!closed.get()) onFrameReady(finalFrame)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        pending.set(null)
        runCatching { executor.submit { renderer.close() }.get() }
        executor.shutdown()
    }
}
