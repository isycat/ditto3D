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
import org.lwjgl.opengl.GL11.GL_NEAREST
import org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_POLYGON_OFFSET_FILL
import org.lwjgl.opengl.GL11.GL_RED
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
import org.lwjgl.opengl.GL11.glClearColor
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glDepthMask
import org.lwjgl.opengl.GL11.glDisable
import org.lwjgl.opengl.GL11.glDrawArrays
import org.lwjgl.opengl.GL11.glDrawElements
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glGetInteger
import org.lwjgl.opengl.GL11.glPolygonOffset
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glTexSubImage2D
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_MULTISAMPLE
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
import org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_MAX_SAMPLES
import org.lwjgl.opengl.GL30.GL_R8
import org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_RENDERBUFFER
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindRenderbuffer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glBlitFramebuffer
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glDeleteRenderbuffers
import org.lwjgl.opengl.GL30.glDeleteVertexArrays
import org.lwjgl.opengl.GL30.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL30.glFramebufferTexture2D
import org.lwjgl.opengl.GL30.glGenFramebuffers
import org.lwjgl.opengl.GL30.glGenRenderbuffers
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL30.glRenderbufferStorage
import org.lwjgl.opengl.GL30.glRenderbufferStorageMultisample
import org.lwjgl.system.MemoryUtil
import java.lang.foreign.ValueLayout
import java.nio.IntBuffer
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
    val inSubEdit: Boolean = false,
    val gizmoOrigin: Vec3? = null,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val showMaterialBumps: Boolean = true,
    val sculptCursor: SculptCursorState? = null,
    val symmetryOverlay: SymmetryPlaneOverlay? = null,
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
    private var msaaFbo: Int = 0
    private var msaaColorRbo: Int = 0
    private var msaaDepthRbo: Int = 0
    private var msaaSamples: Int = 0
    private var fbWidth: Int = 0
    private var fbHeight: Int = 0
    private var outlineFbo: Int = 0
    private var outlineMaskTex: Int = 0
    private var outlineWidth: Int = 0
    private var outlineHeight: Int = 0
    private val pboReadback = AsyncPboReadback()

    private var backdropProg: Int = 0
    private var meshProg: Int = 0
    private var gridProg: Int = 0
    private var outlineMaskProg: Int = 0
    private var outlineCompProg: Int = 0
    private var backdropUniforms: BackdropUniforms? = null
    private var meshUniforms: MeshUniforms? = null
    private var gridUniforms: GridUniforms? = null
    private var outlineMaskViewProj: Int = -1
    private var outlineCompUniforms: OutlineCompUniforms? = null
    private var emptyVao: Int = 0
    private val overlays = GpuOverlayRenderer()

    private val meshCache = HashMap<Long, GpuMeshEntry>()
    private val textureCache = IdentityHashMap<Texture2D, GpuTexEntry>()
    private var uploadIntBuf: IntBuffer? = null

    private enum class GlState { UNINITIALIZED, READY, UNAVAILABLE }

    private class MaterialRun(val slot: Int, val byteOffset: Long, val indexCount: Int)

    private class GpuTexEntry(val glId: Int, var uploadedRevision: Long, val width: Int, val height: Int)

    private class GpuMeshMeta(
        var geomGen: Long = -1L,
        var topoGen: Long = -1L,
        var attrGen: Long = -1L,
        var vertCount: Int = 0,
        var triCount: Int = 0,
        var vboCapacityBytes: Long = 0L,
        var iboCapacityBytes: Long = 0L,
        var runs: List<MaterialRun> = emptyList(),
    )

    private class BackdropUniforms(program: Int) {
        val topColor: Int = glGetUniformLocation(program, "uTopColor")
        val bottomColor: Int = glGetUniformLocation(program, "uBottomColor")
    }

    private class MeshUniforms(program: Int) {
        val viewProj: Int = glGetUniformLocation(program, "uViewProj")
        val cameraViewDir: Int = glGetUniformLocation(program, "uCameraViewDir")
        val cameraPos: Int = glGetUniformLocation(program, "uCameraPos")
        val cameraOrtho: Int = glGetUniformLocation(program, "uCameraOrtho")
        val shadingMode: Int = glGetUniformLocation(program, "uShadingMode")
        val channelSolo: Int = glGetUniformLocation(program, "uChannelSolo")
        val baseColorTex: Int = glGetUniformLocation(program, "uBaseColorTex")
        val aormTex: Int = glGetUniformLocation(program, "uAormTex")
        val emissiveTex: Int = glGetUniformLocation(program, "uEmissiveTex")
        val normalTex: Int = glGetUniformLocation(program, "uNormalTex")
        val hasBaseColor: Int = glGetUniformLocation(program, "uHasBaseColor")
        val hasAorm: Int = glGetUniformLocation(program, "uHasAorm")
        val hasEmissive: Int = glGetUniformLocation(program, "uHasEmissive")
        val hasNormal: Int = glGetUniformLocation(program, "uHasNormal")
    }

    private class OutlineCompUniforms(program: Int) {
        val maskTex: Int = glGetUniformLocation(program, "uMaskTex")
        val texelSize: Int = glGetUniformLocation(program, "uTexelSize")
        val outlineColor: Int = glGetUniformLocation(program, "uOutlineColor")
    }

    private class GridUniforms(program: Int) {
        val eye: Int = glGetUniformLocation(program, "uEye")
        val fwd: Int = glGetUniformLocation(program, "uFwd")
        val right: Int = glGetUniformLocation(program, "uRight")
        val up: Int = glGetUniformLocation(program, "uUp")
        val halfSize: Int = glGetUniformLocation(program, "uHalfSize")
        val ortho: Int = glGetUniformLocation(program, "uOrtho")
        val distance: Int = glGetUniformLocation(program, "uDistance")
        val minorStep: Int = glGetUniformLocation(program, "uMinorStep")
        val fadeRadius: Int = glGetUniformLocation(program, "uFadeRadius")
        val centerXZ: Int = glGetUniformLocation(program, "uCenterXZ")
        val viewProj: Int = glGetUniformLocation(program, "uViewProj")
        val lineColor: Int = glGetUniformLocation(program, "uLineColor")
        val axisXColor: Int = glGetUniformLocation(program, "uAxisXColor")
        val axisZColor: Int = glGetUniformLocation(program, "uAxisZColor")
    }

    private class GpuMeshEntry(val vao: Int, val vbo: Int, val ibo: Int, val meta: GpuMeshMeta = GpuMeshMeta())

    fun renderToImageBitmap(req: ViewportRenderRequest, syncLock: ReentrantLock? = null, asyncPbo: Boolean = false): ImageBitmap {
        val w = max(req.width, 1)
        val h = max(req.height, 1)
        if (!ensureGlReady()) {
            return renderCpuFallback(req, w, h)
        }
        renderIntoFbo(req, w, h, syncLock)
        return pboReadback.read(w, h, async = asyncPbo)
    }

    fun renderToBridge(
        req: ViewportRenderRequest,
        bridge: DirectViewportBridge,
        syncLock: ReentrantLock? = null,
        asyncPbo: Boolean = true,
    ) {
        val w = max(req.width, 1)
        val h = max(req.height, 1)
        if (!ensureGlReady()) {
            bridge.publishFrame(renderCpuFallback(req, w, h))
            return
        }
        renderIntoFbo(req, w, h, syncLock)
        pboReadback.readToBridge(w, h, async = asyncPbo, bridge = bridge)
    }

    internal fun flushPendingToBridge(bridge: DirectViewportBridge) {
        if (glState != GlState.READY) return
        glfwMakeContextCurrent(windowHandle)
        pboReadback.flushPendingToBridge(bridge)
    }

    private fun renderIntoFbo(req: ViewportRenderRequest, w: Int, h: Int, syncLock: ReentrantLock?) {
        glfwMakeContextCurrent(windowHandle)
        ensureFramebuffer(w, h)
        val drawFbo = if (msaaFbo != 0) msaaFbo else fbo
        glBindFramebuffer(GL_FRAMEBUFFER, drawFbo)
        if (msaaFbo != 0) glEnable(GL_MULTISAMPLE)
        glViewport(0, 0, w, h)
        glDepthMask(true)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        renderScenePass(req, w, h, syncLock)
        if (msaaFbo != 0) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, msaaFbo)
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo)
            glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        }
    }

    private fun renderCpuFallback(req: ViewportRenderRequest, w: Int, h: Int): ImageBitmap {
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

    internal fun renderScenePass(req: ViewportRenderRequest, w: Int, h: Int, syncLock: ReentrantLock?) {
        val viewProj = req.camera.viewProjectionMatrix(w.toFloat() / h.toFloat())
        drawBackdrop()
        drawMeshes(req, viewProj, syncLock)
        if (req.showGrid) drawGroundGrid(req.camera, w, h, viewProj)
        if (!req.inSubEdit && req.shading != ShadingMode.Wireframe) {
            drawSelectedOutlines(req, w, h, viewProj, syncLock)
        }
        overlays.draw(req, viewProj, syncLock)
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
        outlineMaskProg = GpuViewportShaders.compileProgram(GpuViewportShaders.OUTLINE_MASK_VERT, GpuViewportShaders.OUTLINE_MASK_FRAG)
        outlineCompProg = GpuViewportShaders.compileProgram(GpuViewportShaders.BACKDROP_VERT, GpuViewportShaders.OUTLINE_COMP_FRAG)
        backdropUniforms = BackdropUniforms(backdropProg)
        meshUniforms = MeshUniforms(meshProg)
        gridUniforms = GridUniforms(gridProg)
        outlineMaskViewProj = glGetUniformLocation(outlineMaskProg, "uViewProj")
        outlineCompUniforms = OutlineCompUniforms(outlineCompProg)
        emptyVao = glGenVertexArrays()
        overlays.init()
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

    private fun ensureFramebuffer(w: Int, h: Int) {
        if (fbWidth == w && fbHeight == h && fbo != 0) return
        deleteMainFramebuffers()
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

        val samples = glGetInteger(GL_MAX_SAMPLES).coerceIn(0, TARGET_MSAA_SAMPLES)
        msaaSamples = if (samples >= 2) samples else 0
        if (msaaSamples >= 2) {
            msaaFbo = glGenFramebuffers()
            msaaColorRbo = glGenRenderbuffers()
            msaaDepthRbo = glGenRenderbuffers()
            glBindFramebuffer(GL_FRAMEBUFFER, msaaFbo)
            glBindRenderbuffer(GL_RENDERBUFFER, msaaColorRbo)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, msaaSamples, GL_RGBA8, w, h)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, msaaColorRbo)
            glBindRenderbuffer(GL_RENDERBUFFER, msaaDepthRbo)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, msaaSamples, GL_DEPTH24_STENCIL8, w, h)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, msaaDepthRbo)
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
                deleteMsaaFramebuffer()
            }
        }
        fbWidth = w
        fbHeight = h
        pboReadback.ensureSize(w, h)
    }

    private fun deleteMsaaFramebuffer() {
        if (msaaFbo != 0) {
            glDeleteFramebuffers(msaaFbo)
            if (msaaColorRbo != 0) glDeleteRenderbuffers(msaaColorRbo)
            if (msaaDepthRbo != 0) glDeleteRenderbuffers(msaaDepthRbo)
            msaaFbo = 0
            msaaColorRbo = 0
            msaaDepthRbo = 0
            msaaSamples = 0
        }
    }

    private fun deleteMainFramebuffers() {
        deleteMsaaFramebuffer()
        if (fbo != 0) {
            glDeleteFramebuffers(fbo)
            if (colorRbo != 0) glDeleteRenderbuffers(colorRbo)
            if (depthRbo != 0) glDeleteRenderbuffers(depthRbo)
            fbo = 0
            colorRbo = 0
            depthRbo = 0
        }
    }

    private fun drawBackdrop() {
        val win = Ditto3dTheme.colors.window
        val u = backdropUniforms ?: return
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glDisable(GL_BLEND)
        glUseProgram(backdropProg)
        // Flat dittoCAD background (#111118) so viewport, panes, and active titlebar tab blend seamlessly.
        glUniform3f(u.topColor, win.red, win.green, win.blue)
        glUniform3f(u.bottomColor, win.red, win.green, win.blue)
        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
    }

    private fun drawMeshes(req: ViewportRenderRequest, viewProj: FloatArray, syncLock: ReentrantLock?) {
        if (req.shading == ShadingMode.Wireframe) return
        val u = meshUniforms ?: return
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
        glUniformMatrix4fv(u.viewProj, false, viewProj)
        val facing = req.camera.facing()
        val eye = req.camera.eye
        glUniform3f(u.cameraViewDir, facing.x, facing.y, facing.z)
        glUniform3f(u.cameraPos, eye.x, eye.y, eye.z)
        glUniform1i(u.cameraOrtho, if (req.camera.isOrthographic) 1 else 0)
        glUniform1i(u.shadingMode, req.shading.ordinal)
        glUniform1i(u.channelSolo, req.channelSolo.ordinal)
        glUniform1i(u.baseColorTex, 0)
        glUniform1i(u.aormTex, 1)
        glUniform1i(u.emissiveTex, 2)
        glUniform1i(u.normalTex, NORMAL_TEX_UNIT)

        for (mesh in req.meshes) {
            val view = mesh.surfaceView
            if (view.vertexCount <= 0 || view.triCount <= 0) continue
            val entry = syncMeshBuffers(mesh.id, view, syncLock)
            glBindVertexArray(entry.vao)
            for (run in entry.meta.runs) {
                val tex = mesh.textureForSlot(run.slot)
                bindSlotTextures(tex, req.showMaterialBumps, u)
                glDrawElements(GL_TRIANGLES, run.indexCount, GL_UNSIGNED_INT, run.byteOffset)
            }
        }
        glBindVertexArray(0)
        glDisable(GL_POLYGON_OFFSET_FILL)
        glDepthMask(true)
    }

    private fun ensureOutlineFramebuffer(w: Int, h: Int) {
        if (outlineWidth == w && outlineHeight == h && outlineFbo != 0) return
        if (outlineFbo != 0) {
            glDeleteFramebuffers(outlineFbo)
            glDeleteTextures(outlineMaskTex)
        }
        outlineFbo = glGenFramebuffers()
        outlineMaskTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, outlineMaskTex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, w, h, 0, GL_RED, GL_UNSIGNED_BYTE, 0L)
        glBindFramebuffer(GL_FRAMEBUFFER, outlineFbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, outlineMaskTex, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete outline FBO" }
        outlineWidth = w
        outlineHeight = h
    }

    private fun drawSelectedOutlines(req: ViewportRenderRequest, w: Int, h: Int, viewProj: FloatArray, syncLock: ReentrantLock?) {
        val selected = req.meshes.filter { it.selected && it.surfaceView.vertexCount > 0 && it.surfaceView.triCount > 0 }
        if (selected.isEmpty()) return
        val comp = outlineCompUniforms ?: return
        val prevFbo = glGetInteger(GL_FRAMEBUFFER_BINDING)
        ensureOutlineFramebuffer(w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, outlineFbo)
        glViewport(0, 0, w, h)
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glDisable(GL_BLEND)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT)
        glUseProgram(outlineMaskProg)
        glUniformMatrix4fv(outlineMaskViewProj, false, viewProj)
        for (mesh in selected) {
            val entry = syncMeshBuffers(mesh.id, mesh.surfaceView, syncLock)
            glBindVertexArray(entry.vao)
            for (run in entry.meta.runs) {
                glDrawElements(GL_TRIANGLES, run.indexCount, GL_UNSIGNED_INT, run.byteOffset)
            }
        }

        glBindFramebuffer(GL_FRAMEBUFFER, prevFbo)
        glViewport(0, 0, w, h)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(outlineCompProg)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, outlineMaskTex)
        val accent = Ditto3dTheme.colors.accent
        glUniform1i(comp.maskTex, 0)
        glUniform2f(comp.texelSize, 1f / w.toFloat(), 1f / h.toFloat())
        glUniform3f(comp.outlineColor, accent.red, accent.green, accent.blue)
        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        glBindVertexArray(0)
        glDisable(GL_BLEND)
        glDepthMask(true)
    }

    private fun bindSlotTextures(tex: PbrTextureSet, showBumps: Boolean, u: MeshUniforms) {
        // Activate each texture unit BEFORE uploadTexture so glBindTexture inside uploadTexture
        // never overwrites the previously bound unit (e.g. binding AORM onto GL_TEXTURE0 BaseColor).
        glActiveTexture(GL_TEXTURE0)
        val bcId = tex.baseColor?.let(::uploadTexture) ?: 0
        glBindTexture(GL_TEXTURE_2D, bcId)
        glUniform1i(u.hasBaseColor, if (bcId != 0) 1 else 0)

        glActiveTexture(GL_TEXTURE1)
        val aormId = tex.aorm?.let(::uploadTexture) ?: 0
        glBindTexture(GL_TEXTURE_2D, aormId)
        glUniform1i(u.hasAorm, if (aormId != 0) 1 else 0)

        glActiveTexture(GL_TEXTURE2)
        val emId = tex.emissive?.let(::uploadTexture) ?: 0
        glBindTexture(GL_TEXTURE_2D, emId)
        glUniform1i(u.hasEmissive, if (emId != 0) 1 else 0)

        glActiveTexture(GL_TEXTURE3)
        val normId = if (showBumps) tex.normal?.let(::uploadTexture) ?: 0 else 0
        glBindTexture(GL_TEXTURE_2D, normId)
        glUniform1i(u.hasNormal, if (normId != 0) 1 else 0)
    }

    private fun ensureUploadBuffer(capacityInts: Int): IntBuffer {
        var buf = uploadIntBuf
        if (buf == null || buf.capacity() < capacityInts) {
            buf = BufferUtils.createIntBuffer(capacityInts)
            uploadIntBuf = buf
        }
        buf.clear()
        return buf
    }

    private fun stagedUploadBuffer(pixels: IntArray): IntBuffer {
        val buf = ensureUploadBuffer(pixels.size)
        buf.put(pixels)
        buf.flip()
        return buf
    }

    private fun stagedSubRectBuffer(tex: Texture2D, dx: Int, dy: Int, dw: Int, dh: Int): IntBuffer {
        val buf = ensureUploadBuffer(dw * dh)
        val stride = tex.width
        val pixels = tex.pixels
        for (row in 0 until dh) {
            buf.put(pixels, (dy + row) * stride + dx, dw)
        }
        buf.flip()
        return buf
    }

    private fun uploadTexture(tex: Texture2D): Int {
        val existing = textureCache[tex]
        if (existing != null && existing.width == tex.width && existing.height == tex.height) {
            if (existing.uploadedRevision == tex.revision) return existing.glId
            glBindTexture(GL_TEXTURE_2D, existing.glId)
            val (rev, dirty) = tex.consumeRevisionAndDirty()
            if (dirty != null) {
                val dx = dirty[0]
                val dy = dirty[1]
                val dw = dirty[2]
                val dh = dirty[3]
                val buf = stagedSubRectBuffer(tex, dx, dy, dw, dh)
                glTexSubImage2D(GL_TEXTURE_2D, 0, dx, dy, dw, dh, GL_BGRA, GL_UNSIGNED_BYTE, buf)
            } else {
                val buf = stagedUploadBuffer(tex.pixels)
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, tex.width, tex.height, GL_BGRA, GL_UNSIGNED_BYTE, buf)
            }
            existing.uploadedRevision = rev
            return existing.glId
        }
        val (rev, _) = tex.consumeRevisionAndDirty()
        val id = existing?.glId ?: glGenTextures()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val buf = stagedUploadBuffer(tex.pixels)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, tex.width, tex.height, 0, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        textureCache[tex] = GpuTexEntry(id, rev, tex.width, tex.height)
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
            uploadDynamicVbo(entry, view)
            val sameTopology = existing != null &&
                existing.meta.topoGen == gens.topology &&
                existing.meta.vertCount == view.vertexCount &&
                existing.meta.triCount == view.triCount
            if (!sameTopology) uploadDynamicIbo(entry, view)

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

    private fun uploadDynamicVbo(entry: GpuMeshEntry, view: SurfaceRenderView) {
        glBindBuffer(GL_ARRAY_BUFFER, entry.vbo)
        val vBytes = view.vertexCount.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSlice = view.moonshineVertices.asSlice(0L, vBytes).asByteBuffer()
        if (vBytes <= entry.meta.vboCapacityBytes) {
            glBufferSubData(GL_ARRAY_BUFFER, 0L, vSlice)
        } else {
            val nextCap = maxOf(vBytes, entry.meta.vboCapacityBytes * 2L)
            glBufferData(GL_ARRAY_BUFFER, nextCap, GL_DYNAMIC_DRAW)
            glBufferSubData(GL_ARRAY_BUFFER, 0L, vSlice)
            entry.meta.vboCapacityBytes = nextCap
        }
    }

    private fun uploadDynamicIbo(entry: GpuMeshEntry, view: SurfaceRenderView) {
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, entry.ibo)
        if (view.materialCount <= 1) {
            val iBytes = view.triCount.toLong() * TRI_STRIDE_BYTES
            val iSlice = view.triIndices.asSlice(0L, iBytes).asByteBuffer()
            if (iBytes <= entry.meta.iboCapacityBytes) {
                glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, 0L, iSlice)
            } else {
                val nextCap = maxOf(iBytes, entry.meta.iboCapacityBytes * 2L)
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, nextCap, GL_DYNAMIC_DRAW)
                glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, 0L, iSlice)
                entry.meta.iboCapacityBytes = nextCap
            }
            entry.meta.runs = listOf(MaterialRun(slot = 0, byteOffset = 0L, indexCount = view.triCount * VEC3_LEN))
        } else {
            val grouped = buildSortedSlotIndices(view)
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, grouped.indices, GL_DYNAMIC_DRAW)
            entry.meta.iboCapacityBytes = grouped.indices.size.toLong() * INT_BYTES
            entry.meta.runs = grouped.runs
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
        val u = gridUniforms ?: return

        glUniform3f(u.eye, eye.x, eye.y, eye.z)
        glUniform3f(u.fwd, fwd.x, fwd.y, fwd.z)
        glUniform3f(u.right, right.x, right.y, right.z)
        glUniform3f(u.up, up.x, up.y, up.z)
        glUniform2f(u.halfSize, halfW, halfH)
        glUniform1i(u.ortho, if (isOrtho) 1 else 0)
        glUniform1f(u.distance, camera.distance)
        glUniform1f(u.minorStep, minorStep)
        glUniform1f(u.fadeRadius, fadeRadius)
        glUniform2f(u.centerXZ, centerX, centerZ)
        glUniformMatrix4fv(u.viewProj, false, viewProj)
        glUniform3f(u.lineColor, colors.textSecondary.red, colors.textSecondary.green, colors.textSecondary.blue)
        glUniform3f(u.axisXColor, colors.axisX.red, colors.axisX.green, colors.axisX.blue)
        glUniform3f(u.axisZColor, colors.axisZ.red, colors.axisZ.green, colors.axisZ.blue)

        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    internal fun closeCurrentGlOnly() {
        if (glState != GlState.READY) return
        releaseGlObjects()
        glState = GlState.UNAVAILABLE
    }

    override fun close() = close(bridge = null)

    fun close(bridge: DirectViewportBridge?) {
        if (glState != GlState.READY) return
        if (windowHandle != 0L) glfwMakeContextCurrent(windowHandle)
        releaseGlObjects(bridge)
        if (windowHandle != 0L) {
            glfwDestroyWindow(windowHandle)
            windowHandle = 0L
        }
        glState = GlState.UNAVAILABLE
    }

    private fun releaseGlObjects(bridge: DirectViewportBridge? = null) {
        for (entry in meshCache.values) {
            glDeleteVertexArrays(entry.vao)
            glDeleteBuffers(entry.vbo)
            glDeleteBuffers(entry.ibo)
        }
        meshCache.clear()
        for (tex in textureCache.values) glDeleteTextures(tex.glId)
        textureCache.clear()
        pboReadback.release(bridge)
        deleteMainFramebuffers()
        if (outlineFbo != 0) {
            glDeleteFramebuffers(outlineFbo)
            if (outlineMaskTex != 0) glDeleteTextures(outlineMaskTex)
            outlineFbo = 0
            outlineMaskTex = 0
            outlineWidth = 0
            outlineHeight = 0
        }
        glDeleteVertexArrays(emptyVao)
        overlays.release()
        glDeleteProgram(backdropProg)
        glDeleteProgram(meshProg)
        glDeleteProgram(gridProg)
        glDeleteProgram(outlineMaskProg)
        glDeleteProgram(outlineCompProg)
    }

    private companion object {
        const val GL_MAJOR = 3
        const val GL_MINOR = 3
        const val TARGET_MSAA_SAMPLES = 4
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
        const val POLY_OFFSET_FACTOR = 2.0f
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
