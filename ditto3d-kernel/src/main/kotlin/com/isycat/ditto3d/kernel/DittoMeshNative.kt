package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.file.Path

/**
 * Zero-copy Java 25 Panama FFM bindings for `dittomesh` (`include/dittomesh.h`).
 */
class DittoMeshNative(libraryPath: Path) : AutoCloseable {
    // Load the native DLL into Arena.global() so Rayon's process-wide thread pool never jumps into
    // an unloaded library image after closing a scene tab.
    private val linker: Linker = Linker.nativeLinker()
    private val lookup: SymbolLookup = SymbolLookup.libraryLookup(libraryPath, Arena.global())

    val creative: DittoMeshCreativeNative = DittoMeshCreativeNative(linker, lookup)
    val surface: DittoMeshSurfaceNative = DittoMeshSurfaceNative(linker, lookup)
    val ops: DittoMeshPaintEditNative = DittoMeshPaintEditNative(linker, lookup)
    val menus: DittoMeshEditMenuNative = DittoMeshEditMenuNative(linker, lookup)
    val round2: DittoMeshRound2Native = DittoMeshRound2Native(linker, lookup)
    val round3: DittoMeshRound3Native = DittoMeshRound3Native(linker, lookup)
    val parity: DittoMeshParityNative = DittoMeshParityNative(linker, lookup)
    val udimFaceGroup: DittoMeshUdimFaceGroupNative = DittoMeshUdimFaceGroupNative(linker, lookup)
    val gpu: DittoMeshGpuNative = DittoMeshGpuNative(linker, lookup)
    val retopo: DittoMeshRetopoNative = DittoMeshRetopoNative(linker, lookup)
    val modeling: DittoMeshModelingNative = DittoMeshModelingNative(linker, lookup)
    val sculptToolkit: DittoMeshSculptToolkitNative = DittoMeshSculptToolkitNative(linker, lookup)
    val curves: DittoMeshCurvesNative = DittoMeshCurvesNative(linker, lookup)
    val production: DittoMeshProductionNative = DittoMeshProductionNative(linker, lookup)
    val paintDepth: DittoMeshPaintDepthNative = DittoMeshPaintDepthNative(linker, lookup)
    internal val selectBool: DittoMeshSelectBoolNative = DittoMeshSelectBoolNative(linker, lookup)

    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    // Lifecycle & scene
    val dmAbiVersion: MethodHandle = downcall("dm_abi_version", FunctionDescriptor.of(ValueLayout.JAVA_INT))
    val dmSceneCreate: MethodHandle = downcall("dm_scene_create", FunctionDescriptor.of(ValueLayout.ADDRESS))
    val dmSceneDestroy: MethodHandle = downcall("dm_scene_destroy", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
    val dmSceneMeshCount: MethodHandle = downcall("dm_scene_mesh_count", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
    val dmSceneMeshIds: MethodHandle = downcall(
        "dm_scene_mesh_ids",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
    )
    val dmSceneRemoveMesh: MethodHandle = downcall(
        "dm_scene_remove_mesh",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmSceneDuplicateMesh: MethodHandle = downcall(
        "dm_scene_duplicate_mesh",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )

    // Primitives
    val dmMeshCreateCube: MethodHandle = downcall(
        "dm_mesh_create_cube",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_FLOAT),
    )
    val dmMeshCreateSculptGrid: MethodHandle = downcall(
        "dm_mesh_create_sculpt_grid",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshCreateIcosphere: MethodHandle = downcall(
        "dm_mesh_create_icosphere",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_INT),
    )
    val dmMeshCreateUvSphere: MethodHandle = downcall(
        "dm_mesh_create_uv_sphere",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshCreateQuadSphere: MethodHandle = downcall(
        "dm_mesh_create_quad_sphere",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshCreateCylinder: MethodHandle = downcall(
        "dm_mesh_create_cylinder",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshCreateTorus: MethodHandle = downcall(
        "dm_mesh_create_torus",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshCreateFromTriangles: MethodHandle = downcall(
        "dm_mesh_create_from_triangles",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )

    // Transform, visibility, mode & render views
    val dmMeshSetMode: MethodHandle = downcall(
        "dm_mesh_set_mode",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMeshSetTransform: MethodHandle = downcall(
        "dm_mesh_set_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshGetTransform: MethodHandle = downcall(
        "dm_mesh_get_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshSetVisible: MethodHandle = downcall(
        "dm_mesh_set_visible",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmMeshSyncRenderView: MethodHandle = downcall(
        "dm_mesh_sync_render_view",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshClearGpuDirtyRanges: MethodHandle = downcall(
        "dm_mesh_clear_gpu_dirty_ranges",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshSyncEditOverlay: MethodHandle = downcall(
        "dm_mesh_sync_edit_overlay",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshBeginEdit: MethodHandle = downcall(
        "dm_mesh_begin_edit",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshEndEdit: MethodHandle = downcall(
        "dm_mesh_end_edit",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshHistoryPosition: MethodHandle = downcall(
        "dm_mesh_history_position",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshSeekHistory: MethodHandle = downcall(
        "dm_mesh_seek_history",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG),
    )
    val dmMeshCancelHistory: MethodHandle = downcall(
        "dm_mesh_cancel_history",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG),
    )

    // Picking & selection
    val dmSceneRaycast: MethodHandle = downcall(
        "dm_scene_raycast",
        FunctionDescriptor.of(
            SCENE_RAY_HIT_LAYOUT,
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
    val dmSceneRaycastAll: MethodHandle = downcall(
        "dm_scene_raycast_all",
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
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshRaycast: MethodHandle = downcall(
        "dm_mesh_raycast",
        FunctionDescriptor.of(
            RAY_HIT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSelectBoxNdc: MethodHandle = downcall(
        "dm_select_box_ndc",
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
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSelectCircleNdc: MethodHandle = downcall(
        "dm_select_circle_ndc",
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
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmSelectLassoNdc: MethodHandle = downcall(
        "dm_select_lasso_ndc",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmEditSelectAll: MethodHandle = downcall(
        "dm_edit_select_all",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditClearSelection: MethodHandle = downcall(
        "dm_edit_clear_selection",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditSetSelected: MethodHandle = downcall(
        "dm_edit_set_selected",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
        ),
    )

    // Interactive edit transform & modeling ops
    val dmEditBeginTransform: MethodHandle = downcall(
        "dm_edit_begin_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmEditUpdateTransform: MethodHandle = downcall(
        "dm_edit_update_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmEditEndTransform: MethodHandle = downcall(
        "dm_edit_end_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmEditCancelTransform: MethodHandle = downcall(
        "dm_edit_cancel_transform",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmEditSubdivideCatmullClark: MethodHandle = downcall(
        "dm_edit_subdivide_catmull_clark",
        FunctionDescriptor.of(EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditSubdivideSimple: MethodHandle = downcall(
        "dm_edit_subdivide_simple",
        FunctionDescriptor.of(EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )
    val dmEditInsetSelectedFaces: MethodHandle = downcall(
        "dm_edit_inset_selected_faces",
        FunctionDescriptor.of(
            EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditBevelSelectedEdges: MethodHandle = downcall(
        "dm_edit_bevel_selected_edges",
        FunctionDescriptor.of(EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )
    val dmEditDeleteSelectedFaces: MethodHandle = downcall(
        "dm_edit_delete_selected_faces",
        FunctionDescriptor.of(EDIT_RESULT_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmEditTranslateSelected: MethodHandle = downcall(
        "dm_edit_translate_selected",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmEditExtrudeSelectedFaces: MethodHandle = downcall(
        "dm_edit_extrude_selected_faces",
        FunctionDescriptor.of(
            EDIT_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )

    // Sculpting
    val dmSculptBeginStroke: MethodHandle = downcall(
        "dm_sculpt_begin_stroke",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptSetSymmetryOrigin: MethodHandle = downcall(
        "dm_sculpt_set_symmetry_origin",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptSetFalloffHardness: MethodHandle = downcall(
        "dm_sculpt_set_falloff_hardness",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptDab: MethodHandle = downcall(
        "dm_sculpt_dab",
        FunctionDescriptor.of(
            DAB_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmSculptStrokeTo: MethodHandle = downcall(
        "dm_sculpt_stroke_to",
        FunctionDescriptor.of(
            DAB_RESULT_LAYOUT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_FLOAT,
        ),
    )
    val dmSculptEndStroke: MethodHandle = downcall(
        "dm_sculpt_end_stroke",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshDyntopoRefine: MethodHandle = downcall(
        "dm_mesh_dyntopo_refine",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_FLOAT,
        ),
    )

    // Interchange & CAD provenance bridge
    val dmBytesFree: MethodHandle = downcall(
        "dm_bytes_free",
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshImportObj: MethodHandle = downcall(
        "dm_mesh_import_obj",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshImportStl: MethodHandle = downcall(
        "dm_mesh_import_stl",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG),
    )
    val dmMeshExportStl: MethodHandle = downcall(
        "dm_mesh_export_stl",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshExport3mf: MethodHandle = downcall(
        "dm_mesh_export_3mf",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_FLOAT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmMeshExport3mfWithStacks: MethodHandle = downcall(
        "dm_mesh_export_3mf_with_stacks",
        FunctionDescriptor.of(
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
            ValueLayout.ADDRESS,
        ),
    )
    val dmIoImportGlbScene: MethodHandle = downcall(
        "dm_io_import_glb_scene",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmIoExportGlbSceneWithStacks: MethodHandle = downcall(
        "dm_io_export_glb_scene_with_stacks",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmIoExportMaterialFile: MethodHandle = downcall(
        "dm_io_export_material_file",
        FunctionDescriptor.of(
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
        ),
    )
    val dmIoImportFbxAuto: MethodHandle = downcall(
        "dm_io_import_fbx_auto",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmIoExportFbxBinary: MethodHandle = downcall(
        "dm_io_export_fbx_binary",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmIoImportUsda: MethodHandle = downcall(
        "dm_io_import_usda",
        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )
    val dmMeshSplitImportedParts: MethodHandle = downcall(
        "dm_mesh_split_imported_parts",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
        ),
    )
    val dmIoExportUsda: MethodHandle = downcall(
        "dm_io_export_usda",
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
    )
    val dmCadIngestTessellation: MethodHandle = downcall(
        "dm_cad_ingest_tessellation",
        FunctionDescriptor.of(
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )
    val dmMeshSetCornerColors: MethodHandle = downcall(
        "dm_mesh_set_corner_colors",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT,
        ),
    )

    override fun close() = Unit

    companion object {
        const val MOONSHINE_VERTEX_BYTES: Long = 48L
        private val cache = java.util.concurrent.ConcurrentHashMap<Path, DittoMeshNative>()

        fun shared(libraryPath: Path): DittoMeshNative =
            cache.computeIfAbsent(libraryPath.toAbsolutePath().normalize()) { DittoMeshNative(it) }

        val BRUSH_PARAMS_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("kind"),
            ValueLayout.JAVA_INT.withName("falloff"),
            ValueLayout.JAVA_FLOAT.withName("radius"),
            ValueLayout.JAVA_FLOAT.withName("strength"),
            ValueLayout.JAVA_FLOAT.withName("secondary"),
            ValueLayout.JAVA_INT.withName("invert"),
            ValueLayout.JAVA_INT.withName("symmetry"),
            ValueLayout.JAVA_INT.withName("radial_x"),
            ValueLayout.JAVA_INT.withName("radial_y"),
            ValueLayout.JAVA_INT.withName("radial_z"),
        )

        val DAB_RESULT_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("touched_leaves"),
            ValueLayout.JAVA_INT.withName("modified_vertices"),
        )

        val EDIT_RESULT_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("vert_count"),
            ValueLayout.JAVA_INT.withName("edge_count"),
            ValueLayout.JAVA_INT.withName("face_count"),
            ValueLayout.JAVA_INT.withName("tri_count"),
        )

        val RAY_HIT_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_FLOAT.withName("t"),
            ValueLayout.JAVA_FLOAT.withName("u"),
            ValueLayout.JAVA_FLOAT.withName("v"),
            ValueLayout.JAVA_INT.withName("tri_index"),
            ValueLayout.JAVA_INT.withName("face_index"),
            ValueLayout.JAVA_INT.withName("hit"),
            ValueLayout.JAVA_FLOAT.withName("pos_x"),
            ValueLayout.JAVA_FLOAT.withName("pos_y"),
            ValueLayout.JAVA_FLOAT.withName("pos_z"),
            ValueLayout.JAVA_FLOAT.withName("norm_x"),
            ValueLayout.JAVA_FLOAT.withName("norm_y"),
            ValueLayout.JAVA_FLOAT.withName("norm_z"),
        )

        val RENDER_VIEW_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.ADDRESS.withName("px"),
            ValueLayout.ADDRESS.withName("py"),
            ValueLayout.ADDRESS.withName("pz"),
            ValueLayout.ADDRESS.withName("nx"),
            ValueLayout.ADDRESS.withName("ny"),
            ValueLayout.ADDRESS.withName("nz"),
            ValueLayout.ADDRESS.withName("tri_indices"),
            ValueLayout.ADDRESS.withName("moonshine_vertices"),
            ValueLayout.ADDRESS.withName("dirty_ranges"),
            ValueLayout.JAVA_INT.withName("vertex_count"),
            ValueLayout.JAVA_INT.withName("tri_count"),
            ValueLayout.JAVA_INT.withName("dirty_range_count"),
            ValueLayout.JAVA_INT.withName("_pad"),
            ValueLayout.JAVA_LONG.withName("geometry_generation"),
            ValueLayout.JAVA_LONG.withName("topology_generation"),
            ValueLayout.JAVA_LONG.withName("attribute_generation"),
        )

        val SCENE_RAY_HIT_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("mesh_id"),
            RAY_HIT_LAYOUT.withName("hit"),
        )

        val EDIT_OVERLAY_VIEW_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.ADDRESS.withName("edge_pairs"),
            ValueLayout.ADDRESS.withName("edge_flags"),
            ValueLayout.JAVA_INT.withName("edge_count"),
            ValueLayout.JAVA_INT.withName("_pad0"),
            ValueLayout.ADDRESS.withName("vert_select_words"),
            ValueLayout.JAVA_INT.withName("vert_select_word_count"),
            ValueLayout.JAVA_INT.withName("face_select_word_count"),
            ValueLayout.ADDRESS.withName("face_select_words"),
            ValueLayout.ADDRESS.withName("uv0_xy"),
            ValueLayout.ADDRESS.withName("color0_rgba"),
            ValueLayout.ADDRESS.withName("sculpt_mask"),
            ValueLayout.ADDRESS.withName("face_set"),
            ValueLayout.JAVA_INT.withName("vertex_count"),
            ValueLayout.JAVA_INT.withName("face_count"),
        )
    }
}
