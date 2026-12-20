package com.isycat.ditto3d.kernel

import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Panama FFM downcalls for Extended modeling, sculpting, UV, and material operations:
 * Loop Cut, Edge Slide, Offset Edge Loop, Rip, Bisect, Proportional Edit, Profiled Bevel,
 * Edge Ring / Coplanar / Faces-by-Sides Selection, Sculpt Mask Extract, Alpha Stencils,
 * Sculpt Layers, UV Follow Active Quads, 2D UV Sculpt, Per-Channel Paint Overrides, and HDR EXR Export.
 */
class DittoMeshRound2Native internal constructor(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    val dmEditLoopCutMulti: MethodHandle = downcall(
        "dm_edit_loop_cut_multi",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditEdgeSlide: MethodHandle = downcall(
        "dm_edit_edge_slide",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditOffsetEdgeLoopSlide: MethodHandle = downcall(
        "dm_edit_offset_edge_loop_slide",
        FunctionDescriptor.of(DittoMeshNative.EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditRipSelectedVertices: MethodHandle = downcall(
        "dm_edit_rip_selected_vertices",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditBisectPlane: MethodHandle = downcall(
        "dm_edit_bisect_plane",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditProportionalTranslate: MethodHandle = downcall(
        "dm_edit_proportional_translate",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditBevelEdgesProfile: MethodHandle = downcall(
        "dm_edit_bevel_edges_profile",
        FunctionDescriptor.of(
            DittoMeshNative.EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditSelectEdgeRing: MethodHandle = downcall(
        "dm_edit_select_edge_ring",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditSelectCoplanarFaces: MethodHandle = downcall(
        "dm_edit_select_coplanar_faces",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditSelectFacesBySides: MethodHandle = downcall(
        "dm_edit_select_faces_by_sides",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )

    val dmSculptMaskExtract: MethodHandle = downcall(
        "dm_sculpt_mask_extract",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptSetAlphaStencil: MethodHandle = downcall(
        "dm_sculpt_set_alpha_stencil",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSculptLayerAdd: MethodHandle = downcall(
        "dm_sculpt_layer_add",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmSculptLayerRecordActive: MethodHandle = downcall(
        "dm_sculpt_layer_record_active",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSculptLayerSetStrength: MethodHandle = downcall(
        "dm_sculpt_layer_set_strength",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptLayerEvaluate: MethodHandle = downcall(
        "dm_sculpt_layer_evaluate",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    val dmUvFollowActiveQuads: MethodHandle = downcall(
        "dm_uv_follow_active_quads",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmUvSculptDab: MethodHandle = downcall(
        "dm_uv_sculpt_dab",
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
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )

    val dmMatStackSetChannelOverride: MethodHandle = downcall(
        "dm_mat_stack_set_channel_override",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmMatStackExportExr: MethodHandle = downcall(
        "dm_mat_stack_export_exr",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
    )
    val dmMatStackExportMtlx: MethodHandle = downcall(
        "dm_mat_stack_export_mtlx",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmMatStackPackCustomChannel: MethodHandle = downcall(
        "dm_mat_stack_pack_custom_channel_argb_flipped",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackPackOpenPbrLobes: MethodHandle = downcall(
        "dm_mat_stack_pack_openpbr_lobes_argb_flipped",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMatStackSetFillCustomChannel: MethodHandle = downcall(
        "dm_mat_stack_set_fill_custom_channel",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
}
