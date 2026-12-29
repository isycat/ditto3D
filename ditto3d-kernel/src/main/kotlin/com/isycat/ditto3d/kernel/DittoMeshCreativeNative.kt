package com.isycat.ditto3d.kernel

import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Extended Panama FFM handles for UV, PBR material layer stacks, skeletons, geometry node graphs,
 * and non-destructive remesh/modeling operations.
 */
class DittoMeshCreativeNative internal constructor(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    // Remesh & Edit modifiers
    val dmModifierApplyWithStacks: MethodHandle = downcall(
        "dm_modifier_apply_with_stacks",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )

    val dmMatStackClone: MethodHandle =
        downcall("dm_mat_stack_clone", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS))

    val dmMeshDynameshWithStacks: MethodHandle = downcall(
        "dm_mesh_dynamesh_with_stacks",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmMeshDecimateQem: MethodHandle = downcall(
        "dm_mesh_decimate_qem",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditBevelSelectedEdges: MethodHandle = downcall(
        "dm_edit_bevel_selected_edges",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditInsetSelectedFaces: MethodHandle = downcall(
        "dm_edit_inset_selected_faces",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditSolidify: MethodHandle = downcall(
        "dm_edit_solidify",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditMirror: MethodHandle = downcall(
        "dm_edit_mirror",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditSmoothVertices: MethodHandle = downcall(
        "dm_edit_smooth_vertices",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )

    // UV Engine
    val dmUvAutoSeams: MethodHandle = downcall(
        "dm_uv_auto_seams",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmUvUnwrapSlim: MethodHandle = downcall(
        "dm_uv_unwrap_slim",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmUvUnwrapPelt: MethodHandle = downcall(
        "dm_uv_unwrap_pelt",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmUvSmartProject: MethodHandle = downcall(
        "dm_uv_smart_project",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmUvPackUdim: MethodHandle = downcall(
        "dm_uv_pack_udim",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmUvProjectBox: MethodHandle = downcall(
        "dm_uv_project_box",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmUvProjectCylindrical: MethodHandle = downcall(
        "dm_uv_project_cylindrical",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmUvProjectSpherical: MethodHandle = downcall(
        "dm_uv_project_spherical",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmUvReset: MethodHandle = downcall(
        "dm_uv_reset",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmUvMarkSelectedSeams: MethodHandle = downcall(
        "dm_uv_mark_selected_seams",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmUvSelectIslandElements: MethodHandle = downcall(
        "dm_uv_select_island_elements",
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
    val dmUvSelectElementsBox: MethodHandle = downcall(
        "dm_uv_select_elements_box",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmUvTransformSelected: MethodHandle = downcall(
        "dm_uv_transform_selected",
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
    val dmUvOrientSelected: MethodHandle = downcall(
        "dm_uv_orient_selected",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    // Material Layer Stack
    val dmMatStackSerialize by lazy {
        downcall("dm_mat_stack_serialize", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS))
    }
    val dmMatStackDeserialize by lazy {
        downcall(
            "dm_mat_stack_deserialize",
            FunctionDescriptor.of(
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_LONG,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_LONG,
            ),
        )
    }

    val dmMatStackCreate: MethodHandle = downcall(
        "dm_mat_stack_create",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT),
    )
    val dmMatStackDestroy: MethodHandle = downcall(
        "dm_mat_stack_destroy",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS),
    )
    val dmMatStackAddFillLayer: MethodHandle = downcall(
        "dm_mat_stack_add_fill_layer",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMatStackAddPaintLayer: MethodHandle = downcall(
        "dm_mat_stack_add_paint_layer",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMatStackSetLayerProps: MethodHandle = downcall(
        "dm_mat_stack_set_layer_props",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackBakeVertexColors: MethodHandle = downcall(
        "dm_mat_stack_bake_vertex_colors",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackSyncUvGutter: MethodHandle = downcall(
        "dm_mat_stack_sync_uv_gutter",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmMatStackUdimGrid: MethodHandle = downcall(
        "dm_mat_stack_udim_grid",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmMatStackBakeMissingMeshMaps: MethodHandle = downcall(
        "dm_mat_stack_bake_missing_mesh_maps",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackBakeFaceGroups: MethodHandle = downcall(
        "dm_mat_stack_bake_face_groups",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMatStackBakeMeshMaps: MethodHandle = downcall(
        "dm_mat_stack_bake_mesh_maps",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackBakeFromHighpoly: MethodHandle = downcall(
        "dm_mat_stack_bake_from_highpoly",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackBakeMatched: MethodHandle = downcall(
        "dm_mat_stack_bake_matched",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackBakeMatchedWithCage: MethodHandle by lazy {
        downcall(
            "dm_mat_stack_bake_matched_with_cage",
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_LONG,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_FLOAT,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT,
            ),
        )
    }
    val dmMatStackSetNormalFlipGreen: MethodHandle = downcall(
        "dm_mat_stack_set_normal_flip_green",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmMatStackBakedHeightRange: MethodHandle = downcall(
        "dm_mat_stack_baked_height_range",
        FunctionDescriptor.of(ValueLayout.JAVA_FLOAT, ValueLayout.ADDRESS),
    )
    val dmMatStackGlowStrength: MethodHandle = downcall(
        "dm_mat_stack_glow_strength",
        FunctionDescriptor.of(ValueLayout.JAVA_FLOAT, ValueLayout.ADDRESS),
    )
    val dmMatStackHasBakedMap: MethodHandle = downcall(
        "dm_mat_stack_has_baked_map",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmMatStackEvaluateDirty: MethodHandle = downcall(
        "dm_mat_stack_evaluate_dirty",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMatStackChannelPtr: MethodHandle = downcall(
        "dm_mat_stack_channel_ptr",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )

    // Skeleton & Skinning
    val dmSkeletonCreate: MethodHandle = downcall("dm_skeleton_create", FunctionDescriptor.of(ValueLayout.ADDRESS))
    val dmSkeletonDuplicate: MethodHandle =
        downcall("dm_skeleton_duplicate", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS))
    val dmSkeletonDestroy: MethodHandle = downcall("dm_skeleton_destroy", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
    val dmSkeletonAddBone: MethodHandle = downcall(
        "dm_skeleton_add_bone",
        FunctionDescriptor.of(
            ValueLayout.JAVA_SHORT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSkeletonSetPoseTrs: MethodHandle = downcall(
        "dm_skeleton_set_pose_trs",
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
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSkeletonComputeHeatWeights: MethodHandle = downcall(
        "dm_skeleton_compute_heat_weights",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmSkeletonEvaluateAndSkin: MethodHandle = downcall(
        "dm_skeleton_evaluate_and_skin",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )

    // Geometry Node Graph DAG
    val dmGeoGraphCreate: MethodHandle = downcall("dm_geo_graph_create", FunctionDescriptor.of(ValueLayout.ADDRESS))
    val dmGeoGraphDestroy: MethodHandle = downcall("dm_geo_graph_destroy", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
    val dmGeoGraphAddCube: MethodHandle =
        downcall("dm_geo_graph_add_cube", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_FLOAT))
    val dmGeoGraphAddIcosphere: MethodHandle = downcall(
        "dm_geo_graph_add_icosphere",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_INT),
    )
    val dmGeoGraphAddCurveHelix: MethodHandle = downcall(
        "dm_geo_graph_add_curve_helix",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGeoGraphAddCurveToMesh: MethodHandle = downcall(
        "dm_geo_graph_add_curve_to_mesh",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGeoGraphAddSetPositionNoise: MethodHandle = downcall(
        "dm_geo_graph_add_set_position_noise",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGeoGraphAddDistributePoints: MethodHandle = downcall(
        "dm_geo_graph_add_distribute_points",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGeoGraphAddInstanceOnPoints: MethodHandle = downcall(
        "dm_geo_graph_add_instance_on_points",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmGeoGraphSetOutput: MethodHandle = downcall(
        "dm_geo_graph_set_output",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmGeoGraphEvaluateIntoScene: MethodHandle = downcall(
        "dm_geo_graph_evaluate_into_scene",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmGeoGraphEvalBytecode: MethodHandle = downcall(
        "dm_geo_graph_eval_bytecode",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
}
