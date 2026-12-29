package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.EditOverlayFlags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GpuResourceAndUvPreviewTest {
    @Test
    fun resourceTrackerEvictsRetiredTexturesAndMeshesAcrossResizes() {
        val tracker = GpuResourceTracker()
        val removedTextures = mutableListOf<Long>()
        val removedMeshes = mutableListOf<Long>()

        val sharedTex = Texture2D(width = 8, height = 8, pixels = IntArray(64))
        var latestTex = Texture2D(width = 8, height = 8, pixels = IntArray(64))
        for (step in 0 until 50) {
            val meshId = (step + 1).toLong()
            val nextTex = Texture2D(width = 16, height = 16, pixels = IntArray(256))
            tracker.beginFrame()
            tracker.markMeshActive(1000L)
            tracker.markMeshActive(meshId)
            tracker.resolveTextureKey(sharedTex) { _, _, _ -> sharedTex.revision }
            tracker.resolveTextureKey(nextTex) { _, _, _ -> nextTex.revision }
            tracker.evictUnused(
                onRemoveTexture = { removedTextures += it },
                onRemoveMesh = { removedMeshes += it },
            )
            latestTex = nextTex
        }

        assertEquals(2, tracker.textureCount, "Only sharedTex and latestTex should remain resident")
        assertEquals(2, tracker.meshCount, "Only persistent mesh 1000 and latest mesh should remain resident")
        assertEquals(49, removedTextures.size, "Every superseded texture must be evicted from GPU VRAM")
        assertEquals(49, removedMeshes.size, "Every deleted mesh must be evicted from GPU VRAM")
        assertTrue(latestTex.width == 16)
    }

    @Test
    fun primedTextureSurvivesIntermediateFrameAvoidsReuploadAndEvictsOnceReplaced() {
        val tracker = GpuResourceTracker()
        val removed = mutableListOf<Long>()
        val oldTex = Texture2D(width = 8, height = 8, pixels = IntArray(64))
        val nextTex = Texture2D(width = 16, height = 16, pixels = IntArray(256))

        // Frame 1 uploads oldTex normally.
        tracker.beginFrame()
        val oldKey = tracker.resolveTextureKey(oldTex) { _, _, _ -> oldTex.revision }
        tracker.evictUnused(onRemoveTexture = { removed += it }, onRemoveMesh = {})

        // Resize evicts oldTex immediately and primes nextTex before the UI swaps texturesByMesh.
        assertEquals(oldKey, tracker.evictTexture(oldTex))
        var primeUploads = 0
        val nextKey = tracker.resolveTextureKey(nextTex, markSeen = false) { _, _, _ ->
            primeUploads++
            nextTex.revision
        }
        assertEquals(1, primeUploads)

        // An intermediate frame that does not yet reference nextTex must not evict the primed entry.
        tracker.beginFrame()
        tracker.evictUnused(onRemoveTexture = { removed += it }, onRemoveMesh = {})
        assertTrue(nextKey !in removed, "Primed texture must survive until first frame renders it")
        assertEquals(1, tracker.textureCount)

        // First real frame referencing nextTex reuses the primed GPU texture with zero re-upload.
        var frameUploads = 0
        tracker.beginFrame()
        val resolvedKey = tracker.resolveTextureKey(nextTex) { _, _, _ ->
            frameUploads++
            nextTex.revision
        }
        assertEquals(nextKey, resolvedKey)
        tracker.evictUnused(onRemoveTexture = { removed += it }, onRemoveMesh = {})
        assertEquals(0, frameUploads, "First frame after priming must not re-upload unchanged texture")

        // Subsequent frame without nextTex evicts it normally now that primed has cleared.
        tracker.beginFrame()
        tracker.evictUnused(onRemoveTexture = { removed += it }, onRemoveMesh = {})
        assertEquals(listOf(nextKey), removed)
        assertEquals(0, tracker.textureCount)
    }

    @Test
    fun uvCanvasRendererDrawsBackdropEdgesSeamsAndCutsFromCommonSnapshot() {
        val backdropColor = 0xFF336699.toInt()
        val backdrop = Texture2D(width = 4, height = 4, pixels = IntArray(16) { backdropColor })
        val snapshot = UvOverlaySnapshot(
            edgePairs = floatArrayOf(
                0.1f, 0.5f, 0.9f, 0.5f,
                0.5f, 0.1f, 0.5f, 0.9f,
                0.2f, 0.2f, 0.8f, 0.2f,
            ),
            edgeFlags = byteArrayOf(
                0,
                EditOverlayFlags.EDGE_SEAM_BIT.toByte(),
                EditOverlayFlags.EDGE_UV_CUT_BIT.toByte(),
            ),
            edgeCount = 3,
        )

        val (size, pixels) = UvCanvasRenderer.renderPixels(128, snapshot, backdrop)
        assertEquals(128, size)
        assertTrue(pixels.any { it == backdropColor }, "Expected painted texture backdrop pixels")
        assertTrue(pixels.any { it == UvCanvasRenderer.UV_EDGE_COLOR }, "Expected regular UV edge pixels")
        assertTrue(pixels.any { it == UvCanvasRenderer.UV_SEAM_COLOR }, "Expected UV seam pixels")
        assertTrue(pixels.any { it == UvCanvasRenderer.UV_CUT_COLOR }, "Expected UV cut pixels")

        val bitmap = UvCanvasRenderer.render(128, snapshot, backdrop)
        assertEquals(128, bitmap.width)
        assertEquals(128, bitmap.height)
    }
}
