package com.isycat.ditto3d.kernel

import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Panama FFM bindings for `dittomesh` 8467ac4+ APIs: seam-split surface rendering, multi-material
 * slots, seam-clean 2D UV overlay, native PNG decode, whole-scene `.d3d`, diagnostics, modifiers,
 * skeleton/NLA inspection, material stack inspection, undo labels, and NDC element picking.
 */
class DittoMeshSurfaceNative internal constructor(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    // Diagnostics & errors
    val dmLastErrorLen: MethodHandle = downcall("dm_last_error_len", FunctionDescriptor.of(ValueLayout.JAVA_INT))
    val dmLastErrorCopy: MethodHandle = downcall(
        "dm_last_error_copy",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )

    // Seam-split surface render, materials, UV overlay & mesh metadata
    val dmMeshSyncSurfaceRenderView: MethodHandle = downcall(
        "dm_mesh_sync_surface_render_view",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshSurfaceConsumeDirtyRanges: MethodHandle = downcall(
        "dm_mesh_surface_consume_dirty_ranges",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshTriToFace: MethodHandle = downcall(
        "dm_mesh_tri_to_face",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshHasUvs: MethodHandle = downcall(
        "dm_mesh_has_uvs",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshSyncUvOverlay: MethodHandle = downcall(
        "dm_mesh_sync_uv_overlay",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshMaterialCount: MethodHandle = downcall(
        "dm_mesh_material_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshMaterialName: MethodHandle = downcall(
        "dm_mesh_material_name",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshMaterialHidesBacks: MethodHandle = downcall(
        "dm_mesh_material_hides_backs",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMeshSetMaterialHidesBacks: MethodHandle = downcall(
        "dm_mesh_set_material_hides_backs",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshImportedMaterial: MethodHandle = downcall(
        "dm_mesh_imported_material",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMeshImportedPicture: MethodHandle = downcall(
        "dm_mesh_imported_picture",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMeshImportedPictureName: MethodHandle = downcall(
        "dm_mesh_imported_picture_name",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshForgetImportedMaterials: MethodHandle = downcall(
        "dm_mesh_forget_imported_materials",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshGetName: MethodHandle = downcall(
        "dm_mesh_get_name",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmMeshSetName: MethodHandle = downcall(
        "dm_mesh_set_name",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshGetBounds: MethodHandle = downcall(
        "dm_mesh_get_bounds",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmMeshAuditStats: MethodHandle = downcall(
        "dm_mesh_audit_stats",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )

    // Fast native PNG decode
    val dmImageDecodePngRgba8: MethodHandle = downcall(
        "dm_image_decode_png_rgba8",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
        ),
    )
    val dmImageDecodePngRgba32f: MethodHandle = downcall(
        "dm_image_decode_png_rgba32f",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
        ),
    )
    val dmFloatsFree: MethodHandle = downcall(
        "dm_floats_free",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    // Undo / Redo inspection & NDC picking & edge marks
    val dmMeshUndoCount: MethodHandle = downcall(
        "dm_mesh_undo_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshRedoCount: MethodHandle = downcall(
        "dm_mesh_redo_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshUndoLabel: MethodHandle = downcall(
        "dm_mesh_undo_label",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshRedoLabel: MethodHandle = downcall(
        "dm_mesh_redo_label",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshPickVertexNdc: MethodHandle = downcall(
        "dm_mesh_pick_vertex_ndc",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMeshPickEdgeNdc: MethodHandle = downcall(
        "dm_mesh_pick_edge_ndc",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMeshElementsUnderNdc: MethodHandle = downcall(
        "dm_mesh_elements_under_ndc",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshEdge: MethodHandle = downcall(
        "dm_mesh_edge",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
        ),
    )

    // Whole-scene .d3d save/open
    val dmSceneExportProject: MethodHandle = downcall(
        "dm_scene_export_project",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmSceneImportProject: MethodHandle = downcall(
        "dm_scene_import_project",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSceneTakeSkeleton: MethodHandle = downcall(
        "dm_scene_take_skeleton",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmMeshGetVisible: MethodHandle = downcall(
        "dm_mesh_get_visible",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSculptLayerCount: MethodHandle = downcall(
        "dm_sculpt_layer_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSculptLayerActive: MethodHandle = downcall(
        "dm_sculpt_layer_active",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSculptLayerGet: MethodHandle = downcall(
        "dm_sculpt_layer_get",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
        ),
    )
    val dmSculptLayerName: MethodHandle = downcall(
        "dm_sculpt_layer_name",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSkeletonBoneCount: MethodHandle = downcall(
        "dm_skeleton_bone_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmSkeletonGetBoneInfo: MethodHandle = downcall(
        "dm_skeleton_get_bone_info",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmSkeletonSetBoneName: MethodHandle = downcall(
        "dm_skeleton_set_bone_name",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmSkeletonPlaceBone: MethodHandle = downcall(
        "dm_skeleton_place_bone",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_SHORT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSkeletonHistoryPosition: MethodHandle = downcall(
        "dm_skeleton_history_position",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmSkeletonApplyPose: MethodHandle = downcall(
        "dm_skeleton_apply_pose",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmSkeletonTransform: MethodHandle = downcall(
        "dm_skeleton_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmSkinTransform: MethodHandle = downcall(
        "dm_skin_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmSkeletonRetireBone: MethodHandle = downcall(
        "dm_skeleton_retire_bone",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_SHORT),
    )
    val dmSkinCaptureRestPose: MethodHandle = downcall(
        "dm_skin_capture_rest_pose",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSkeletonSeekHistory: MethodHandle = downcall(
        "dm_skeleton_seek_history",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSkeletonGetBoneName: MethodHandle = downcall(
        "dm_skeleton_get_bone_name",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmSkeletonClipCount: MethodHandle = downcall(
        "dm_skeleton_clip_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmSkeletonGetClipName: MethodHandle = downcall(
        "dm_skeleton_get_clip_name",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmSkeletonGetClipLength: MethodHandle = downcall(
        "dm_skeleton_get_clip_length",
        FunctionDescriptor.of(ValueLayout.JAVA_FLOAT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmSkeletonEvalWorldBones: MethodHandle = downcall(
        "dm_skeleton_eval_world_bones",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmNlaCreate: MethodHandle = downcall("dm_nla_create", FunctionDescriptor.of(ValueLayout.ADDRESS))
    val dmNlaDestroy: MethodHandle = downcall("dm_nla_destroy", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
    val dmNlaAddTrack: MethodHandle = downcall(
        "dm_nla_add_track",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmNlaAddBoneStrip: MethodHandle = downcall(
        "dm_nla_add_bone_strip",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_SHORT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmNlaApplyToSkeleton: MethodHandle = downcall(
        "dm_nla_apply_to_skeleton",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_FLOAT),
    )

    // Modifier stack
    val dmModifierCount: MethodHandle = downcall(
        "dm_modifier_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmModifierGetInfo: MethodHandle = downcall(
        "dm_modifier_get_info",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmModifierSetEnabled: MethodHandle = downcall(
        "dm_modifier_set_enabled",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT),
    )
    val dmModifierRemove: MethodHandle = downcall(
        "dm_modifier_remove",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmModifierMove: MethodHandle = downcall(
        "dm_modifier_move",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmModifierClear: MethodHandle = downcall(
        "dm_modifier_clear",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmModifierSetSlot: MethodHandle = downcall(
        "dm_modifier_set_slot",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmModifierApplyAt: MethodHandle = downcall(
        "dm_modifier_apply_at",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmModifierAddSubsurf: MethodHandle = downcall(
        "dm_modifier_add_subsurf",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmModifierAddMirror: MethodHandle = downcall(
        "dm_modifier_add_mirror",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmModifierAddSolidify: MethodHandle = downcall(
        "dm_modifier_add_solidify",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmModifierAddDecimate: MethodHandle = downcall(
        "dm_modifier_add_decimate",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmModifierAddSmooth: MethodHandle = downcall(
        "dm_modifier_add_smooth",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmModifierApplyAll: MethodHandle = downcall(
        "dm_modifier_apply_all",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    // Material Stack inspection & 2D paint/pack
    val dmMatStackLayerCount: MethodHandle = downcall(
        "dm_mat_stack_layer_count",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMatStackLayerInfo: MethodHandle = downcall(
        "dm_mat_stack_layer_info",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackLoadPngIntoPaintLayer: MethodHandle = downcall(
        "dm_mat_stack_load_png_into_paint_layer",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackPaint2dDab: MethodHandle = downcall(
        "dm_mat_stack_paint_2d_dab",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackPackChannelRgba8: MethodHandle = downcall(
        "dm_mat_stack_pack_channel_rgba8",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackDirtyRect: MethodHandle = downcall(
        "dm_mat_stack_dirty_rect",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )

    companion object {
        val SURFACE_RENDER_VIEW_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.ADDRESS.withName("moonshine_vertices"),
            ValueLayout.ADDRESS.withName("tri_indices"),
            ValueLayout.ADDRESS.withName("tri_material_slots"),
            ValueLayout.JAVA_INT.withName("vertex_count"),
            ValueLayout.JAVA_INT.withName("tri_count"),
            ValueLayout.JAVA_INT.withName("material_count"),
            ValueLayout.JAVA_INT.withName("_pad0"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("bounds_min"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("bounds_max"),
            ValueLayout.JAVA_LONG.withName("geometry_generation"),
            ValueLayout.JAVA_LONG.withName("topology_generation"),
            ValueLayout.JAVA_LONG.withName("attribute_generation"),
        )

        val UV_OVERLAY_VIEW_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.ADDRESS.withName("uv_edge_pairs"),
            ValueLayout.ADDRESS.withName("uv_edge_flags"),
            ValueLayout.JAVA_INT.withName("edge_count"),
            ValueLayout.JAVA_INT.withName("_pad0"),
        )

        val MESH_STATS_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("vertex_count"),
            ValueLayout.JAVA_INT.withName("edge_count"),
            ValueLayout.JAVA_INT.withName("face_count"),
            ValueLayout.JAVA_INT.withName("tri_count"),
            ValueLayout.JAVA_INT.withName("boundary_edges"),
            ValueLayout.JAVA_INT.withName("non_manifold_edges"),
            ValueLayout.JAVA_INT.withName("degenerate_tris"),
            ValueLayout.JAVA_INT.withName("is_watertight"),
            ValueLayout.JAVA_FLOAT.withName("surface_area"),
            ValueLayout.JAVA_FLOAT.withName("signed_volume"),
            ValueLayout.JAVA_INT.withName("material_count"),
            ValueLayout.JAVA_INT.withName("_pad0"),
        )

        val BONE_INFO_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("parent"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("head"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("tail"),
            ValueLayout.JAVA_FLOAT.withName("roll"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("pose_location"),
            MemoryLayout.sequenceLayout(4L, ValueLayout.JAVA_FLOAT).withName("pose_rotation"),
            MemoryLayout.sequenceLayout(3L, ValueLayout.JAVA_FLOAT).withName("pose_scale"),
            ValueLayout.JAVA_INT.withName("deform"),
            ValueLayout.JAVA_INT.withName("connected"),
        )
    }
}
