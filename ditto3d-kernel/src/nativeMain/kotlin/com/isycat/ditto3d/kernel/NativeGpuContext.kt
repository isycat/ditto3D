@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmGpuContext
import cnames.structs.DmScene
import com.isycat.ditto3d.kernel.cinterop.DmGpuFrameDesc
import com.isycat.ditto3d.kernel.cinterop.DmGpuMaterialSlot
import com.isycat.ditto3d.kernel.cinterop.DmGpuMeshDraw
import com.isycat.ditto3d.kernel.cinterop.DmGpuOverlayDesc
import com.isycat.ditto3d.kernel.cinterop.DmGpuOverlayGenerations
import com.isycat.ditto3d.kernel.cinterop.DmGpuViewportStats
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_backend_name
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_create
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_flush_readback
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_get_stats
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_remove_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_remove_texture
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_render_frame
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_render_frame_pipelined
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_reset_stats
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_set_overlay_generations
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_sync_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_upload_texture_bgra
import com.isycat.ditto3d.kernel.cinterop.dm_gpu_upload_texture_rect_bgra
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pin
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned

/** Direct off-heap BGRA8 destination buffer (e.g. a Skia `Bitmap` ring slot) for zero-copy GPU readback. */
class NativePixelTarget(val pointer: COpaquePointer, val capacityBytes: Int)

/**
 * Direct Kotlin/Native wrapper over `dittomesh-gpu` (`dm_gpu_*`):
 * hardware Vulkan (Windows/Linux) + Metal (macOS/iOS) 3D viewport rendering statically linked
 * inside `libdittomesh.a` with zero JVM, OpenGL, or external DLL dependencies.
 */
class NativeGpuContext private constructor(internal var handle: CPointer<DmGpuContext>?) : AutoCloseable {
    val backendName: String by lazy {
        val h = handle ?: return@lazy "Unavailable"
        val buf = ByteArray(BACKEND_BUF_LEN)
        val n = buf.usePinned { pinned ->
            dm_gpu_backend_name(h, pinned.addressOf(0).reinterpret(), BACKEND_BUF_LEN.toUInt()).toInt()
        }.coerceIn(0, BACKEND_BUF_LEN - 1)
        buf.decodeToString(0, n)
    }

    fun syncMesh(scene: CPointer<DmScene>, meshId: Long): Boolean {
        val h = handle ?: return false
        return dm_gpu_sync_mesh(h, scene, meshId.toULong()) != 0
    }

    fun removeMesh(meshId: Long) {
        handle?.let { dm_gpu_remove_mesh(it, meshId.toULong()) }
    }

    fun uploadTextureBgra(texKey: Long, width: Int, height: Int, pixelsArgb: IntArray, revision: Long): Boolean {
        val h = handle ?: return false
        if (!isValidUpload(texKey, width, height, pixelsArgb.size)) return false
        return pixelsArgb.usePinned { pinned ->
            dm_gpu_upload_texture_bgra(
                h,
                texKey.toULong(),
                width.toUInt(),
                height.toUInt(),
                pinned.addressOf(0).reinterpret(),
                revision.toULong(),
            ) != 0
        }
    }

    fun uploadTextureRectBgra(texKey: Long, rect: GpuTextureRect, fullPixelsArgb: IntArray, revision: Long): Boolean {
        val h = handle ?: return false
        if (!isValidUpload(texKey, rect.fullWidth, rect.fullHeight, fullPixelsArgb.size)) return false
        return fullPixelsArgb.usePinned { pinned ->
            dm_gpu_upload_texture_rect_bgra(
                h,
                texKey.toULong(),
                rect.fullWidth.toUInt(),
                rect.fullHeight.toUInt(),
                rect.x.toUInt(),
                rect.y.toUInt(),
                rect.rw.toUInt(),
                rect.rh.toUInt(),
                pinned.addressOf(0).reinterpret(),
                revision.toULong(),
            ) != 0
        }
    }

    fun removeTexture(texKey: Long) {
        handle?.let { dm_gpu_remove_texture(it, texKey.toULong()) }
    }

    fun renderFrame(
        scene: CPointer<DmScene>,
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        outBgra: ByteArray,
    ): Int {
        if (handle == null || outBgra.isEmpty()) return -1
        return outBgra.usePinned { outPinned ->
            renderFrameToTarget(scene, spec, draws, overlays, NativePixelTarget(outPinned.addressOf(0), outBgra.size))
        }
    }

    /** Zero-copy GPU frame readback straight into [target]'s native pixel memory (no intermediate ByteArray). */
    fun renderFrameToTarget(
        scene: CPointer<DmScene>,
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        target: NativePixelTarget,
        pipelined: Boolean = false,
    ): Int {
        val h = handle ?: return -1
        if (target.capacityBytes <= 0) return -1
        return memScoped {
            val gens = alloc<DmGpuOverlayGenerations>().apply {
                val g = overlays.generations
                depth_lines_gen = g.depthLines.toULong()
                overlay_lines_gen = g.overlayLines.toULong()
                depth_points_gen = g.depthPoints.toULong()
                overlay_points_gen = g.overlayPoints.toULong()
                sym_planes_gen = g.symPlanes.toULong()
                depth_tris_gen = g.depthTris.toULong()
            }
            dm_gpu_set_overlay_generations(h, gens.ptr)
            val frameDesc = alloc<DmGpuFrameDesc>()
            fillFrameDesc(frameDesc, spec)
            val drawArr = allocateMeshDraws(draws)
            val ovDesc = alloc<DmGpuOverlayDesc>()
            val pins = mutableListOf<Pinned<FloatArray>>()
            try {
                fillOverlayDesc(ovDesc, overlays, pins)
                val dstPtr = target.pointer.reinterpret<UByteVar>()
                val cap = target.capacityBytes.toUInt()
                if (pipelined) {
                    dm_gpu_render_frame_pipelined(h, scene, frameDesc.ptr, drawArr, draws.size.toUInt(), ovDesc.ptr, dstPtr, cap)
                } else {
                    dm_gpu_render_frame(h, scene, frameDesc.ptr, drawArr, draws.size.toUInt(), ovDesc.ptr, dstPtr, cap)
                }
            } finally {
                pins.forEach { it.unpin() }
            }
        }
    }

    /** Drains any in-flight pipelined staging slot straight into [target], returning bytes written. */
    fun flushReadbackToTarget(target: NativePixelTarget): Int {
        val h = handle ?: return 0
        if (target.capacityBytes <= 0) return 0
        return dm_gpu_flush_readback(h, target.pointer.reinterpret<UByteVar>(), target.capacityBytes.toUInt())
    }

    fun stats(): GpuViewportStats {
        val h = handle ?: return GpuViewportStats()
        return memScoped {
            val raw = alloc<DmGpuViewportStats>()
            if (dm_gpu_get_stats(h, raw.ptr) == 0) {
                GpuViewportStats()
            } else {
                GpuViewportStats(
                    framesSubmitted = raw.frames_submitted.toLong(),
                    framesReadBack = raw.frames_read_back.toLong(),
                    blockingWaitCount = raw.blocking_wait_count.toLong(),
                    vboBytesUploaded = raw.vbo_bytes_uploaded.toLong(),
                    vboPartialUploads = raw.vbo_partial_uploads.toLong(),
                    vboFullUploads = raw.vbo_full_uploads.toLong(),
                    iboUploads = raw.ibo_uploads.toLong(),
                    overlayHashBytes = raw.overlay_hash_bytes.toLong(),
                    overlayUploadBytes = raw.overlay_upload_bytes.toLong(),
                    overlayUploadCount = raw.overlay_upload_count.toLong(),
                    meshBgCreates = raw.mesh_bg_creates.toLong(),
                )
            }
        }
    }

    fun resetStats() {
        handle?.let { dm_gpu_reset_stats(it) }
    }

    private fun MemScope.allocateMeshDraws(draws: List<GpuMeshDrawSpec>): CPointer<DmGpuMeshDraw>? {
        if (draws.isEmpty()) return null
        val drawArr = allocArray<DmGpuMeshDraw>(draws.size)
        for (i in draws.indices) {
            val d = draws[i]
            val dst = drawArr[i]
            dst.mesh_id = d.meshId.toULong()
            dst.selected = if (d.selected) 1u else 0u
            dst.opacity = d.opacity
            dst.slot_count = d.slots.size.toUInt()
            dst._pad = 0u
            dst.slots_ptr = if (d.slots.isNotEmpty()) {
                allocArray<DmGpuMaterialSlot>(d.slots.size).also { slotArr ->
                    for (s in d.slots.indices) {
                        val src = d.slots[s]
                        slotArr[s].base_tex_key = src.baseTexKey.toULong()
                        slotArr[s].aorm_tex_key = src.aormTexKey.toULong()
                        slotArr[s].emissive_tex_key = src.emissiveTexKey.toULong()
                        slotArr[s].normal_tex_key = src.normalTexKey.toULong()
                        slotArr[s].openpbr_tex_key = src.openPbrTexKey.toULong()
                        slotArr[s].udim_cols = src.udimCols
                        slotArr[s].udim_rows = src.udimRows
                    }
                }
            } else {
                null
            }
        }
        return drawArr
    }

    private fun fillOverlayDesc(ovDesc: DmGpuOverlayDesc, overlays: GpuOverlayVerts, pins: MutableList<Pinned<FloatArray>>) {
        fun pinPtr(arr: FloatArray) = if (arr.isNotEmpty()) arr.pin().also(pins::add).addressOf(0) else null
        ovDesc.depth_line_verts = pinPtr(overlays.depthLineVerts)
        ovDesc.overlay_line_verts = pinPtr(overlays.overlayLineVerts)
        ovDesc.depth_point_verts = pinPtr(overlays.depthPointVerts)
        ovDesc.overlay_point_verts = pinPtr(overlays.overlayPointVerts)
        ovDesc.sym_plane_verts = pinPtr(overlays.symPlaneVerts)
        ovDesc.depth_tri_verts = pinPtr(overlays.depthTriVerts)
        ovDesc.depth_line_vert_count = (overlays.depthLineVerts.size / FLOATS_PER_LINE_VERT).toUInt()
        ovDesc.overlay_line_vert_count = (overlays.overlayLineVerts.size / FLOATS_PER_LINE_VERT).toUInt()
        ovDesc.depth_point_vert_count = (overlays.depthPointVerts.size / FLOATS_PER_POINT_VERT).toUInt()
        ovDesc.overlay_point_vert_count = (overlays.overlayPointVerts.size / FLOATS_PER_POINT_VERT).toUInt()
        ovDesc.sym_plane_vert_count = (overlays.symPlaneVerts.size / FLOATS_PER_SYM_VERT).toUInt()
        ovDesc.depth_tri_vert_count = (overlays.depthTriVerts.size / FLOATS_PER_LINE_VERT).toUInt()
    }

    override fun close() {
        val h = handle ?: return
        handle = null
        dm_gpu_destroy(h)
    }

    companion object {
        private const val BACKEND_BUF_LEN = 256
        private const val MAT4_LEN = 16
        private const val VEC3_LEN = 3
        private const val VEC2_LEN = 2
        private const val VEC4_LEN = 4
        private const val FLOATS_PER_LINE_VERT = 7
        private const val FLOATS_PER_POINT_VERT = 10
        private const val FLOATS_PER_SYM_VERT = 12

        fun create(): NativeGpuContext? = dm_gpu_create()?.let(::NativeGpuContext)

        private fun fillFrameDesc(dst: DmGpuFrameDesc, src: GpuFrameSpec) {
            val cam = src.camera
            val grid = src.grid
            val palette = src.palette
            val flags = src.flags
            dst.width = src.width.coerceAtLeast(1).toUInt()
            dst.height = src.height.coerceAtLeast(1).toUInt()
            for (i in 0 until MAT4_LEN) dst.view_proj[i] = cam.viewProj[i]
            for (i in 0 until VEC3_LEN) {
                dst.camera_pos[i] = cam.pos[i]
                dst.camera_view_dir[i] = cam.basis.viewDir[i]
                dst.camera_right[i] = cam.basis.right[i]
                dst.camera_up[i] = cam.basis.up[i]
            }
            dst.camera_ortho = if (cam.ortho) 1u else 0u
            dst.camera_distance = cam.distance
            dst.grid_minor_step = grid.minorStep
            dst.grid_fade_radius = grid.fadeRadius
            for (i in 0 until VEC2_LEN) {
                dst.grid_half_size[i] = grid.halfSize[i]
                dst.grid_center_xz[i] = grid.centerXz[i]
            }
            dst.shading_mode = flags.shadingMode
            dst.channel_solo = flags.channelSolo
            dst.show_grid = if (flags.showGrid) 1u else 0u
            dst.bloom = if (flags.bloom) 1u else 0u
            for (i in 0 until VEC4_LEN) {
                dst.top_color[i] = palette.topColor[i]
                dst.bottom_color[i] = palette.bottomColor[i]
                dst.outline_color[i] = palette.outlineColor[i]
                dst.grid_line_color[i] = palette.gridLineColor[i]
                dst.grid_axis_x_color[i] = palette.gridAxisXColor[i]
                dst.grid_axis_z_color[i] = palette.gridAxisZColor[i]
            }
        }
    }
}

internal fun NativeGpuContext.isValidUpload(texKey: Long, width: Int, height: Int, pixelCount: Int): Boolean =
    texKey != 0L && width > 0 && height > 0 && pixelCount >= width * height
