package com.isycat.ditto3d.kernel

import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Panama FFM downcalls for the Edit, Normals, Clean Up, Sculpt, UV, and Rig menu suite
 * exported by `dittomesh` (`include/dittomesh.h`).
 */
class DittoMeshEditMenuNative internal constructor(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    private fun editResultOp(name: String): MethodHandle = downcall(
        name,
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    private fun meshIntOp(name: String): MethodHandle = downcall(
        name,
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    // Normals & Shading
    val dmEditFlipNormals: MethodHandle = editResultOp("dm_edit_flip_normals")
    val dmEditRecalcNormalsOutside: MethodHandle = editResultOp("dm_edit_recalculate_normals_outside")
    val dmNormalsRecalcInside: MethodHandle = editResultOp("dm_normals_recalculate_inside")
    val dmNormalsRecomputeFull: MethodHandle = meshIntOp("dm_normals_recompute_full")
    val dmNormalsWeighted: MethodHandle = downcall(
        "dm_normals_weighted",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmNormalsSmooth: MethodHandle = downcall(
        "dm_normals_smooth",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmNormalsSpherize: MethodHandle = downcall(
        "dm_normals_spherize",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmShadeFaces: MethodHandle = downcall(
        "dm_shade_faces",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmShadeAutoSmooth: MethodHandle = downcall(
        "dm_shade_auto_smooth",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditMarkSharpByAngle: MethodHandle = downcall(
        "dm_edit_mark_sharp_by_angle",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )

    // Mesh, Clean Up, Vertex, Edge & Face Edit Ops
    val dmCleanDeleteLoose: MethodHandle = editResultOp("dm_clean_delete_loose")
    val dmCleanMakePlanarFaces: MethodHandle = downcall(
        "dm_clean_make_planar_faces",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditMergeByDistance: MethodHandle = downcall(
        "dm_edit_merge_vertices_by_distance",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmMeshMergeAtCenter: MethodHandle = editResultOp("dm_mesh_merge_at_center")
    val dmEditLimitedDissolve: MethodHandle = downcall(
        "dm_edit_limited_dissolve",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditFillHoles: MethodHandle = downcall(
        "dm_edit_fill_holes",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMeshSplitSelection: MethodHandle = editResultOp("dm_mesh_split_selection")
    val dmEditSymmetrize: MethodHandle = downcall(
        "dm_edit_symmetrize",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditSymmetrizeEx: MethodHandle = downcall(
        "dm_edit_symmetrize_ex",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMeshSnapToSymmetry: MethodHandle = downcall(
        "dm_mesh_snap_to_symmetry",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshSnapToSymmetryEx: MethodHandle = downcall(
        "dm_mesh_snap_to_symmetry_ex",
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
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditConvexHull: MethodHandle = editResultOp("dm_edit_convex_hull")
    val dmMeshSetOrigin: MethodHandle = downcall(
        "dm_mesh_set_origin",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMeshApplyTransform: MethodHandle = meshIntOp("dm_mesh_apply_transform")
    val dmEditTriangulateFaces: MethodHandle = downcall(
        "dm_edit_triangulate_faces",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditTrisToQuads: MethodHandle = downcall(
        "dm_edit_tris_to_quads",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmFaceBeautifyFill: MethodHandle = downcall(
        "dm_face_beautify_fill",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditPokeSelectedFaces: MethodHandle = downcall(
        "dm_edit_poke_selected_faces",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditWireframeFaces: MethodHandle = downcall(
        "dm_edit_wireframe_faces",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditMakeFace: MethodHandle = editResultOp("dm_edit_make_face")
    val dmEditGridFill: MethodHandle = downcall(
        "dm_edit_grid_fill",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditExtrudeIndividual: MethodHandle = downcall(
        "dm_edit_extrude_individual_faces",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditExtrudeManifold: MethodHandle = downcall(
        "dm_edit_extrude_manifold",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditBevelSelectedVertices: MethodHandle = downcall(
        "dm_edit_bevel_selected_vertices",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditEdgeSplitSelected: MethodHandle = editResultOp("dm_edit_edge_split_selected")
    val dmEdgeUnsubdivide: MethodHandle = downcall(
        "dm_edge_unsubdivide",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditShrinkFatten: MethodHandle = downcall(
        "dm_edit_shrink_fatten",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditLaplacianSmooth: MethodHandle = downcall(
        "dm_edit_laplacian_smooth",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditSelectBoundaryEdges: MethodHandle = meshIntOp("dm_edit_select_boundary_edges")
    val dmSelectByTrait: MethodHandle = downcall(
        "dm_select_by_trait",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSelectCheckerDeselect: MethodHandle = downcall(
        "dm_select_checker_deselect",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSelectMirror: MethodHandle = downcall(
        "dm_select_mirror",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )

    // Sculpt Extended (Masks, Face Sets, Mesh Filter, Multires)
    val dmSculptMaskSharpen: MethodHandle = downcall(
        "dm_sculpt_mask_sharpen",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmSculptMaskByNormal: MethodHandle = downcall(
        "dm_sculpt_mask_by_normal",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptMaskSlice: MethodHandle = downcall(
        "dm_sculpt_mask_slice",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmSculptMeshFilter: MethodHandle = downcall(
        "dm_sculpt_mesh_filter",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSculptSetAutoMask: MethodHandle = downcall(
        "dm_sculpt_set_auto_mask",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmSculptGetAutoMask: MethodHandle = meshIntOp("dm_sculpt_get_auto_mask")
    val dmSculptColorFilter: MethodHandle = downcall(
        "dm_sculpt_color_filter",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMeshTransferData: MethodHandle = downcall(
        "dm_mesh_transfer_data",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptFaceSetInitLoose: MethodHandle = meshIntOp("dm_sculpt_face_set_init_loose")
    val dmSculptFaceSetFromMasked: MethodHandle = downcall(
        "dm_sculpt_face_set_from_masked",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSculptVisibilityRevealAll: MethodHandle = meshIntOp("dm_sculpt_visibility_reveal_all")
    val dmMultiresAddLevel: MethodHandle = meshIntOp("dm_multires_add_level")
    val dmMultiresSwitchLevel: MethodHandle = downcall(
        "dm_multires_switch_level",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMultiresLevelCount: MethodHandle = meshIntOp("dm_multires_level_count")
    val dmMultiresActiveLevel: MethodHandle = meshIntOp("dm_multires_active_level")
    val dmMultiresConformBase: MethodHandle = meshIntOp("dm_multires_conform_base")
    val dmMultiresApplyBase: MethodHandle = meshIntOp("dm_multires_apply_base")
    val dmMultiresRebuildSubdivisions: MethodHandle = downcall(
        "dm_multires_rebuild_subdivisions",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )

    // Shape Keys / Blendshapes
    val dmShapekeyCaptureBasis: MethodHandle = meshIntOp("dm_shapekey_capture_basis")
    val dmShapekeyResetToBasis: MethodHandle = meshIntOp("dm_shapekey_reset_to_basis")
    val dmShapekeyCount: MethodHandle = meshIntOp("dm_shapekey_count")
    val dmShapekeyAddFromCurrent: MethodHandle = downcall(
        "dm_shapekey_add_from_current",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmShapekeySetWeight: MethodHandle = downcall(
        "dm_shapekey_set_weight",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmShapekeyEvaluate: MethodHandle = meshIntOp("dm_shapekey_evaluate")
    val dmShapekeySetMuted: MethodHandle = downcall(
        "dm_shapekey_set_muted",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmShapekeyRemove: MethodHandle = downcall(
        "dm_shapekey_remove",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmShapekeyBakeMix: MethodHandle = downcall(
        "dm_shapekey_bake_mix",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmShapekeyGetInfo: MethodHandle = downcall(
        "dm_shapekey_get_info",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )

    // UV Extended
    val dmUvUnwrapLscm: MethodHandle = downcall(
        "dm_uv_unwrap_lscm",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmUvLightmapPack: MethodHandle = downcall(
        "dm_uv_lightmap_pack",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmUvSeamsFromIslands: MethodHandle = meshIntOp("dm_uv_seams_from_islands")
    val dmUvAverageIslandsScale: MethodHandle = meshIntOp("dm_uv_average_islands_scale")
    val dmUvRelax: MethodHandle = downcall(
        "dm_uv_relax",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmUvRandomizeIslands: MethodHandle = downcall(
        "dm_uv_randomize_islands",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )

    // Rig & Weights Extended
    val dmSkeletonSubdivideBone: MethodHandle = downcall(
        "dm_skeleton_subdivide_bone",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_SHORT, ValueLayout.JAVA_INT),
    )
    val dmSkeletonSymmetrizeX: MethodHandle = downcall(
        "dm_skeleton_symmetrize_x",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmSkeletonRecalcRoll: MethodHandle = downcall(
        "dm_skeleton_recalculate_roll",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSkeletonComputeEnvelopeWeights: MethodHandle = downcall(
        "dm_skeleton_compute_envelope_weights",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmWeightNormalizeAll: MethodHandle = downcall(
        "dm_weight_normalize_all",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmWeightClearGroup: MethodHandle = downcall(
        "dm_weight_clear_group",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_SHORT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmWeightSmooth: MethodHandle = downcall(
        "dm_weight_smooth",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_SHORT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmWeightLimitTotal: MethodHandle = downcall(
        "dm_weight_limit_total",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
}
