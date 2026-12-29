package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Panama FFM bindings for `dittomesh-gpu` (`dm_gpu_*` in `include/dittomesh.h`):
 * cross-platform hardware Vulkan (Windows/Linux) + Metal (macOS) 3D viewport rendering via `wgpu`.
 */
class DittoMeshGpuNative(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun optionalDowncall(name: String, descriptor: FunctionDescriptor): MethodHandle? =
        lookup.find(name).map { sym -> linker.downcallHandle(sym, descriptor) }.orElse(null)

    val dmGpuCreate: MethodHandle? = optionalDowncall("dm_gpu_create", FunctionDescriptor.of(ValueLayout.ADDRESS))
    val dmGpuDestroy: MethodHandle? = optionalDowncall("dm_gpu_destroy", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
    val dmGpuBackendName: MethodHandle? = optionalDowncall(
        "dm_gpu_backend_name",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmGpuSyncMesh: MethodHandle? = optionalDowncall(
        "dm_gpu_sync_mesh",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmGpuRemoveMesh: MethodHandle? = optionalDowncall(
        "dm_gpu_remove_mesh",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmGpuMarkColourTexture: MethodHandle? = optionalDowncall(
        "dm_gpu_mark_colour_texture",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmGpuUploadTextureBgra: MethodHandle? = optionalDowncall(
        "dm_gpu_upload_texture_bgra",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmGpuUploadTextureRectBgra: MethodHandle? = optionalDowncall(
        "dm_gpu_upload_texture_rect_bgra",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmGpuUploadTextureRectsBgra: MethodHandle? = optionalDowncall(
        "dm_gpu_upload_texture_rects_bgra",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmGpuRemoveTexture: MethodHandle? = optionalDowncall(
        "dm_gpu_remove_texture",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmGpuRenderFrame: MethodHandle? = optionalDowncall(
        "dm_gpu_render_frame",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGpuSetOverlayGenerations: MethodHandle? = optionalDowncall(
        "dm_gpu_set_overlay_generations",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmGpuRenderFramePipelined: MethodHandle? = optionalDowncall(
        "dm_gpu_render_frame_pipelined",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGpuFlushReadback: MethodHandle? = optionalDowncall(
        "dm_gpu_flush_readback",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGpuGetStats: MethodHandle? = optionalDowncall(
        "dm_gpu_get_stats",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmGpuResetStats: MethodHandle? = optionalDowncall(
        "dm_gpu_reset_stats",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS),
    )

    val isAvailable: Boolean get() = dmGpuCreate != null && dmGpuRenderFrame != null

    fun createContext(): MemorySegment? {
        val fn = dmGpuCreate ?: return null
        val ptr = fn.invokeExact() as MemorySegment
        return ptr.takeIf { it != MemorySegment.NULL }
    }

    fun destroyContext(gpu: MemorySegment) {
        if (gpu != MemorySegment.NULL) {
            dmGpuDestroy?.invokeExact(gpu)
        }
    }

    fun backendName(gpu: MemorySegment): String {
        val fn = dmGpuBackendName ?: return "Unavailable"
        Arena.ofConfined().use { arena ->
            val buf = arena.allocate(256L)
            val n = (fn.invokeExact(gpu, buf, 256) as Int).coerceIn(0, 255)
            val bytes = ByteArray(n)
            MemorySegment.copy(buf, ValueLayout.JAVA_BYTE, 0L, bytes, 0, n)
            return bytes.decodeToString()
        }
    }

    companion object {
        val MATERIAL_SLOT_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("base_tex_key"),
            ValueLayout.JAVA_LONG.withName("aorm_tex_key"),
            ValueLayout.JAVA_LONG.withName("emissive_tex_key"),
            ValueLayout.JAVA_LONG.withName("normal_tex_key"),
            ValueLayout.JAVA_LONG.withName("openpbr_tex_key"),
            ValueLayout.JAVA_INT.withName("udim_cols"),
            ValueLayout.JAVA_INT.withName("udim_rows"),
        )

        val MESH_DRAW_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("mesh_id"),
            ValueLayout.JAVA_INT.withName("selected"),
            ValueLayout.JAVA_FLOAT.withName("opacity"),
            ValueLayout.ADDRESS.withName("slots_ptr"),
            ValueLayout.JAVA_INT.withName("slot_count"),
            ValueLayout.JAVA_INT.withName("_pad"),
        )

        val FRAME_DESC_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("width"),
            ValueLayout.JAVA_INT.withName("height"),
            MemoryLayout.sequenceLayout(16L, ValueLayout.JAVA_FLOAT).withName("view_proj"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("camera_pos"),
            ValueLayout.JAVA_INT.withName("camera_ortho"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("camera_view_dir"),
            ValueLayout.JAVA_FLOAT.withName("camera_distance"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("camera_right"),
            ValueLayout.JAVA_FLOAT.withName("grid_minor_step"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("camera_up"),
            ValueLayout.JAVA_FLOAT.withName("grid_fade_radius"),
            MemoryLayout.sequenceLayout(2L, ValueLayout.JAVA_FLOAT).withName("grid_half_size"),
            MemoryLayout.sequenceLayout(2L, ValueLayout.JAVA_FLOAT).withName("grid_center_xz"),
            ValueLayout.JAVA_INT.withName("shading_mode"),
            ValueLayout.JAVA_INT.withName("channel_solo"),
            ValueLayout.JAVA_INT.withName("show_grid"),
            ValueLayout.JAVA_INT.withName("bloom"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("top_color"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("bottom_color"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("outline_color"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("grid_line_color"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("grid_axis_x_color"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("grid_axis_z_color"),
        )

        val OVERLAY_DESC_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.ADDRESS.withName("depth_line_verts"),
            ValueLayout.ADDRESS.withName("overlay_line_verts"),
            ValueLayout.ADDRESS.withName("depth_point_verts"),
            ValueLayout.ADDRESS.withName("overlay_point_verts"),
            ValueLayout.ADDRESS.withName("sym_plane_verts"),
            ValueLayout.ADDRESS.withName("depth_tri_verts"),
            ValueLayout.JAVA_INT.withName("depth_line_vert_count"),
            ValueLayout.JAVA_INT.withName("overlay_line_vert_count"),
            ValueLayout.JAVA_INT.withName("depth_point_vert_count"),
            ValueLayout.JAVA_INT.withName("overlay_point_vert_count"),
            ValueLayout.JAVA_INT.withName("sym_plane_vert_count"),
            ValueLayout.JAVA_INT.withName("depth_tri_vert_count"),
        )

        val OVERLAY_GEN_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("depth_lines_gen"),
            ValueLayout.JAVA_LONG.withName("overlay_lines_gen"),
            ValueLayout.JAVA_LONG.withName("depth_points_gen"),
            ValueLayout.JAVA_LONG.withName("overlay_points_gen"),
            ValueLayout.JAVA_LONG.withName("sym_planes_gen"),
            ValueLayout.JAVA_LONG.withName("depth_tris_gen"),
        )

        val VIEWPORT_STATS_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("frames_submitted"),
            ValueLayout.JAVA_LONG.withName("frames_read_back"),
            ValueLayout.JAVA_LONG.withName("blocking_wait_count"),
            ValueLayout.JAVA_LONG.withName("vbo_bytes_uploaded"),
            ValueLayout.JAVA_LONG.withName("vbo_partial_uploads"),
            ValueLayout.JAVA_LONG.withName("vbo_full_uploads"),
            ValueLayout.JAVA_LONG.withName("ibo_uploads"),
            ValueLayout.JAVA_LONG.withName("overlay_hash_bytes"),
            ValueLayout.JAVA_LONG.withName("overlay_upload_bytes"),
            ValueLayout.JAVA_LONG.withName("overlay_upload_count"),
            ValueLayout.JAVA_LONG.withName("mesh_bg_creates"),
        )
    }
}
