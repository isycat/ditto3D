package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.ShadingMode
import org.lwjgl.opengl.GL11.GL_BLEND
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_FLOAT
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_ONE
import org.lwjgl.opengl.GL11.GL_RGBA
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL11.GL_TRIANGLES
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
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL20.glDeleteProgram
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform1f
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2f
import org.lwjgl.opengl.GL20.glUniformMatrix4fv
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL30.GL_DEPTH_ATTACHMENT
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_RENDERBUFFER
import org.lwjgl.opengl.GL30.GL_RGBA16F
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindRenderbuffer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glDeleteRenderbuffers
import org.lwjgl.opengl.GL30.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL30.glFramebufferTexture2D
import org.lwjgl.opengl.GL30.glGenFramebuffers
import org.lwjgl.opengl.GL30.glGenRenderbuffers
import org.lwjgl.opengl.GL30.glRenderbufferStorage

internal class BloomPass(val w: Int, val h: Int, val viewProj: FloatArray, val targetFbo: Int)

/**
 * Quarter-resolution HDR emissive bloom pass matching `dittoCAD`:
 * - Zero cost when disabled, non-lit, or no mesh has an emissive map.
 * - Renders depth-occluded emissive radiance into a quarter-res `GL_RGBA16F` FBO, runs two
 *   separable 9-tap Gaussian ping-pong blur iterations, and additively composites the optical glow
 *   onto the main viewport FBO before UI overlays and gizmos.
 */
internal class GpuBloomRenderer {
    private var fboA: Int = 0
    private var fboB: Int = 0
    private var texA: Int = 0
    private var texB: Int = 0
    private var depthRbo: Int = 0
    private var bloomW: Int = 0
    private var bloomH: Int = 0

    private var emissiveProg: Int = 0
    private var blurProg: Int = 0
    private var compProg: Int = 0
    private var emissiveUniforms: EmissiveUniforms? = null
    private var blurUniforms: BlurUniforms? = null
    private var compUniforms: CompUniforms? = null

    private class EmissiveUniforms(p: Int) {
        val viewProj: Int = glGetUniformLocation(p, "uViewProj")
        val emissiveTex: Int = glGetUniformLocation(p, "uEmissiveTex")
        val hasEmissive: Int = glGetUniformLocation(p, "uHasEmissive")
        val udimGrid: Int = glGetUniformLocation(p, "uUdimGrid")
    }

    private class BlurUniforms(p: Int) {
        val sourceTex: Int = glGetUniformLocation(p, "uSourceTex")
        val step: Int = glGetUniformLocation(p, "uStep")
    }

    private class CompUniforms(p: Int) {
        val bloomTex: Int = glGetUniformLocation(p, "uBloomTex")
        val intensity: Int = glGetUniformLocation(p, "uIntensity")
    }

    fun init() {
        emissiveProg = GpuViewportShaders.compileProgram(EMISSIVE_VERT, EMISSIVE_FRAG)
        blurProg = GpuViewportShaders.compileProgram(GpuViewportShaders.BACKDROP_VERT, BLUR_FRAG)
        compProg = GpuViewportShaders.compileProgram(GpuViewportShaders.BACKDROP_VERT, COMP_FRAG)
        emissiveUniforms = EmissiveUniforms(emissiveProg)
        blurUniforms = BlurUniforms(blurProg)
        compUniforms = CompUniforms(compProg)
    }

    private fun shouldDraw(req: ViewportRenderRequest): Boolean = req.bloom &&
        req.shading in setOf(ShadingMode.StudioPbr, ShadingMode.SculptClay, ShadingMode.SolidSimple) &&
        req.channelSolo == PbrChannelSolo.Lit &&
        req.meshes.any { m -> m.materialTextures.any { it.emissive != null } }

    fun draw(req: ViewportRenderRequest, pass: BloomPass, emptyVao: Int, drawEmissiveMeshes: (EmissiveBindCallback) -> Unit) {
        if (!shouldDraw(req)) return
        val emU = emissiveUniforms ?: return
        val blU = blurUniforms
        val cpU = compUniforms
        if (blU == null || cpU == null) return

        val bw = (pass.w / BLOOM_DOWNSCALE).coerceAtLeast(MIN_BLOOM_DIM)
        val bh = (pass.h / BLOOM_DOWNSCALE).coerceAtLeast(MIN_BLOOM_DIM)
        ensureFramebuffers(bw, bh, pass.targetFbo)

        // 1. Render depth-occluded emissive radiance into fboA.
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glViewport(0, 0, bw, bh)
        glEnable(GL_DEPTH_TEST)
        glDepthMask(true)
        glDisable(GL_BLEND)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glUseProgram(emissiveProg)
        glUniformMatrix4fv(emU.viewProj, false, pass.viewProj)
        glUniform1i(emU.emissiveTex, 0)
        drawEmissiveMeshes { hasTex, udimCols, udimRows ->
            glUniform1i(emU.hasEmissive, if (hasTex) 1 else 0)
            glUniform2f(emU.udimGrid, udimCols.coerceAtLeast(1).toFloat(), udimRows.coerceAtLeast(1).toFloat())
        }
        glBindVertexArray(0)

        // 2. Separable Gaussian ping-pong blur (two passes for wide, smooth optical halo).
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glUseProgram(blurProg)
        glUniform1i(blU.sourceTex, 0)
        glBindVertexArray(emptyVao)
        val invW = 1f / bw.toFloat()
        val invH = 1f / bh.toFloat()
        for (iter in 0 until BLUR_PASSES) {
            val spread = 1f + iter * BLUR_SPREAD_STEP
            glBindFramebuffer(GL_FRAMEBUFFER, fboB)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, texA)
            glUniform2f(blU.step, invW * spread, 0f)
            glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)

            glBindFramebuffer(GL_FRAMEBUFFER, fboA)
            glBindTexture(GL_TEXTURE_2D, texB)
            glUniform2f(blU.step, 0f, invH * spread)
            glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        }

        // 3. Additive composite back onto the main viewport FBO.
        glBindFramebuffer(GL_FRAMEBUFFER, pass.targetFbo)
        glViewport(0, 0, pass.w, pass.h)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        glUseProgram(compProg)
        glUniform1i(cpU.bloomTex, 0)
        glUniform1f(cpU.intensity, BLOOM_INTENSITY)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, texA)
        glDrawArrays(GL_TRIANGLES, 0, FULLSCREEN_TRI_VERTS)
        glBindVertexArray(0)
        glDisable(GL_BLEND)
        glDepthMask(true)
        glEnable(GL_DEPTH_TEST)
    }

    private fun ensureFramebuffers(w: Int, h: Int, targetFbo: Int) {
        val ready = fboA != 0 && fboB != 0
        if (bloomW == w && bloomH == h && ready) return
        deleteFramebuffers()
        texA = createColorTex(w, h)
        texB = createColorTex(w, h)
        depthRbo = glGenRenderbuffers()
        glBindRenderbuffer(GL_RENDERBUFFER, depthRbo)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)

        fboA = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texA, 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthRbo)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete bloom FBO A" }

        fboB = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fboB)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texB, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete bloom FBO B" }

        glBindFramebuffer(GL_FRAMEBUFFER, targetFbo)
        bloomW = w
        bloomH = h
    }

    private fun createColorTex(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_FLOAT, 0L)
        return tex
    }

    private fun deleteFramebuffers() {
        if (fboA != 0) {
            glDeleteFramebuffers(fboA)
            fboA = 0
        }
        if (fboB != 0) {
            glDeleteFramebuffers(fboB)
            fboB = 0
        }
        if (texA != 0) {
            glDeleteTextures(texA)
            texA = 0
        }
        if (texB != 0) {
            glDeleteTextures(texB)
            texB = 0
        }
        if (depthRbo != 0) {
            glDeleteRenderbuffers(depthRbo)
            depthRbo = 0
        }
        bloomW = 0
        bloomH = 0
    }

    fun release() {
        deleteFramebuffers()
        if (emissiveProg != 0) {
            glDeleteProgram(emissiveProg)
            emissiveProg = 0
        }
        if (blurProg != 0) {
            glDeleteProgram(blurProg)
            blurProg = 0
        }
        if (compProg != 0) {
            glDeleteProgram(compProg)
            compProg = 0
        }
    }

    private companion object {
        const val BLOOM_DOWNSCALE = 4
        const val MIN_BLOOM_DIM = 16
        const val BLUR_PASSES = 2
        const val BLUR_SPREAD_STEP = 0.85f
        const val BLOOM_INTENSITY = 0.88f
        const val FULLSCREEN_TRI_VERTS = 3

        val EMISSIVE_VERT = """
            #version 330 core
            layout(location = 0) in vec3 aPos;
            layout(location = 3) in vec2 aUv;
            uniform mat4 uViewProj;
            out vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uViewProj * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val EMISSIVE_FRAG = """
            #version 330 core
            in vec2 vUv;
            uniform sampler2D uEmissiveTex;
            uniform int uHasEmissive;
            uniform vec2 uUdimGrid;
            out vec4 fragColor;
            void main() {
                if (uHasEmissive == 0) {
                    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec2 uv = vec2(vUv.x / uUdimGrid.x, 1.0 - (vUv.y / uUdimGrid.y));
                vec3 emSrgb = texture(uEmissiveTex, uv).rgb;
                vec3 emLin = pow(max(emSrgb, vec3(0.0)), vec3(2.2));
                float lum = dot(emLin, vec3(0.2126, 0.7152, 0.0722));
                float soft = smoothstep(0.04, 0.25, lum);
                fragColor = vec4(emLin * soft * 1.45, 1.0);
            }
        """.trimIndent()

        val BLUR_FRAG = """
            #version 330 core
            in vec2 vUv;
            uniform sampler2D uSourceTex;
            uniform vec2 uStep;
            out vec4 fragColor;
            void main() {
                vec3 sum = texture(uSourceTex, vUv).rgb * 0.22702703;
                sum += texture(uSourceTex, vUv + uStep * 1.3846154).rgb * 0.31621622;
                sum += texture(uSourceTex, vUv - uStep * 1.3846154).rgb * 0.31621622;
                sum += texture(uSourceTex, vUv + uStep * 3.2307692).rgb * 0.07027027;
                sum += texture(uSourceTex, vUv - uStep * 3.2307692).rgb * 0.07027027;
                fragColor = vec4(sum, 1.0);
            }
        """.trimIndent()

        val COMP_FRAG = """
            #version 330 core
            in vec2 vUv;
            uniform sampler2D uBloomTex;
            uniform float uIntensity;
            out vec4 fragColor;
            void main() {
                vec3 bloomLin = texture(uBloomTex, vUv).rgb * uIntensity;
                vec3 mapped = bloomLin / (vec3(1.0) + bloomLin);
                vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
                fragColor = vec4(srgb, 1.0);
            }
        """.trimIndent()
    }
}

internal typealias EmissiveBindCallback = (hasEmissive: Boolean, udimCols: Int, udimRows: Int) -> Unit
