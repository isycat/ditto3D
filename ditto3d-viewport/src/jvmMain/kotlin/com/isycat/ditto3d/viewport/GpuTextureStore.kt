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
import org.lwjgl.opengl.GL11.GL_UNPACK_ROW_LENGTH
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glPixelStorei
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glTexSubImage2D
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.GL_TEXTURE1
import org.lwjgl.opengl.GL13.GL_TEXTURE2
import org.lwjgl.opengl.GL13.GL_TEXTURE3
import org.lwjgl.opengl.GL13.GL_TEXTURE4
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2i
import java.lang.foreign.MemorySegment
import java.nio.IntBuffer
import java.util.IdentityHashMap
import java.util.concurrent.locks.ReentrantLock

internal data class PbrTextureUniforms(
    val udimGrid: Int,
    val hasBaseColor: Int,
    val hasAorm: Int,
    val hasEmissive: Int,
    val hasNormal: Int,
    val hasOpenPbr: Int = -1,
)

internal class TextureUploadSync(val lock: ReentrantLock? = null, val nonBlocking: Boolean = false)

internal class GpuTextureStore {
    private val cache = IdentityHashMap<Texture2D, Entry>()
    private var uploadIntBuf: IntBuffer? = null
    var deferredUpload: Boolean = false

    private class Entry(val glId: Int, var uploadedRevision: Long, val width: Int, val height: Int)

    fun bindSlotTextures(tex: PbrTextureSet, showBumps: Boolean, u: PbrTextureUniforms, sync: TextureUploadSync = DEFAULT_SYNC) {
        val multiTile = tex.udimCols > 1 || tex.udimRows > 1
        glUniform2i(u.udimGrid, tex.udimCols.coerceAtLeast(1), tex.udimRows.coerceAtLeast(1))
        // Activate each texture unit BEFORE uploadTexture so glBindTexture inside uploadTexture
        // never overwrites the previously bound unit (e.g. binding AORM onto GL_TEXTURE0 BaseColor).
        bindUnit(GL_TEXTURE0, tex.baseColor, multiTile, u.hasBaseColor, sync)
        bindUnit(GL_TEXTURE1, tex.aorm, multiTile, u.hasAorm, sync)
        bindUnit(GL_TEXTURE2, tex.emissive, multiTile, u.hasEmissive, sync)
        bindUnit(GL_TEXTURE3, if (showBumps) tex.normal else null, multiTile, u.hasNormal, sync)
        if (u.hasOpenPbr >= 0) {
            bindUnit(GL_TEXTURE4, tex.openPbr, multiTile, u.hasOpenPbr, sync)
        }
    }

    fun bindSingleTexture(tex: Texture2D?, unitIndex: Int, clampEdge: Boolean = false, sync: TextureUploadSync = DEFAULT_SYNC): Boolean {
        glActiveTexture(GL_TEXTURE0 + unitIndex)
        val id = tex?.let { uploadTexture(it, clampEdge = clampEdge, sync = sync) } ?: 0
        glBindTexture(GL_TEXTURE_2D, id)
        return id != 0
    }

    private fun bindUnit(unit: Int, tex: Texture2D?, clampEdge: Boolean, hasUniform: Int, sync: TextureUploadSync) {
        glActiveTexture(unit)
        val id = tex?.let { uploadTexture(it, clampEdge = clampEdge, sync = sync) } ?: 0
        glBindTexture(GL_TEXTURE_2D, id)
        glUniform1i(hasUniform, if (id != 0) 1 else 0)
    }

    fun uploadTexture(tex: Texture2D, clampEdge: Boolean = false, sync: TextureUploadSync = DEFAULT_SYNC): Int {
        val wrap = if (clampEdge) GL_CLAMP_TO_EDGE else GL_REPEAT
        val existing = cache[tex]
        return if (existing != null && existing.width == tex.width && existing.height == tex.height) {
            uploadExisting(tex, existing, wrap, sync)
        } else {
            createAndUpload(tex, existing, wrap, sync.lock)
        }
    }

    private fun uploadExisting(tex: Texture2D, existing: Entry, wrap: Int, sync: TextureUploadSync): Int {
        if (existing.uploadedRevision == tex.revision) return existing.glId
        val nativeSeg = tex.nativePixels
        return if (nativeSeg != null) {
            uploadExistingNative(tex, existing, nativeSeg, wrap, sync)
        } else {
            uploadExistingManaged(tex, existing, wrap)
        }
    }

    private fun uploadExistingManaged(tex: Texture2D, existing: Entry, wrap: Int): Int {
        glBindTexture(GL_TEXTURE_2D, existing.glId)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
        val (rev, dirtyRects) = tex.consumeRevisionAndDirtyRects()
        if (dirtyRects != null && dirtyRects.isNotEmpty()) {
            uploadDirtyRects(tex, dirtyRects)
        } else {
            val buf = stagedUploadBuffer(tex.pixels)
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, tex.width, tex.height, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        }
        existing.uploadedRevision = rev
        return existing.glId
    }

    private fun createAndUpload(tex: Texture2D, existing: Entry?, wrap: Int, syncLock: ReentrantLock?): Int {
        val (rev, _) = tex.consumeRevisionAndDirty()
        val id = existing?.glId ?: glGenTextures()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val nativeSeg = tex.nativePixels
        if (nativeSeg != null) {
            uploadNativeFullImage(nativeSeg, tex.width, tex.height, syncLock)
        } else {
            val buf = stagedUploadBuffer(tex.pixels)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, tex.width, tex.height, 0, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        }
        cache[tex] = Entry(id, rev, tex.width, tex.height)
        return id
    }

    private fun uploadExistingNative(tex: Texture2D, existing: Entry, nativeSeg: MemorySegment, wrap: Int, sync: TextureUploadSync): Int {
        val syncLock = sync.lock
        if (syncLock != null) {
            val acquired = if (sync.nonBlocking) syncLock.tryLock() else true.also { syncLock.lock() }
            if (!acquired) {
                // Never stall the UI thread waiting on ditto3d-kernel; reuse resident VRAM texture this frame.
                deferredUpload = true
                return existing.glId
            }
        }
        try {
            glBindTexture(GL_TEXTURE_2D, existing.glId)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
            val (rev, dirtyRects) = tex.consumeRevisionAndDirtyRects()
            if (dirtyRects == null || dirtyRects.isEmpty()) {
                val buf = nativeSeg.asSlice(0L, tex.width.toLong() * tex.height.toLong() * BYTES_PER_PIXEL).asByteBuffer()
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, tex.width, tex.height, GL_BGRA, GL_UNSIGNED_BYTE, buf)
            } else {
                uploadNativeDirtyRects(nativeSeg, tex.width, dirtyRects)
            }
            existing.uploadedRevision = rev
            return existing.glId
        } finally {
            syncLock?.unlock()
        }
    }

    private fun uploadNativeFullImage(seg: MemorySegment, w: Int, h: Int, syncLock: ReentrantLock?) {
        val byteLen = w.toLong() * h.toLong() * BYTES_PER_PIXEL
        syncLock?.lock()
        try {
            val buf = seg.asSlice(0L, byteLen).asByteBuffer()
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_BGRA, GL_UNSIGNED_BYTE, buf)
        } finally {
            syncLock?.unlock()
        }
    }

    private fun uploadNativeDirtyRects(seg: MemorySegment, w: Int, dirtyRects: IntArray) {
        glPixelStorei(GL_UNPACK_ROW_LENGTH, w)
        try {
            var off = 0
            while (off + RECT_H_OFF < dirtyRects.size) {
                val dx = dirtyRects[off]
                val dy = dirtyRects[off + 1]
                val dw = dirtyRects[off + 2]
                val dh = dirtyRects[off + RECT_H_OFF]
                if (dw > 0 && dh > 0) {
                    val byteOff = (dy.toLong() * w.toLong() + dx.toLong()) * BYTES_PER_PIXEL
                    val byteLen = ((dh - 1).toLong() * w.toLong() + dw.toLong()) * BYTES_PER_PIXEL
                    val slice = seg.asSlice(byteOff, byteLen).asByteBuffer()
                    glTexSubImage2D(GL_TEXTURE_2D, 0, dx, dy, dw, dh, GL_BGRA, GL_UNSIGNED_BYTE, slice)
                }
                off += RECT_STRIDE
            }
        } finally {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0)
        }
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

    private fun uploadDirtyRects(tex: Texture2D, dirtyRects: IntArray) {
        var off = 0
        while (off + RECT_H_OFF < dirtyRects.size) {
            val dx = dirtyRects[off]
            val dy = dirtyRects[off + 1]
            val dw = dirtyRects[off + 2]
            val dh = dirtyRects[off + RECT_H_OFF]
            if (dw > 0 && dh > 0) {
                val buf = stagedSubRectBuffer(tex, dx, dy, dw, dh)
                glTexSubImage2D(GL_TEXTURE_2D, 0, dx, dy, dw, dh, GL_BGRA, GL_UNSIGNED_BYTE, buf)
            }
            off += RECT_STRIDE
        }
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

    private companion object {
        const val BYTES_PER_PIXEL = 4L
        const val RECT_STRIDE = 4
        const val RECT_H_OFF = 3
        val DEFAULT_SYNC = TextureUploadSync()
    }
}
