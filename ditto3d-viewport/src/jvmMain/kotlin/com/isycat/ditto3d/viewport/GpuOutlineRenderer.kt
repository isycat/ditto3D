package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import org.lwjgl.opengl.GL11.GL_BLEND
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_RED
import org.lwjgl.opengl.GL11.GL_SCISSOR_TEST
import org.lwjgl.opengl.GL11.GL_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glBlendFunc
import org.lwjgl.opengl.GL11.glClear
import org.lwjgl.opengl.GL11.glClearColor
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glDepthMask
import org.lwjgl.opengl.GL11.glDisable
import org.lwjgl.opengl.GL11.glDrawArrays
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glScissor
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL20.glDeleteProgram
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2f
import org.lwjgl.opengl.GL20.glUniform3f
import org.lwjgl.opengl.GL20.glUniformMatrix4fv
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_R8
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glFramebufferTexture2D
import org.lwjgl.opengl.GL30.glGenFramebuffers
import kotlin.math.ceil
import kotlin.math.floor

internal class OutlinePass(val w: Int, val h: Int, val viewProj: FloatArray, val targetFbo: Int)

/**
 * AABB-scissored silhouette outline pass for selected objects.
 *
 * Renders selected geometry into an `R8` mask FBO only when the camera or selected geometry
 * changes, clearing strictly the previous drawn AABB rect, then composites a 4-tap bilinear
 * outline within the projected screen-space AABB scissor.
 */
internal class GpuOutlineRenderer {
    private var fbo: Int = 0
    private var maskTex: Int = 0
    private var width: Int = 0
    private var height: Int = 0
    private var cacheKey: Long = 0L
    private var cacheValid: Boolean = false
    private var hasDirtyMask: Boolean = false
    private val prevDirtyRect = IntArray(SCISSOR_COMPONENTS)

    private var maskProg: Int = 0
    private var compProg: Int = 0
    private var maskViewProj: Int = -1
    private var compUniforms: CompUniforms? = null

    private val selectedScratch = ArrayList<RenderMeshInput>()
    private val scissorRect = IntArray(SCISSOR_COMPONENTS)
    private val projectedBounds = FloatArray(SCISSOR_COMPONENTS)

    private class CompUniforms(program: Int) {
        val maskTex: Int = glGetUniformLocation(program, "uMaskTex")
        val texelSize: Int = glGetUniformLocation(program, "uTexelSize")
        val outlineColor: Int = glGetUniformLocation(program, "uOutlineColor")
    }

    fun init() {
        maskProg = GpuViewportShaders.compileProgram(GpuViewportShaders.OUTLINE_MASK_VERT, GpuViewportShaders.OUTLINE_MASK_FRAG)
        compProg = GpuViewportShaders.compileProgram(GpuViewportShaders.BACKDROP_VERT, GpuViewportShaders.OUTLINE_COMP_FRAG)
        maskViewProj = glGetUniformLocation(maskProg, "uViewProj")
        compUniforms = CompUniforms(compProg)
    }

    fun draw(req: ViewportRenderRequest, pass: OutlinePass, emptyVao: Int, drawMesh: (RenderMeshInput) -> Unit) {
        collectSelected(req.meshes)
        val comp = compUniforms
        if (selectedScratch.isEmpty() || comp == null) return
        if (!computeScissor(pass.viewProj, pass.w, pass.h)) return

        ensureFramebuffer(pass.w, pass.h, pass.targetFbo)
        val nextKey = computeOutlineKey(pass.w, pass.h, req.camera)
        glEnable(GL_SCISSOR_TEST)
        try {
            if (!cacheValid || nextKey != cacheKey) {
                renderMaskPass(pass, drawMesh)
                cacheKey = nextKey
                cacheValid = true
            }
            compositeOutline(pass, comp, emptyVao)
        } finally {
            glDisable(GL_SCISSOR_TEST)
        }
    }

    private fun collectSelected(meshes: List<RenderMeshInput>) {
        selectedScratch.clear()
        for (mesh in meshes) {
            if (mesh.selected && mesh.surfaceView.vertexCount > 0 && mesh.surfaceView.triCount > 0) {
                selectedScratch.add(mesh)
            }
        }
    }

    private fun ensureFramebuffer(w: Int, h: Int, targetFbo: Int) {
        if (width == w && height == h && fbo != 0) return
        deleteFramebuffer()
        fbo = glGenFramebuffers()
        maskTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, maskTex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, w, h, 0, GL_RED, GL_UNSIGNED_BYTE, 0L)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, maskTex, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete outline FBO" }
        glDisable(GL_SCISSOR_TEST)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT)
        glBindFramebuffer(GL_FRAMEBUFFER, targetFbo)
        width = w
        height = h
        cacheValid = false
        hasDirtyMask = false
    }

    private fun renderMaskPass(pass: OutlinePass, drawMesh: (RenderMeshInput) -> Unit) {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, pass.w, pass.h)
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glDisable(GL_BLEND)
        if (hasDirtyMask) {
            glScissor(prevDirtyRect[0], prevDirtyRect[1], prevDirtyRect[2], prevDirtyRect[SCISSOR_H_IDX])
            glClearColor(0f, 0f, 0f, 0f)
            glClear(GL_COLOR_BUFFER_BIT)
        }
        glScissor(scissorRect[0], scissorRect[1], scissorRect[2], scissorRect[SCISSOR_H_IDX])
        glUseProgram(maskProg)
        glUniformMatrix4fv(maskViewProj, false, pass.viewProj)
        for (mesh in selectedScratch) drawMesh(mesh)
        scissorRect.copyInto(prevDirtyRect)
        hasDirtyMask = true
        glBindFramebuffer(GL_FRAMEBUFFER, pass.targetFbo)
        glViewport(0, 0, pass.w, pass.h)
    }

    private fun compositeOutline(pass: OutlinePass, comp: CompUniforms, emptyVao: Int) {
        glScissor(scissorRect[0], scissorRect[1], scissorRect[2], scissorRect[SCISSOR_H_IDX])
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(compProg)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, maskTex)
        val accent = Ditto3dTheme.colors.accent
        glUniform1i(comp.maskTex, 0)
        glUniform2f(comp.texelSize, 1f / pass.w.toFloat(), 1f / pass.h.toFloat())
        glUniform3f(comp.outlineColor, accent.red, accent.green, accent.blue)
        glBindVertexArray(emptyVao)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        glBindVertexArray(0)
        glDisable(GL_BLEND)
        glDepthMask(true)
    }

    private fun computeOutlineKey(w: Int, h: Int, camera: OrbitCamera): Long {
        var hKey = w.toLong() * KEY_PRIME + h.toLong()
        hKey = hKey * KEY_PRIME + camera.hashCode().toLong()
        for (mesh in selectedScratch) {
            val g = mesh.surfaceView.generations
            hKey = hKey * KEY_PRIME + mesh.id
            hKey = hKey * KEY_PRIME + g.geometry
            hKey = hKey * KEY_PRIME + g.topology
        }
        return hKey
    }

    private fun computeScissor(vp: FloatArray, w: Int, h: Int): Boolean {
        projectedBounds[0] = Float.POSITIVE_INFINITY
        projectedBounds[1] = Float.POSITIVE_INFINITY
        projectedBounds[2] = Float.NEGATIVE_INFINITY
        projectedBounds[SCISSOR_H_IDX] = Float.NEGATIVE_INFINITY
        for (mesh in selectedScratch) {
            if (!projectBounds(mesh.surfaceView.boundsMin, mesh.surfaceView.boundsMax, vp, w, h)) {
                setScissor(0, 0, w, h)
                return true
            }
        }
        val x0 = (floor(projectedBounds[0].toDouble()).toInt() - SCISSOR_PAD).coerceIn(0, w)
        val y0 = (floor(projectedBounds[1].toDouble()).toInt() - SCISSOR_PAD).coerceIn(0, h)
        val x1 = (ceil(projectedBounds[2].toDouble()).toInt() + SCISSOR_PAD).coerceIn(0, w)
        val y1 = (ceil(projectedBounds[SCISSOR_H_IDX].toDouble()).toInt() + SCISSOR_PAD).coerceIn(0, h)
        val sw = x1 - x0
        val sh = y1 - y0
        if (sw <= 0 || sh <= 0) return false
        setScissor(x0, y0, sw, sh)
        return true
    }

    private fun projectBounds(bMin: FloatArray, bMax: FloatArray, vp: FloatArray, w: Int, h: Int): Boolean {
        for (corner in 0 until AABB_CORNERS) {
            val x = if ((corner and 1) == 0) bMin[0] else bMax[0]
            val y = if ((corner and 2) == 0) bMin[1] else bMax[1]
            val z = if ((corner and AABB_Z_BIT) == 0) bMin[2] else bMax[2]
            val cw = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
            if (cw <= CLIP_W_EPS) return false
            val invW = 1f / cw
            val px = ((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) * invW * HALF + HALF) * w
            val py = (-(vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) * invW * HALF + HALF) * h
            projectedBounds[0] = minOf(projectedBounds[0], px)
            projectedBounds[1] = minOf(projectedBounds[1], py)
            projectedBounds[2] = maxOf(projectedBounds[2], px)
            projectedBounds[SCISSOR_H_IDX] = maxOf(projectedBounds[SCISSOR_H_IDX], py)
        }
        return true
    }

    private fun setScissor(x: Int, y: Int, w: Int, h: Int) {
        scissorRect[0] = x
        scissorRect[1] = y
        scissorRect[2] = w
        scissorRect[SCISSOR_H_IDX] = h
    }

    private fun deleteFramebuffer() {
        if (fbo != 0) {
            glDeleteFramebuffers(fbo)
            if (maskTex != 0) glDeleteTextures(maskTex)
            fbo = 0
            maskTex = 0
            width = 0
            height = 0
            cacheValid = false
            hasDirtyMask = false
        }
    }

    fun release() {
        deleteFramebuffer()
        if (maskProg != 0) glDeleteProgram(maskProg)
        if (compProg != 0) glDeleteProgram(compProg)
        maskProg = 0
        compProg = 0
        compUniforms = null
    }

    private companion object {
        const val FULLSCREEN_TRI_VERTS = 3
        const val SCISSOR_COMPONENTS = 4
        const val SCISSOR_H_IDX = 3
        const val AABB_CORNERS = 8
        const val AABB_Z_BIT = 4
        const val HALF = 0.5f
        const val CLIP_W_EPS = 1e-4f
        const val SCISSOR_PAD = 8
        const val KEY_PRIME = 31L
    }
}
