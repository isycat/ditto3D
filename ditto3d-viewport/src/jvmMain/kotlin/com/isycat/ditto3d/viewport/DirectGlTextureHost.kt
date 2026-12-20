package com.isycat.ditto3d.viewport

import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceOrigin
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_CCW
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_CULL_FACE
import org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_LESS
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_NEAREST
import org.lwjgl.opengl.GL11.GL_RENDERER
import org.lwjgl.opengl.GL11.GL_RGBA
import org.lwjgl.opengl.GL11.GL_RGBA8
import org.lwjgl.opengl.GL11.GL_SCISSOR_TEST
import org.lwjgl.opengl.GL11.GL_STENCIL_TEST
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL11.GL_UNPACK_ALIGNMENT
import org.lwjgl.opengl.GL11.GL_UNPACK_ROW_LENGTH
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.GL_VIEWPORT
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glClear
import org.lwjgl.opengl.GL11.glClearDepth
import org.lwjgl.opengl.GL11.glColorMask
import org.lwjgl.opengl.GL11.glDepthFunc
import org.lwjgl.opengl.GL11.glDepthMask
import org.lwjgl.opengl.GL11.glDepthRange
import org.lwjgl.opengl.GL11.glDisable
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glFlush
import org.lwjgl.opengl.GL11.glFrontFace
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glGetInteger
import org.lwjgl.opengl.GL11.glGetIntegerv
import org.lwjgl.opengl.GL11.glGetString
import org.lwjgl.opengl.GL11.glPixelStorei
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_MULTISAMPLE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_QUERY_RESULT
import org.lwjgl.opengl.GL15.GL_QUERY_RESULT_AVAILABLE
import org.lwjgl.opengl.GL15.glBeginQuery
import org.lwjgl.opengl.GL15.glBindBuffer
import org.lwjgl.opengl.GL15.glEndQuery
import org.lwjgl.opengl.GL15.glGenQueries
import org.lwjgl.opengl.GL15.glGetQueryObjecti
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL30.GL_DEPTH24_STENCIL8
import org.lwjgl.opengl.GL30.GL_DEPTH_STENCIL_ATTACHMENT
import org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_SRGB
import org.lwjgl.opengl.GL30.GL_MAX_SAMPLES
import org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_RENDERBUFFER
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindRenderbuffer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glBlitFramebuffer
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glDeleteRenderbuffers
import org.lwjgl.opengl.GL30.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL30.glFramebufferTexture2D
import org.lwjgl.opengl.GL30.glGenFramebuffers
import org.lwjgl.opengl.GL30.glGenRenderbuffers
import org.lwjgl.opengl.GL30.glRenderbufferStorage
import org.lwjgl.opengl.GL30.glRenderbufferStorageMultisample
import org.lwjgl.opengl.GL33.GL_TIME_ELAPSED
import org.lwjgl.opengl.GL33.glBindSampler
import org.lwjgl.opengl.GL33.glGetQueryObjectui64
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.ReentrantLock

internal class DirectPresentQuery(
    val width: Int,
    val height: Int,
    val sceneVersion: Long,
    val requestProvider: (Int, Int) -> ViewportRenderRequest?,
    val syncLock: ReentrantLock?,
)

private class MsaaHandles(val fbo: Int, val colorRbo: Int, val depthRbo: Int)

private class DirectTargets(
    val width: Int,
    val height: Int,
    val resolveFbo: Int,
    val resolveDepthRbo: Int,
    val msaa: MsaaHandles,
    val skiaImage: Image,
)

/**
 * Zero-readback direct OpenGL-to-Skia viewport host running inside `SceneWindow`'s active OpenGL
 * context: renders 3D into a GPU-resident MSAA FBO, blits into a `GL_TEXTURE_2D` adopted directly
 * by Skia's `DirectContext` via `Image.adoptTextureFrom` — zero `glReadPixels`, zero CPU copy,
 * zero Skia bitmap re-upload, and zero frames of presentation latency.
 *
 * On hover-only frames (`sceneVersion` unchanged), skips 100% of 3D rendering and draws the
 * already-resident GPU texture as a single textured quad.
 */
internal class DirectGlTextureHost {
    private val renderer = GpuViewportRenderer()
    private val savedViewport = IntArray(VIEWPORT_COMPONENTS)
    private var targets: DirectTargets? = null
    private var renderedVersion: Long = Long.MIN_VALUE
    private var failed: Boolean = false
    private var drawsExecuted: Long = 0L
    private val gpuTimerQueries = IntArray(GPU_TIMER_SLOTS)
    private val gpuTimerActive = BooleanArray(GPU_TIMER_SLOTS)
    private var gpuTimerCursor: Int = 0

    val renderCount: Long get() = drawsExecuted
    var lastFrameDeferred: Boolean = false
        private set
    var gpuRendererLabel: String = "GPU"
        private set
    var lastGpuMs: Double = 0.0
        private set

    /**
     * Returns the current VRAM-resident Skia [Image] for `(width, height)`, rendering a new 3D
     * frame only when `sceneVersion` or size changed. Call strictly inside [DirectGlViewportNode.draw].
     */
    fun presentOrCached(canvas: Canvas, query: DirectPresentQuery): Image? {
        lastFrameDeferred = false
        val directContext = if (failed || query.width <= 0 || query.height <= 0) null else resolveDirectGlContext(canvas)
        val existing = targets
        val sizeMatches = existing != null && existing.width == query.width && existing.height == query.height
        return when {
            directContext == null -> null
            sizeMatches && renderedVersion == query.sceneVersion -> existing.skiaImage
            else -> query.requestProvider(query.width, query.height)
                ?.let { renderAndAdopt(directContext, query, it) }
                ?: existing?.skiaImage
        }
    }

    private fun renderAndAdopt(directContext: DirectContext, query: DirectPresentQuery, req: ViewportRenderRequest): Image? = runCatching {
        renderIntoTexture(directContext, query.width, query.height, req, query.syncLock)
        lastFrameDeferred = renderer.hadDeferredUpload
        if (!lastFrameDeferred) {
            renderedVersion = query.sceneVersion
        }
        drawsExecuted++
        targets?.skiaImage
    }.getOrElse {
        failed = true
        scheduleRelease()
        null
    }

    private fun renderIntoTexture(skia: DirectContext, w: Int, h: Int, req: ViewportRenderRequest, syncLock: ReentrantLock?) {
        skia.flush()
        drainRetiredResources()
        val prevFbo = glGetInteger(GL_FRAMEBUFFER_BINDING)
        glGetIntegerv(GL_VIEWPORT, savedViewport)
        try {
            check(renderer.ensureCurrentGlPrograms()) { "Direct GL viewport shaders unavailable" }
            if (gpuRendererLabel == "GPU") {
                gpuRendererLabel = formatGlRendererName(glGetString(GL_RENDERER))
            }
            val active = ensureTargets(skia, w, h)
            prepareCleanGlState()
            val drawFbo = if (active.msaa.fbo != 0) active.msaa.fbo else active.resolveFbo
            pollGpuTimerNonBlocking()
            val qSlot = beginGpuTimer()
            glBindFramebuffer(GL_FRAMEBUFFER, drawFbo)
            if (active.msaa.fbo != 0) glEnable(GL_MULTISAMPLE)
            glViewport(0, 0, w, h)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            renderer.renderScenePass(req, w, h, syncLock, targetFbo = drawFbo, nonBlocking = true)
            if (active.msaa.fbo != 0) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, active.msaa.fbo)
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, active.resolveFbo)
                glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            }
            endGpuTimer(qSlot)
        } finally {
            glDisable(GL_MULTISAMPLE)
            glDisable(GL_DEPTH_TEST)
            glBindVertexArray(0)
            glUseProgram(0)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, prevFbo)
            glViewport(savedViewport[VP_X], savedViewport[VP_Y], savedViewport[VP_W], savedViewport[VP_H])
            glFlush()
            skia.resetGLAll()
        }
    }

    private fun pollGpuTimerNonBlocking() {
        for (i in 0 until GPU_TIMER_SLOTS) {
            val q = gpuTimerQueries[i]
            if (q == 0 || !gpuTimerActive[i] || glGetQueryObjecti(q, GL_QUERY_RESULT_AVAILABLE) == 0) continue
            val ns = glGetQueryObjectui64(q, GL_QUERY_RESULT)
            gpuTimerActive[i] = false
            if (ns <= 0L) continue
            val ms = ns / NANOS_PER_MS
            lastGpuMs = if (lastGpuMs <= 0.0) ms else lastGpuMs * GPU_EMA_KEEP + ms * GPU_EMA_NEW
        }
    }

    private fun beginGpuTimer(): Int {
        val slot = gpuTimerCursor
        if (gpuTimerQueries[slot] == 0) gpuTimerQueries[slot] = glGenQueries()
        if (gpuTimerActive[slot]) return -1
        glBeginQuery(GL_TIME_ELAPSED, gpuTimerQueries[slot])
        return slot
    }

    private fun endGpuTimer(slot: Int) {
        if (slot < 0) return
        glEndQuery(GL_TIME_ELAPSED)
        gpuTimerActive[slot] = true
        gpuTimerCursor = (slot + 1) % GPU_TIMER_SLOTS
    }

    private fun prepareCleanGlState() {
        glDisable(GL_SCISSOR_TEST)
        glDisable(GL_STENCIL_TEST)
        glDisable(GL_CULL_FACE)
        glDisable(GL_FRAMEBUFFER_SRGB)
        glColorMask(true, true, true, true)
        glDepthMask(true)
        glClearDepth(1.0)
        glDepthFunc(GL_LESS)
        glDepthRange(0.0, 1.0)
        glFrontFace(GL_CCW)
        for (unit in 0 until SAMPLER_UNITS_TO_CLEAR) {
            glBindSampler(unit, 0)
        }
        glActiveTexture(GL_TEXTURE0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, DEFAULT_PACK_ALIGNMENT)
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0)
    }

    private fun ensureTargets(skia: DirectContext, w: Int, h: Int): DirectTargets {
        val current = targets
        if (current != null && current.width == w && current.height == h) return current
        targets = null
        if (current != null) retiredTargets.add(current)
        val tex = createColorTexture(w, h)
        val fbo = glGenFramebuffers()
        val depth = glGenRenderbuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        glBindRenderbuffer(GL_RENDERBUFFER, depth)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depth)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete direct GL FBO" }
        val msaa = createMsaaHandles(w, h)
        // GpuViewportShaders already flips clip.y so row 0 is screen-top (TOP_LEFT matches Skia without flip).
        skia.resetGLAll()
        val image = Image.adoptTextureFrom(
            skia,
            BackendTexture.makeGL(w, h, false, tex, GL_TEXTURE_2D, GL_RGBA8),
            SurfaceOrigin.TOP_LEFT,
            ColorType.RGBA_8888,
        )
        return DirectTargets(w, h, fbo, depth, msaa, image).also { targets = it }
    }

    private fun createColorTexture(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L)
        glBindTexture(GL_TEXTURE_2D, 0)
        return tex
    }

    private fun createMsaaHandles(w: Int, h: Int): MsaaHandles {
        val samples = glGetInteger(GL_MAX_SAMPLES).coerceIn(0, TARGET_MSAA_SAMPLES)
        if (samples < 2) return MsaaHandles(0, 0, 0)
        val mfbo = glGenFramebuffers()
        val mcol = glGenRenderbuffers()
        val mdep = glGenRenderbuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, mfbo)
        glBindRenderbuffer(GL_RENDERBUFFER, mcol)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA8, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, mcol)
        glBindRenderbuffer(GL_RENDERBUFFER, mdep)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH24_STENCIL8, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, mdep)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            return MsaaHandles(mfbo, mcol, mdep)
        }
        glDeleteFramebuffers(mfbo)
        glDeleteRenderbuffers(mcol)
        glDeleteRenderbuffers(mdep)
        return MsaaHandles(0, 0, 0)
    }

    /** Retires GL + Skia resources to be disposed on the next frame while the shared GL context is current. */
    fun scheduleRelease() {
        targets?.let { retiredTargets.add(it) }
        targets = null
        renderedVersion = Long.MIN_VALUE
        retiredRenderers.add(renderer)
    }

    private companion object {
        const val VIEWPORT_COMPONENTS = 4
        const val GPU_TIMER_SLOTS = 4
        const val NANOS_PER_MS = 1_000_000.0
        const val GPU_EMA_KEEP = 0.85
        const val GPU_EMA_NEW = 0.15
        const val VP_X = 0
        const val VP_Y = 1
        const val VP_W = 2
        const val VP_H = 3
        const val DEFAULT_PACK_ALIGNMENT = 4
        const val TARGET_MSAA_SAMPLES = 4
        const val SAMPLER_UNITS_TO_CLEAR = 8

        private val retiredTargets = ConcurrentLinkedQueue<DirectTargets>()
        private val retiredRenderers = ConcurrentLinkedQueue<GpuViewportRenderer>()

        private val canvasOwnerMethod: Method? by lazy {
            runCatching { Canvas::class.java.getMethod("get_owner\$skiko") }.getOrNull()
        }

        private val glContextCurrentMethod: Pair<Any, Method>? by lazy {
            runCatching {
                val cls = Class.forName("toolkit.ui.host.GlContext")
                val companion = cls.getField("Companion").get(null)
                companion to companion.javaClass.getMethod("getCurrent")
            }.getOrNull()
        }

        private val glContextSkiaMethod: Method? by lazy {
            runCatching {
                Class.forName("toolkit.ui.host.GlContext").getMethod("getSkia")
            }.getOrNull()
        }

        private fun resolveDirectGlContext(canvas: Canvas): DirectContext? {
            val caps = runCatching { GL.getCapabilities() }.getOrNull()
            if (caps == null || !caps.OpenGL33) return null
            val fromSurface = runCatching { (canvasOwnerMethod?.invoke(canvas) as? Surface)?.recordingContext }.getOrNull()
            return fromSurface ?: resolveHostGlSkiaContext()
        }

        private fun resolveHostGlSkiaContext(): DirectContext? {
            val (companion, getCurrent) = glContextCurrentMethod ?: return null
            val gl = runCatching { getCurrent.invoke(companion) }.getOrNull() ?: return null
            return runCatching { glContextSkiaMethod?.invoke(gl) as? DirectContext }.getOrNull()
        }

        private fun formatGlRendererName(raw: String?): String {
            if (raw.isNullOrBlank()) return "GPU"
            val trimmed = raw.substringBefore('/').trim()
            return trimmed.removePrefix("NVIDIA ").ifBlank { trimmed }
        }

        private fun drainRetiredResources() {
            while (true) {
                val t = retiredTargets.poll() ?: break
                disposeTargetsNow(t)
            }
            while (true) {
                val r = retiredRenderers.poll() ?: break
                r.closeCurrentGlOnly()
            }
        }

        private fun disposeTargetsNow(t: DirectTargets) {
            if (t.msaa.fbo != 0) {
                glDeleteFramebuffers(t.msaa.fbo)
                if (t.msaa.colorRbo != 0) glDeleteRenderbuffers(t.msaa.colorRbo)
                if (t.msaa.depthRbo != 0) glDeleteRenderbuffers(t.msaa.depthRbo)
            }
            if (t.resolveFbo != 0) {
                glDeleteFramebuffers(t.resolveFbo)
                if (t.resolveDepthRbo != 0) glDeleteRenderbuffers(t.resolveDepthRbo)
            }
            // Image.adoptTextureFrom owns and deletes the underlying color GL_TEXTURE_2D on close().
            t.skiaImage.close()
        }
    }
}
