package com.isycat.ditto3d.viewport

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_REPEAT
import org.lwjgl.opengl.GL11.GL_RGBA8
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glTexSubImage2D
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.GL_TEXTURE1
import org.lwjgl.opengl.GL13.GL_TEXTURE2
import org.lwjgl.opengl.GL13.GL_TEXTURE3
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2i
import java.nio.IntBuffer
import java.util.IdentityHashMap

internal data class PbrTextureUniforms(
    val udimGrid: Int,
    val hasBaseColor: Int,
    val hasAorm: Int,
    val hasEmissive: Int,
    val hasNormal: Int,
)

internal class GpuTextureStore {
    private val cache = IdentityHashMap<Texture2D, Entry>()
    private var uploadIntBuf: IntBuffer? = null

    private class Entry(val glId: Int, var uploadedRevision: Long, val width: Int, val height: Int)

    fun bindSlotTextures(tex: PbrTextureSet, showBumps: Boolean, u: PbrTextureUniforms) {
        val multiTile = tex.udimCols > 1 || tex.udimRows > 1
        glUniform2i(u.udimGrid, tex.udimCols.coerceAtLeast(1), tex.udimRows.coerceAtLeast(1))
        // Activate each texture unit BEFORE uploadTexture so glBindTexture inside uploadTexture
        // never overwrites the previously bound unit (e.g. binding AORM onto GL_TEXTURE0 BaseColor).
        bindUnit(GL_TEXTURE0, tex.baseColor, multiTile, u.hasBaseColor)
        bindUnit(GL_TEXTURE1, tex.aorm, multiTile, u.hasAorm)
        bindUnit(GL_TEXTURE2, tex.emissive, multiTile, u.hasEmissive)
        bindUnit(GL_TEXTURE3, if (showBumps) tex.normal else null, multiTile, u.hasNormal)
    }

    private fun bindUnit(unit: Int, tex: Texture2D?, clampEdge: Boolean, hasUniform: Int) {
        glActiveTexture(unit)
        val id = tex?.let { uploadTexture(it, clampEdge = clampEdge) } ?: 0
        glBindTexture(GL_TEXTURE_2D, id)
        glUniform1i(hasUniform, if (id != 0) 1 else 0)
    }

    fun uploadTexture(tex: Texture2D, clampEdge: Boolean = false): Int {
        val wrap = if (clampEdge) GL_CLAMP_TO_EDGE else GL_REPEAT
        val existing = cache[tex]
        if (existing != null && existing.width == tex.width && existing.height == tex.height) {
            if (existing.uploadedRevision == tex.revision) return existing.glId
            glBindTexture(GL_TEXTURE_2D, existing.glId)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
            val (rev, dirty) = tex.consumeRevisionAndDirty()
            if (dirty != null) {
                val (dx, dy, dw, dh) = dirty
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
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val buf = stagedUploadBuffer(tex.pixels)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, tex.width, tex.height, 0, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        cache[tex] = Entry(id, rev, tex.width, tex.height)
        return id
    }

    fun release() {
        for (tex in cache.values) glDeleteTextures(tex.glId)
        cache.clear()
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
}
