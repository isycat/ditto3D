package com.isycat.ditto3d.viewport

/**
 * Tracks resident GPU texture keys and mesh IDs per viewport frame and evicts any texture or mesh
 * no longer referenced by the scene, keeping VRAM strictly bounded across resizes and deletions.
 */
internal class GpuResourceTracker {
    class TexEntry(val key: Long, var uploadedRev: Long, val width: Int, val height: Int, var primed: Boolean = false)

    private val textures = HashMap<Texture2D, TexEntry>()
    private val residentMeshes = HashSet<Long>()
    private val seenTextures = HashSet<Texture2D>()
    private val seenMeshes = HashSet<Long>()
    private var nextTextureKey: Long = 1L

    val textureCount: Int get() = textures.size
    val meshCount: Int get() = residentMeshes.size

    fun beginFrame() {
        seenTextures.clear()
        seenMeshes.clear()
    }

    fun markMeshActive(meshId: Long) {
        seenMeshes.add(meshId)
        residentMeshes.add(meshId)
    }

    fun evictTexture(tex: Texture2D): Long? = textures.remove(tex)?.key

    inline fun resolveTextureKey(
        tex: Texture2D,
        markSeen: Boolean = true,
        upload: (key: Long, existing: TexEntry?, sameSize: Boolean) -> Long?,
    ): Long {
        if (markSeen) seenTextures.add(tex)
        val existing = textures[tex]
        val sameSize = existing != null && existing.width == tex.width && existing.height == tex.height
        if (sameSize && existing.uploadedRev == tex.revision) {
            if (markSeen) existing.primed = false
            return existing.key
        }
        val key = existing?.key ?: nextTextureKey++
        val uploadedRev = upload(key, existing, sameSize)
        if (uploadedRev != null) {
            if (sameSize) {
                existing.uploadedRev = uploadedRev
                if (markSeen) existing.primed = false else existing.primed = true
            } else {
                textures[tex] = TexEntry(key, uploadedRev, tex.width, tex.height, primed = !markSeen)
            }
        }
        return key
    }

    inline fun evictUnused(onRemoveTexture: (Long) -> Unit, onRemoveMesh: (Long) -> Unit) {
        val texIter = textures.entries.iterator()
        while (texIter.hasNext()) {
            val entry = texIter.next()
            if (entry.key !in seenTextures && !entry.value.primed) {
                onRemoveTexture(entry.value.key)
                texIter.remove()
            }
        }
        val meshIter = residentMeshes.iterator()
        while (meshIter.hasNext()) {
            val meshId = meshIter.next()
            if (meshId !in seenMeshes) {
                onRemoveMesh(meshId)
                meshIter.remove()
            }
        }
    }

    fun clear() {
        textures.clear()
        residentMeshes.clear()
        seenTextures.clear()
        seenMeshes.clear()
    }
}
