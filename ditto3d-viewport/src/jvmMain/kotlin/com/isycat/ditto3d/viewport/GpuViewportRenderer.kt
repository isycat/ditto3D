package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.SurfaceRenderView
import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MAJOR
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MINOR
import org.lwjgl.glfw.GLFW.GLFW_FALSE
import org.lwjgl.glfw.GLFW.GLFW_OPENGL_CORE_PROFILE
import org.lwjgl.glfw.GLFW.GLFW_OPENGL_PROFILE
import org.lwjgl.glfw.GLFW.GLFW_VISIBLE
import org.lwjgl.glfw.GLFW.glfwCreateWindow
import org.lwjgl.glfw.GLFW.glfwDefaultWindowHints
import org.lwjgl.glfw.GLFW.glfwDestroyWindow
import org.lwjgl.glfw.GLFW.glfwInit
import org.lwjgl.glfw.GLFW.glfwMakeContextCurrent
import org.lwjgl.glfw.GLFW.glfwWindowHint
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_BLEND
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_FLOAT
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_LINEAR_MIPMAP_LINEAR
import org.lwjgl.opengl.GL11.GL_LINES
import org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_POLYGON_OFFSET_FILL
import org.lwjgl.opengl.GL11.GL_REPEAT
import org.lwjgl.opengl.GL11.GL_RGBA8
import org.lwjgl.opengl.GL11.GL_SHORT
import org.lwjgl.opengl.GL11.GL_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.GL_UNSIGNED_INT
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glBlendFunc
import org.lwjgl.opengl.GL11.glClear
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glDepthMask
import org.lwjgl.opengl.GL11.glDisable
import org.lwjgl.opengl.GL11.glDrawArrays
import org.lwjgl.opengl.GL11.glDrawElements
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glLineWidth
import org.lwjgl.opengl.GL11.glPolygonOffset
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glTexSubImage2D
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.GL_TEXTURE1
import org.lwjgl.opengl.GL13.GL_TEXTURE2
import org.lwjgl.opengl.GL13.GL_TEXTURE3
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_DYNAMIC_DRAW
import org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_STATIC_DRAW
import org.lwjgl.opengl.GL15.glBindBuffer
import org.lwjgl.opengl.GL15.glBufferData
import org.lwjgl.opengl.GL15.glBufferSubData
import org.lwjgl.opengl.GL15.glDeleteBuffers
import org.lwjgl.opengl.GL15.glGenBuffers
import org.lwjgl.opengl.GL20.glDeleteProgram
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform1f
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2f
import org.lwjgl.opengl.GL20.glUniform3f
import org.lwjgl.opengl.GL20.glUniformMatrix4fv
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL30.GL_DEPTH24_STENCIL8
import org.lwjgl.opengl.GL30.GL_DEPTH_STENCIL_ATTACHMENT
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_RENDERBUFFER
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindRenderbuffer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glDeleteRenderbuffers
import org.lwjgl.opengl.GL30.glDeleteVertexArrays
import org.lwjgl.opengl.GL30.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL30.glGenFramebuffers
import org.lwjgl.opengl.GL30.glGenRenderbuffers
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL30.glGenerateMipmap
import org.lwjgl.opengl.GL30.glRenderbufferStorage
import org.lwjgl.system.MemoryUtil
import java.lang.foreign.ValueLayout
import java.util.IdentityHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

data class ViewportRenderRequest(
    val width: Int,
    val height: Int,
    val camera: OrbitCamera,
    val meshes: List<RenderMeshInput>,
    val shading: ShadingMode = ShadingMode.StudioPbr,
    val showGrid: Boolean = true,
    val showWireframeOverlay: Boolean = false,
    val editContext: EditContext = EditContext.Scene,
    val gizmoOrigin: Vec3? = null,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val sculptCursor: SculptCursorState? = null,
)

/**
 * Hardware-accelerated OpenGL 3.3 Core offscreen viewport renderer with resident zero-copy
 * 48-byte `DmMoonshineVertex48` VBOs, multi-material slot textures, analytical `fwidth` ground grid,
 * and automatic CPU fallback when no GPU context is present.
 *
 * Call exclusively from the owning render/kernel actor thread.
 */
class GpuViewportRenderer : AutoCloseable {
    private val cpuFallback = ViewportRenderer()
    private var glState: GlState = GlState.UNINITIALIZED
    private var windowHandle: Long = 0L

    private var fbo: Int = 0
    private var colorRbo: Int = 0
    private var depthRbo: Int = 0
    private var fbWidth: Int = 0
    private var fbHeight: Int = 0
    private val pboReadback = AsyncPboReadback()

    private var backdropProg: Int = 0
    private var meshProg: Int = 0
    private var gridProg: Int = 0
    private var lineProg: Int = 0
    private var emptyVao: Int = 0
    private var lineVao: Int = 0
    private var lineVbo: Int = 0

    private val meshCache = HashMap<Long, GpuMeshEntry>()
    private val textureCache = IdentityHashMap<Texture2D, GpuTexEntry>()

    private enum class GlState { UNINITIALIZED, READY, UNAVAILABLE }

    private class MaterialRun(val slot: Int, val byteOffset: Long, val indexCount: Int)

    private class GpuTexEntry(val glId: Int, var uploadedRevision: Long, val width: Int, val height: Int)

    private class GpuMeshMeta(
        var geomGen: Long = -1L,
        var topoGen: Long = -1L,
        var attrGen: Long = -1L,
        var vertCount: Int = 0,
        var triCount: Int = 0,
        var runs: List<MaterialRun> = emptyList(),
    )

    private var wireVao: Int = 0
    private var wireVbo: Int = 0
    private var wireCacheKey: Long = Long.MIN_VALUE
    private var wireVertCount: Int = 0

    private class GpuMeshEntry(val vao: Int, val vbo: Int, val ibo: Int, val meta: GpuMeshMeta = GpuMeshMeta())

    fun renderToImageBitmap(req: ViewportRenderRequest, syncLock: ReentrantLock? = null, asyncPbo: Boolean = false): ImageBitmap {
        val w = max(req.width, 1)
        val h = max(req.height, 1)
        if (!ensureGlReady()) {
            val pixels = cpuFallback.render(
                targetWidth = w,
                targetHeight = h,
                camera = req.camera,
                meshes = req.meshes,
                shading = req.shading,
                showGrid = req.showGrid,
                showWireframeOverlay = req.showWireframeOverlay,
                gizmoOrigin = req.gizmoOrigin,
                channelSolo = req.channelSolo,
                sculptCursor = req.sculptCursor,
            )
            return pixels.toViewportImageBitmap(w, h)
        }
        glfwMakeContextCurrent(windowHandle)
        ensureFramebuffer(w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, w, h)
        glDepthMask(true)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

        renderScenePass(req, w, h, syncLock)

        return pboReadback.read(w, h, async = asyncPbo)
    }

    internal fun flushPendingAsyncFrame(): ImageBitmap? {
        if (glState != GlState.READY) return null
        glfwMakeContextCurrent(windowHandle)
        return pboReadback.flushPending()
    }

    internal fun renderScenePass(req: ViewportRenderRequest, w: Int, h: Int, syncLock: ReentrantLock?) {
        val viewProj = req.camera.viewProjectionMatrix(w.toFloat() / h.toFloat())
        drawBackdrop()
        drawMeshes(req, viewProj, syncLock)
        if (req.showGrid) drawGroundGrid(req.camera, w, h, viewProj)
        drawOverlays(req, viewProj, syncLock)
    }

    internal fun ensureCurrentGlPrograms(): Boolean {
        if (glState == GlState.READY) return true
        if (glState == GlState.UNAVAILABLE) return false
        return runCatching {
            initShadersAndVaos()
            glState = GlState.READY
            true
        }.getOrElse {
            glState = GlState.UNAVAILABLE
            false
        }
    }

    private fun initShadersAndVaos() {
        backdropProg = GpuViewportShaders.compileProgram(GpuViewportShaders.BACKDROP_VERT, GpuViewportShaders.BACKDROP_FRAG)
        meshProg = GpuViewportShaders.compileProgram(GpuViewportShaders.MESH_VERT, GpuViewportShaders.MESH_FRAG)
        gridProg = GpuViewportShaders.compileProgram(GpuViewportShaders.GRID_VERT, GpuViewportShaders.GRID_FRAG)
        lineProg = GpuViewportShaders.compileProgram(GpuViewportShaders.LINE_VERT, GpuViewportShaders.LINE_FRAG)
        emptyVao = glGenVertexArrays()
        lineVao = glGenVertexArrays()
        lineVbo = glGenBuffers()
        configureLineVao()
    }

    private fun ensureGlReady(): Boolean {
        if (glState == GlState.READY) return true
        if (glState == GlState.UNAVAILABLE) return false
        return runCatching {
            check(glfwInit()) { "GLFW init failed" }
            glfwDefaultWindowHints()
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, GL_MAJOR)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, GL_MINOR)
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
            val win = glfwCreateWindow(INIT_WIN_SIZE, INIT_WIN_SIZE, "", MemoryUtil.NULL, MemoryUtil.NULL)
            check(win != MemoryUtil.NULL) { "Failed to create offscreen GL context" }
            windowHandle = win
            glfwMakeContextCurrent(win)
            GL.createCapabilities()
            initShadersAndVaos()
            glState = GlState.READY
            true
        }.getOrElse {
            glState = GlState.UNAVAILABLE
            false
        }
    }

    private fun configureLineVao() {
        glBindVertexArray(lineVao)
        glBindBuffer(GL_ARRAY_BUFFER, lineVbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, GpuOverlayBatch.LINE_VERTEX_BYTES, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, VEC4_LEN, GL_FLOAT, false, GpuOverlayBatch.LINE_VERTEX_BYTES, GpuOverlayBatch.LINE_COLOR_OFFSET)
        glBindVertexArray(0)
    }

    private fun ensureFramebuffer(w: Int, h: Int) {
        if (fbWidth == w && fbHeight == h && fbo != 0) return
        if (fbo != 0) {
            glDeleteFramebuffers(fbo)
            glDeleteRenderbuffers(colorRbo)
            glDeleteRenderbuffers(depthRbo)
        }
        fbo = glGenFramebuffers()
        colorRbo = glGenRenderbuffers()
        depthRbo = glGenRenderbuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glBindRenderbuffer(GL_RENDERBUFFER, colorRbo)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, colorRbo)
        glBindRenderbuffer(GL_RENDERBUFFER, depthRbo)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depthRbo)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete GL framebuffer" }
        fbWidth = w
        fbHeight = h
        pboReadback.ensureSize(w, h)
    }

    private fun drawBackdrop() {
        val win = Ditto3dTheme.colors.window
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glDisable(GL_BLEND)
        glUseProgram(backdropProg)
        // Flat dittoCAD background (#111118) so viewport, panes, and active titlebar tab blend seamlessly.
        glUniform3f(glGetUniformLocation(backdropProg, "uTopColor"), win.red, win.green, win.blue)
        glUniform3f(glGetUniformLocation(backdropProg, "uBottomColor"), win.red, win.green, win.blue)
        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
    }

    private fun drawMeshes(req: ViewportRenderRequest, viewProj: FloatArray, syncLock: ReentrantLock?) {
        if (req.shading == ShadingMode.Wireframe) return
        val isXRay = req.shading == ShadingMode.XRay
        glEnable(GL_DEPTH_TEST)
        glDepthMask(!isXRay)
        glEnable(GL_POLYGON_OFFSET_FILL)
        glPolygonOffset(POLY_OFFSET_FACTOR, POLY_OFFSET_UNITS)
        if (isXRay) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        } else {
            glDisable(GL_BLEND)
        }
        glUseProgram(meshProg)
        glUniformMatrix4fv(glGetUniformLocation(meshProg, "uViewProj"), false, viewProj)
        val facing = req.camera.facing()
        val accent = Ditto3dTheme.colors.accent
        glUniform3f(glGetUniformLocation(meshProg, "uCameraViewDir"), facing.x, facing.y, facing.z)
        glUniform3f(glGetUniformLocation(meshProg, "uAccentColor"), accent.red, accent.green, accent.blue)
        glUniform1i(glGetUniformLocation(meshProg, "uShadingMode"), req.shading.ordinal)
        glUniform1i(glGetUniformLocation(meshProg, "uChannelSolo"), req.channelSolo.ordinal)
        glUniform1i(glGetUniformLocation(meshProg, "uBaseColorTex"), 0)
        glUniform1i(glGetUniformLocation(meshProg, "uAormTex"), 1)
        glUniform1i(glGetUniformLocation(meshProg, "uEmissiveTex"), 2)
        glUniform1i(glGetUniformLocation(meshProg, "uNormalTex"), NORMAL_TEX_UNIT)

        val locSel = glGetUniformLocation(meshProg, "uSelected")
        val locHasBc = glGetUniformLocation(meshProg, "uHasBaseColor")
        val locHasAorm = glGetUniformLocation(meshProg, "uHasAorm")
        val locHasEm = glGetUniformLocation(meshProg, "uHasEmissive")
        val locHasNorm = glGetUniformLocation(meshProg, "uHasNormal")

        for (mesh in req.meshes) {
            val view = mesh.surfaceView
            if (view.vertexCount <= 0 || view.triCount <= 0) continue
            val entry = syncMeshBuffers(mesh.id, view, syncLock)
            glUniform1i(locSel, if (mesh.selected) 1 else 0)
            glBindVertexArray(entry.vao)
            for (run in entry.meta.runs) {
                val tex = mesh.textureForSlot(run.slot)
                bindSlotTextures(tex, locHasBc, locHasAorm, locHasEm, locHasNorm)
                glDrawElements(GL_TRIANGLES, run.indexCount, GL_UNSIGNED_INT, run.byteOffset)
            }
        }
        glBindVertexArray(0)
        glDisable(GL_POLYGON_OFFSET_FILL)
        glDepthMask(true)
    }

    private fun bindSlotTextures(tex: PbrTextureSet, locBc: Int, locAorm: Int, locEm: Int, locNorm: Int) {
        val bcId = tex.baseColor?.let(::uploadTexture) ?: 0
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, bcId)
        glUniform1i(locBc, if (bcId != 0) 1 else 0)

        val aormId = tex.aorm?.let(::uploadTexture) ?: 0
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, aormId)
        glUniform1i(locAorm, if (aormId != 0) 1 else 0)

        val emId = tex.emissive?.let(::uploadTexture) ?: 0
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D, emId)
        glUniform1i(locEm, if (emId != 0) 1 else 0)

        val normId = tex.normal?.let(::uploadTexture) ?: 0
        glActiveTexture(GL_TEXTURE3)
        glBindTexture(GL_TEXTURE_2D, normId)
        glUniform1i(locNorm, if (normId != 0) 1 else 0)
    }

    private fun uploadTexture(tex: Texture2D): Int {
        val existing = textureCache[tex]
        if (existing != null && existing.width == tex.width && existing.height == tex.height) {
            if (existing.uploadedRevision == tex.revision) return existing.glId
            glBindTexture(GL_TEXTURE_2D, existing.glId)
            val buf = BufferUtils.createIntBuffer(tex.pixels.size).put(tex.pixels)
            buf.flip()
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, tex.width, tex.height, GL_BGRA, GL_UNSIGNED_BYTE, buf)
            glGenerateMipmap(GL_TEXTURE_2D)
            existing.uploadedRevision = tex.revision
            return existing.glId
        }
        val id = existing?.glId ?: glGenTextures()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val buf = BufferUtils.createIntBuffer(tex.pixels.size).put(tex.pixels)
        buf.flip()
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, tex.width, tex.height, 0, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        glGenerateMipmap(GL_TEXTURE_2D)
        textureCache[tex] = GpuTexEntry(id, tex.revision, tex.width, tex.height)
        return id
    }

    private fun syncMeshBuffers(id: Long, view: SurfaceRenderView, syncLock: ReentrantLock?): GpuMeshEntry {
        val existing = meshCache[id]
        val gens = view.generations
        val unchanged = existing != null &&
            existing.meta.geomGen == gens.geometry &&
            existing.meta.topoGen == gens.topology &&
            existing.meta.attrGen == gens.attribute &&
            existing.meta.vertCount == view.vertexCount &&
            existing.meta.triCount == view.triCount
        if (unchanged) return existing

        syncLock?.lock()
        try {
            val entry = existing ?: createMeshEntry(id)
            glBindVertexArray(entry.vao)
            glBindBuffer(GL_ARRAY_BUFFER, entry.vbo)
            val vBytes = view.vertexCount.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSlice = view.moonshineVertices.asSlice(0L, vBytes).asByteBuffer()
            val sameTopology = existing != null &&
                existing.meta.topoGen == gens.topology &&
                existing.meta.vertCount == view.vertexCount &&
                existing.meta.triCount == view.triCount
            if (sameTopology) {
                glBufferSubData(GL_ARRAY_BUFFER, 0L, vSlice)
            } else {
                glBufferData(GL_ARRAY_BUFFER, vSlice, GL_DYNAMIC_DRAW)
                val grouped = buildSortedSlotIndices(view)
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, entry.ibo)
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, grouped.indices, GL_STATIC_DRAW)
                entry.meta.runs = grouped.runs
            }

            entry.meta.geomGen = gens.geometry
            entry.meta.topoGen = gens.topology
            entry.meta.attrGen = gens.attribute
            entry.meta.vertCount = view.vertexCount
            entry.meta.triCount = view.triCount
            glBindVertexArray(0)
            return entry
        } finally {
            syncLock?.unlock()
        }
    }

    private fun createMeshEntry(id: Long): GpuMeshEntry {
        val vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        val ibo = glGenBuffers()
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES.toInt()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, stride, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, VEC2_LEN, GL_SHORT, true, stride, OFFSET_OCT_NORMAL)
        glEnableVertexAttribArray(ATTR_COLOR)
        glVertexAttribPointer(ATTR_COLOR, VEC4_LEN, GL_UNSIGNED_BYTE, true, stride, OFFSET_COLOR)
        glEnableVertexAttribArray(ATTR_UV)
        glVertexAttribPointer(ATTR_UV, VEC2_LEN, GL_FLOAT, false, stride, OFFSET_UV0)
        glBindVertexArray(0)
        return GpuMeshEntry(vao, vbo, ibo).also { meshCache[id] = it }
    }

    private class GroupedIndices(val indices: IntArray, val runs: List<MaterialRun>)

    private fun buildSortedSlotIndices(view: SurfaceRenderView): GroupedIndices {
        val tc = view.triCount
        val bySlot = LinkedHashMap<Int, ArrayList<Int>>()
        val tris = view.triIndices
        val slots = view.triMaterialSlots
        for (t in 0 until tc) {
            val slot = slots.get(ValueLayout.JAVA_INT, t.toLong() * INT_BYTES)
            val list = bySlot.getOrPut(slot) { ArrayList() }
            val base = t.toLong() * TRI_STRIDE_BYTES
            list.add(tris.get(ValueLayout.JAVA_INT, base))
            list.add(tris.get(ValueLayout.JAVA_INT, base + INT_BYTES))
            list.add(tris.get(ValueLayout.JAVA_INT, base + INT_BYTES * 2L))
        }
        val out = IntArray(tc * VEC3_LEN)
        val runs = ArrayList<MaterialRun>(bySlot.size)
        var cursor = 0
        for ((slot, list) in bySlot) {
            val startBytes = cursor.toLong() * INT_BYTES
            for (v in list) out[cursor++] = v
            runs += MaterialRun(slot = slot, byteOffset = startBytes, indexCount = list.size)
        }
        return GroupedIndices(out, runs)
    }

    private fun drawGroundGrid(camera: OrbitCamera, w: Int, h: Int, viewProj: FloatArray) {
        glEnable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(gridProg)

        val aspect = w.toFloat() / h.toFloat()
        val halfH = tan(camera.fovDegrees * HALF * DEG_TO_RAD)
        val halfW = halfH * aspect
        val eye = camera.eye
        val fwd = camera.forward()
        val right = camera.right()
        val up = camera.up()
        val isOrtho = camera.isOrthographic
        // Match dittoCAD Grid.kt: groundDepth = abs(eye.y) / max(abs(fwd.y), 0.02), centered on ground hit.
        val groundDepth = if (isOrtho) {
            camera.distance.toDouble()
        } else {
            abs(eye.y.toDouble()) / max(abs(fwd.y.toDouble()), GRID_LEVEL_MIN)
        }
        val worldPerPixel = (2.0 * halfH * groundDepth) / max(h, 1).toDouble()
        val rawStep = max(worldPerPixel * GRID_TARGET_PX, MIN_GRID_STEP)
        val decade = TEN.pow(floor(log10(rawStep)))
        val minorStep = (listOf(1.0, 2.0, 5.0, 10.0).first { it * decade >= rawStep } * decade).toFloat()
        val fadeRadius = minorStep * GRID_LINES_HALF
        val hitT = if (abs(fwd.y) > GRID_GRAZING_EPS) -eye.y / fwd.y else -1f
        val centerX = if (hitT >= 0f) eye.x + fwd.x * hitT else eye.x
        val centerZ = if (hitT >= 0f) eye.z + fwd.z * hitT else eye.z
        val colors = Ditto3dTheme.colors

        glUniform3f(glGetUniformLocation(gridProg, "uEye"), eye.x, eye.y, eye.z)
        glUniform3f(glGetUniformLocation(gridProg, "uFwd"), fwd.x, fwd.y, fwd.z)
        glUniform3f(glGetUniformLocation(gridProg, "uRight"), right.x, right.y, right.z)
        glUniform3f(glGetUniformLocation(gridProg, "uUp"), up.x, up.y, up.z)
        glUniform2f(glGetUniformLocation(gridProg, "uHalfSize"), halfW, halfH)
        glUniform1i(glGetUniformLocation(gridProg, "uOrtho"), if (isOrtho) 1 else 0)
        glUniform1f(glGetUniformLocation(gridProg, "uDistance"), camera.distance)
        glUniform1f(glGetUniformLocation(gridProg, "uMinorStep"), minorStep)
        glUniform1f(glGetUniformLocation(gridProg, "uFadeRadius"), fadeRadius)
        glUniform2f(glGetUniformLocation(gridProg, "uCenterXZ"), centerX, centerZ)
        glUniformMatrix4fv(glGetUniformLocation(gridProg, "uViewProj"), false, viewProj)
        glUniform3f(
            glGetUniformLocation(gridProg, "uLineColor"),
            colors.textSecondary.red,
            colors.textSecondary.green,
            colors.textSecondary.blue,
        )
        glUniform3f(glGetUniformLocation(gridProg, "uAxisXColor"), colors.axisX.red, colors.axisX.green, colors.axisX.blue)
        glUniform3f(glGetUniformLocation(gridProg, "uAxisZColor"), colors.axisZ.red, colors.axisZ.green, colors.axisZ.blue)

        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private fun drawOverlays(req: ViewportRenderRequest, viewProj: FloatArray, syncLock: ReentrantLock?) {
        val inSubEdit = req.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        val drawWire = req.shading == ShadingMode.Wireframe || req.showWireframeOverlay || inSubEdit
        if (inSubEdit) {
            val selFaces = GpuOverlayBatch.buildSelectedFaces(req.meshes)
            if (selFaces.isNotEmpty()) flushPrimitiveBatch(selFaces, viewProj, depthTest = true, mode = GL_TRIANGLES)
        }
        if (drawWire) {
            drawCachedWireframe(req.meshes, viewProj, syncLock)
        }
        if (inSubEdit) {
            val idleVerts = GpuOverlayBatch.buildIdleVertices(req.meshes, req.camera.distance, req.editContext)
            if (idleVerts.isNotEmpty()) flushPrimitiveBatch(idleVerts, viewProj, depthTest = true, mode = GL_LINES)
            val selElems = GpuOverlayBatch.buildSelectedElements(req.meshes, req.camera.distance)
            if (selElems.isNotEmpty()) flushPrimitiveBatch(selElems, viewProj, depthTest = false, mode = GL_LINES)
        }
        val fg = GpuOverlayBatch.buildForeground(req.sculptCursor)
        if (fg.isNotEmpty()) flushPrimitiveBatch(fg, viewProj, depthTest = false, mode = GL_LINES)
    }

    private fun drawCachedWireframe(meshes: List<RenderMeshInput>, viewProj: FloatArray, syncLock: ReentrantLock?) {
        var key = WIRE_KEY_SEED
        for (m in meshes) {
            val g = m.surfaceView.generations
            key = key * WIRE_KEY_PRIME + m.id
            key = key * WIRE_KEY_PRIME + g.geometry
            key = key * WIRE_KEY_PRIME + g.topology
            key = key * WIRE_KEY_PRIME + g.attribute
            key = key * WIRE_KEY_PRIME + (m.overlayView?.edges?.edgeCount ?: 0)
        }
        if (wireVao == 0) {
            wireVao = glGenVertexArrays()
            wireVbo = glGenBuffers()
            val stride = GpuOverlayBatch.LINE_VERTEX_FLOATS * BYTES_PER_PIXEL
            glBindVertexArray(wireVao)
            glBindBuffer(GL_ARRAY_BUFFER, wireVbo)
            glEnableVertexAttribArray(0)
            glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, stride, 0L)
            glEnableVertexAttribArray(1)
            glVertexAttribPointer(1, VEC4_LEN, GL_FLOAT, false, stride, VEC3_LEN * INT_BYTES)
            glBindVertexArray(0)
        }
        if (key != wireCacheKey) {
            syncLock?.lock()
            val verts = try {
                GpuOverlayBatch.buildWireframe(meshes)
            } finally {
                syncLock?.unlock()
            }
            wireVertCount = verts.size / GpuOverlayBatch.LINE_VERTEX_FLOATS
            glBindBuffer(GL_ARRAY_BUFFER, wireVbo)
            glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
            wireCacheKey = key
        }
        if (wireVertCount <= 0) return
        glEnable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glLineWidth(OVERLAY_LINE_WIDTH)
        glUseProgram(lineProg)
        glUniformMatrix4fv(glGetUniformLocation(lineProg, "uViewProj"), false, viewProj)
        glBindVertexArray(wireVao)
        glDrawArrays(GL_LINES, 0, wireVertCount)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private fun flushPrimitiveBatch(verts: FloatArray, viewProj: FloatArray, depthTest: Boolean, mode: Int) {
        if (depthTest) glEnable(GL_DEPTH_TEST) else glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        if (mode == GL_LINES) glLineWidth(OVERLAY_LINE_WIDTH)
        glUseProgram(lineProg)
        glUniformMatrix4fv(glGetUniformLocation(lineProg, "uViewProj"), false, viewProj)
        glBindVertexArray(lineVao)
        glBindBuffer(GL_ARRAY_BUFFER, lineVbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_DYNAMIC_DRAW)
        glDrawArrays(mode, 0, verts.size / GpuOverlayBatch.LINE_VERTEX_FLOATS)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    override fun close() {
        if (glState != GlState.READY) return
        if (windowHandle != 0L) glfwMakeContextCurrent(windowHandle)
        releaseGlObjects()
        if (windowHandle != 0L) {
            glfwDestroyWindow(windowHandle)
            windowHandle = 0L
        }
        glState = GlState.UNAVAILABLE
    }

    private fun releaseGlObjects() {
        for (entry in meshCache.values) {
            glDeleteVertexArrays(entry.vao)
            glDeleteBuffers(entry.vbo)
            glDeleteBuffers(entry.ibo)
        }
        meshCache.clear()
        for (tex in textureCache.values) glDeleteTextures(tex.glId)
        textureCache.clear()
        pboReadback.release()
        if (fbo != 0) {
            glDeleteFramebuffers(fbo)
            if (colorRbo != 0) glDeleteRenderbuffers(colorRbo)
            if (depthRbo != 0) glDeleteRenderbuffers(depthRbo)
            fbo = 0
            colorRbo = 0
            depthRbo = 0
        }
        glDeleteVertexArrays(emptyVao)
        glDeleteVertexArrays(lineVao)
        glDeleteBuffers(lineVbo)
        if (wireVao != 0) {
            glDeleteVertexArrays(wireVao)
            glDeleteBuffers(wireVbo)
            wireVao = 0
            wireVbo = 0
        }
        glDeleteProgram(backdropProg)
        glDeleteProgram(meshProg)
        glDeleteProgram(gridProg)
        glDeleteProgram(lineProg)
    }

    private companion object {
        const val GL_MAJOR = 3
        const val GL_MINOR = 3
        const val INIT_WIN_SIZE = 16
        const val FULLSCREEN_TRI_VERTS = 3
        const val BYTES_PER_PIXEL = 4
        const val INT_BYTES = 4L
        const val TRI_STRIDE_BYTES = 12L
        const val VEC2_LEN = 2
        const val VEC3_LEN = 3
        const val VEC4_LEN = 4
        const val OFFSET_OCT_NORMAL = 12L
        const val OFFSET_COLOR = 20L
        const val OFFSET_UV0 = 24L
        const val ATTR_COLOR = 2
        const val ATTR_UV = 3

        const val HALF = 0.5f
        const val DEG_TO_RAD = (PI / 180.0).toFloat()
        const val TEN = 10.0
        const val MIN_GRID_STEP = 0.01
        const val GRID_TARGET_PX = 28.0
        const val GRID_LINES_HALF = 40f
        const val GRID_LEVEL_MIN = 0.02
        const val GRID_GRAZING_EPS = 1e-6f
        const val POLY_OFFSET_FACTOR = 1.5f
        const val POLY_OFFSET_UNITS = 2.0f
        const val NORMAL_TEX_UNIT = 3
        const val WIRE_KEY_SEED = 17L
        const val WIRE_KEY_PRIME = 31L
        const val OVERLAY_LINE_WIDTH = 1.25f

        const val BYTE_MASK = 0xFF
        const val SHIFT_ALPHA = 24
        const val SHIFT_RED = 16
        const val SHIFT_GREEN = 8
    }
}
