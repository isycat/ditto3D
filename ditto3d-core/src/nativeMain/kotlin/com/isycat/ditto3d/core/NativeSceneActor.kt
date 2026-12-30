@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import cnames.structs.DmScene
import cnames.structs.DmSkeleton
import com.isycat.ditto3d.kernel.FaceGroupInfo
import com.isycat.ditto3d.kernel.MOST_MESHES_ON_RAY
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.MeshOnRay
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRayHit
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.cinterop.DmBoneInfo
import com.isycat.ditto3d.kernel.cinterop.DmEditOverlayView
import com.isycat.ditto3d.kernel.cinterop.DmSurfaceRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_bytes_free
import com.isycat.ditto3d.kernel.cinterop.dm_cad_ingest_tessellation
import com.isycat.ditto3d.kernel.cinterop.dm_edit_begin_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_clear_selection
import com.isycat.ditto3d.kernel.cinterop.dm_edit_end_transform
import com.isycat.ditto3d.kernel.cinterop.dm_edit_mirror
import com.isycat.ditto3d.kernel.cinterop.dm_edit_select_all
import com.isycat.ditto3d.kernel.cinterop.dm_edit_smooth_vertices
import com.isycat.ditto3d.kernel.cinterop.dm_edit_solidify
import com.isycat.ditto3d.kernel.cinterop.dm_edit_subdivide_catmull_clark
import com.isycat.ditto3d.kernel.cinterop.dm_edit_transform_mat4
import com.isycat.ditto3d.kernel.cinterop.dm_edit_translate_selected
import com.isycat.ditto3d.kernel.cinterop.dm_edit_update_transform
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_cube
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_curve_helix
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_curve_to_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_distribute_points
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_instance_on_points
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_add_set_position_noise
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_create
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_eval_bytecode
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_evaluate_into_scene
import com.isycat.ditto3d.kernel.cinterop.dm_geo_graph_set_output
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_fbx_binary
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_glb_scene
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_usda
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_fbx_auto
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_glb_scene
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_usda
import com.isycat.ditto3d.kernel.cinterop.dm_last_error_copy
import com.isycat.ditto3d.kernel.cinterop.dm_last_error_len
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_begin_edit
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_cancel_history
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cylinder
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_sculpt_grid
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_torus
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_uv_sphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_decimate_qem
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_end_edit
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_export_3mf
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_export_stl
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_get_name
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_get_visible
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_history_position
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_import_obj
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_import_stl
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_list_face_groups
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_material_count
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_material_hides_backs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_material_name
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_seek_history
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_corner_colors
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_material_hides_backs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_mode
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_set_visible
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_split_imported_parts
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_edit_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_surface_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_apply_all
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_apply_at
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_clear
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_move
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_remove
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_set_enabled
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_set_slot
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_scene_duplicate_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_scene_enforce_selection_invariant
import com.isycat.ditto3d.kernel.cinterop.dm_scene_import_project
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_count
import com.isycat.ditto3d.kernel.cinterop.dm_scene_mesh_ids
import com.isycat.ditto3d.kernel.cinterop.dm_scene_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_scene_raycast_all
import com.isycat.ditto3d.kernel.cinterop.dm_scene_take_skeleton
import com.isycat.ditto3d.kernel.cinterop.dm_select_convert
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_bone_count
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_get_bone_info
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_get_bone_name
import com.isycat.ditto3d.kernel.cinterop.dm_uv_smart_project
import com.isycat.ditto3d.kernel.cinterop.dm_weight_preview_to_color0
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toLong
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.posix.size_tVar

/**
 * Serialized Kotlin/Native kernel actor owning a statically linked `DmScene` (`libdittomesh.a`).
 * Mirrors `JvmSceneActor` 1:1 with zero JVM dependencies.
 */
class NativeSceneActor :
    AutoCloseable,
    ScenePrimitives,
    SceneFileReader,
    SceneRaycaster {
    override val uv: SceneUvOperations = NativeSceneUvOperations(this)
    override val meshTools: SceneMeshTools = NativeSceneMeshTools(this)
    override val multires: SceneMultiresOperations = NativeMultiresOperations(this)
    override val shapeKeys: SceneShapeKeyOperations = NativeShapeKeyOperations(this)
    override val filters: SceneSculptFilterOperations = NativeSculptFilterOperations(this)
    override val retopo: SceneRetopoOperations = NativeRetopoOperations(this)
    override val modeling: SceneModelingOperations = NativeModelingOperations(this)
    override val sculptToolkit: SceneSculptToolkitOperations = NativeSculptToolkitOperations(this)
    override val organic: SceneOrganicBlockOperations = NativeOrganicBlockOperations(this)
    override val production: SceneProductionOperations = NativeProductionOperations(this)

    private val mutex = Mutex()
    private var scene: CPointer<DmScene>? = null
    private var revisionCounter: Long = 0L

    private var closed = false

    private fun ensureScene(): CPointer<DmScene> {
        if (closed) throw CancellationException("The scene is closed")
        return scene ?: requireNotNull(dm_scene_create()).also { scene = it }
    }

    fun nextRevision(): Long = ++revisionCounter

    suspend fun <T> runOnKernel(block: (CPointer<DmScene>) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) { SceneWork.during { block(ensureScene()) } }
    }

    suspend fun <T> runLatest(ticket: Long, block: (CPointer<DmScene>) -> T): T? {
        if (ticket < revisionCounter) return null
        return mutex.withLock {
            if (ticket < revisionCounter) return@withLock null
            withContext(Dispatchers.IO) { SceneWork.during { block(ensureScene()) } }
        }
    }

    override suspend fun evaluateNodes(preset: String): Long = runOnKernel { sc ->
        val g = requireNotNull(dm_geo_graph_create())
        try {
            val outNode = when (preset) {
                "helix" -> {
                    val c = dm_geo_graph_add_curve_helix(g, HELIX_RADIUS, HELIX_HEIGHT, HELIX_TURNS, HELIX_RES)
                    dm_geo_graph_add_curve_to_mesh(g, c, PIPE_RADIUS, PIPE_SIDES, 1u)
                }
                "scatter" -> {
                    val base = dm_geo_graph_add_icosphere(g, SCATTER_BASE_R, 2u)
                    val pts = dm_geo_graph_add_distribute_points(g, base, SCATTER_COUNT, SCATTER_MIN_DIST, 7u)
                    val inst = dm_geo_graph_add_cube(g, SCATTER_CUBE_SIZE)
                    dm_geo_graph_add_instance_on_points(g, pts, inst, 1u, SCATTER_MIN_SCALE, SCATTER_MAX_SCALE, 1u, 11u)
                }
                else -> {
                    val sph = dm_geo_graph_add_icosphere(g, NOISE_SPHERE_R, 3u)
                    dm_geo_graph_add_set_position_noise(g, sph, NOISE_SCALE, NOISE_AMP, 4u, 42u, 1u)
                }
            }
            dm_geo_graph_set_output(g, outNode)
            dm_geo_graph_evaluate_into_scene(g, sc).toLong()
        } finally {
            dm_geo_graph_destroy(g)
        }
    }

    override suspend fun ingestCadTessellation(
        bodyId: Long,
        positions: FloatArray,
        normals: FloatArray?,
        indices: IntArray,
        cadFaceIds: IntArray,
    ): Long = runOnKernel { sc ->
        val vertCount = positions.size / VEC3_STRIDE
        val triCount = indices.size / VEC3_STRIDE
        if (vertCount <= 0 || triCount <= 0) return@runOnKernel 0L
        positions.usePinned { posPin ->
            indices.usePinned { idxPin ->
                cadFaceIds.usePinned { fidPin ->
                    val runIngest = { normPtr: CPointer<kotlinx.cinterop.FloatVar>? ->
                        dm_cad_ingest_tessellation(
                            sc,
                            bodyId.toULong(),
                            posPin.addressOf(0),
                            normPtr,
                            vertCount.toUInt(),
                            idxPin.addressOf(0).reinterpret(),
                            fidPin.addressOf(0).reinterpret(),
                            triCount.toUInt(),
                        ).toLong()
                    }
                    if (normals != null && normals.size >= positions.size) {
                        normals.usePinned { nPin -> runIngest(nPin.addressOf(0)) }
                    } else {
                        runIngest(null)
                    }
                }
            }
        }
    }

    override suspend fun setTriangleColors(meshId: Long, colors: IntArray): Boolean = runOnKernel { sc ->
        if (colors.isEmpty()) return@runOnKernel false
        cornerColors(colors).usePinned { pin ->
            dm_mesh_set_corner_colors(sc, meshId.toULong(), pin.addressOf(0), (colors.size * CORNERS).toUInt()) != 0
        }
    }

    override suspend fun cube(size: Float) = runOnKernel { dm_mesh_create_cube(it, size).toLong() }

    override suspend fun evaluateGeoGraph(targetMeshId: Long, graph: GeoGraphBytecode): Long = runOnKernel { sc ->
        val count = graph.kinds.size
        if (count == 0) return@runOnKernel 0L
        graph.kinds.usePinned { kPin ->
            graph.in0s.usePinned { i0Pin ->
                graph.in1s.usePinned { i1Pin ->
                    graph.params.usePinned { pPin ->
                        dm_geo_graph_eval_bytecode(
                            sc,
                            targetMeshId.toULong(),
                            count.toUInt(),
                            kPin.addressOf(0).reinterpret(),
                            i0Pin.addressOf(0).reinterpret(),
                            i1Pin.addressOf(0).reinterpret(),
                            pPin.addressOf(0),
                            graph.outputIndex.toUInt(),
                        ).toLong()
                    }
                }
            }
        }
    }
    override suspend fun sphere(radius: Float, segments: Int, rings: Int) =
        runOnKernel { dm_mesh_create_uv_sphere(it, radius, segments.toUInt(), rings.toUInt()).toLong() }
    override suspend fun icosphere(radius: Float, subdivisions: Int) =
        runOnKernel { dm_mesh_create_icosphere(it, radius, subdivisions.toUInt()).toLong() }
    override suspend fun cylinder(radius: Float, depth: Float, vertices: Int, capEnds: Boolean) =
        runOnKernel { dm_mesh_create_cylinder(it, radius, depth, vertices.toUInt(), if (capEnds) 1u else 0u).toLong() }
    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int) =
        runOnKernel { dm_mesh_create_torus(it, major, minor, segments.toUInt(), rings.toUInt()).toLong() }
    override suspend fun grid(width: Float, depth: Float, columns: Int, rows: Int) =
        runOnKernel { dm_mesh_create_sculpt_grid(it, width, depth, columns.toUInt(), rows.toUInt()).toLong() }

    override suspend fun subdivide(meshId: Long, levels: Int) {
        runOnKernel { dm_edit_subdivide_catmull_clark(it, meshId.toULong(), levels.toUInt()) }
    }
    override suspend fun solidify(meshId: Long, thickness: Float, offset: Float) {
        runOnKernel { dm_edit_solidify(it, meshId.toULong(), thickness, offset) }
    }
    override suspend fun mirror(meshId: Long, axis: Int, bisect: Boolean, weld: Float) {
        runOnKernel { dm_edit_mirror(it, meshId.toULong(), axis.toUInt(), if (bisect) 1u else 0u, weld) }
    }
    override suspend fun smooth(meshId: Long, factor: Float, iterations: Int) {
        runOnKernel { dm_edit_smooth_vertices(it, meshId.toULong(), factor, iterations.toUInt()) }
    }
    override suspend fun decimate(meshId: Long, ratio: Float, preserveBoundaries: Boolean) {
        runOnKernel { dm_mesh_decimate_qem(it, meshId.toULong(), ratio, if (preserveBoundaries) 1u else 0u) }
    }

    override suspend fun applyTransform(meshId: Long, matrix: FloatArray, wholeMesh: Boolean, drag: Boolean) {
        runOnKernel { sc ->
            val id = meshId.toULong()
            if (wholeMesh) {
                for (domain in SelectionDomain.entries) dm_edit_clear_selection(sc, id, domain.code.toUInt())
            } else {
                dm_mesh_set_mode(sc, id, MeshMode.Edit.code.toUInt())
            }
            matrix.usePinned { pin ->
                if (drag) {
                    dm_edit_begin_transform(sc, id)
                    dm_edit_update_transform(sc, id, pin.addressOf(0))
                    dm_edit_end_transform(sc, id)
                } else {
                    dm_edit_transform_mat4(sc, id, pin.addressOf(0))
                }
            }
        }
    }

    override val history = object : SceneMeshHistory {
        override suspend fun beginEdit(meshId: Long) {
            runOnKernel { dm_mesh_begin_edit(it, meshId.toULong()) }
        }

        override suspend fun endEdit(meshId: Long): Boolean = runOnKernel { dm_mesh_end_edit(it, meshId.toULong()) != 0 }
        override suspend fun position(meshId: Long): Long = runOnKernel { dm_mesh_history_position(it, meshId.toULong()).toLong() }
        override suspend fun seek(meshId: Long, position: Long) {
            runOnKernel { dm_mesh_seek_history(it, meshId.toULong(), position.toULong()) }
        }

        override suspend fun cancel(meshId: Long, position: Long) {
            runOnKernel { dm_mesh_cancel_history(it, meshId.toULong(), position.toULong()) }
        }
    }

    override suspend fun setModifierSlot(meshId: Long, index: Int, kind: Int, enabled: Boolean, params: FloatArray): Int =
        runOnKernel { sc ->
            fun p(i: Int): Float = if (i < params.size) params[i] else 0f
            val slot = if (index < 0) UInt.MAX_VALUE else index.toUInt()
            dm_modifier_set_slot(
                sc,
                meshId.toULong(),
                slot,
                kind.toUInt(),
                if (enabled) 1u else 0u,
                p(0),
                p(1),
                p(2),
                p(NATIVE_MOD_P3),
                p(NATIVE_MOD_P4),
                p(NATIVE_MOD_P5),
                p(NATIVE_MOD_P6),
                p(NATIVE_MOD_P7),
            )
        }

    override suspend fun setModifierEnabled(meshId: Long, index: Int, enabled: Boolean): Boolean =
        runOnKernel { dm_modifier_set_enabled(it, meshId.toULong(), index.toUInt(), if (enabled) 1u else 0u) != 0 }

    override suspend fun moveModifier(meshId: Long, fromIndex: Int, toIndex: Int): Boolean =
        runOnKernel { dm_modifier_move(it, meshId.toULong(), fromIndex.toUInt(), toIndex.toUInt()) != 0 }

    override suspend fun removeModifier(meshId: Long, index: Int): Boolean =
        runOnKernel { dm_modifier_remove(it, meshId.toULong(), index.toUInt()) != 0 }

    override suspend fun clearModifiers(meshId: Long): Boolean = runOnKernel { dm_modifier_clear(it, meshId.toULong()) != 0 }

    override suspend fun applyModifierAt(meshId: Long, index: Int) {
        runOnKernel { dm_modifier_apply_at(it, meshId.toULong(), index.toUInt()) }
    }

    override suspend fun applyAllModifiers(meshId: Long) {
        runOnKernel { dm_modifier_apply_all(it, meshId.toULong()) }
    }
    override suspend fun setMode(meshId: Long, mode: MeshMode) {
        runOnKernel { dm_mesh_set_mode(it, meshId.toULong(), mode.code.toUInt()) }
    }
    override suspend fun selectAll(meshId: Long, domain: SelectionDomain) {
        runOnKernel { dm_edit_select_all(it, meshId.toULong(), domain.code.toUInt()) }
    }
    override suspend fun translateSelected(meshId: Long, x: Float, y: Float, z: Float) {
        runOnKernel { dm_edit_translate_selected(it, meshId.toULong(), x, y, z) }
    }
    override suspend fun clearSelection(meshId: Long, domain: SelectionDomain) {
        runOnKernel { dm_edit_clear_selection(it, meshId.toULong(), domain.code.toUInt()) }
    }
    override suspend fun convertSelection(meshId: Long, from: SelectionDomain, to: SelectionDomain) {
        runOnKernel { dm_select_convert(it, meshId.toULong(), from.code.toUInt(), to.code.toUInt(), 0u) }
    }
    override suspend fun enforceSelectionInvariant(allowedMeshIds: LongArray, allowedDomain: SelectionDomain?) {
        runOnKernel { sc -> enforceSelectionInvariantSync(sc, allowedMeshIds, allowedDomain) }
    }
    override suspend fun setWeightPreview(meshId: Long, boneId: Int) {
        runOnKernel { dm_weight_preview_to_color0(it, meshId.toULong(), boneId) }
    }
    override suspend fun duplicate(meshId: Long) = runOnKernel { dm_scene_duplicate_mesh(it, meshId.toULong()).toLong() }
    override suspend fun setVisible(meshId: Long, visible: Boolean) {
        runOnKernel { dm_mesh_set_visible(it, meshId.toULong(), if (visible) 1u else 0u) }
    }

    override suspend fun setMaterialHidesBacks(meshId: Long, slot: Int, hides: Boolean) {
        runOnKernel { dm_mesh_set_material_hides_backs(it, meshId.toULong(), slot.toUInt(), if (hides) 1u else 0u) }
    }

    override suspend fun listFaceGroups(meshId: Long): List<FaceGroupInfo> = runOnKernel { sc ->
        val ids = IntArray(MAX_FACE_GROUPS)
        val counts = IntArray(MAX_FACE_GROUPS)
        val n = ids.usePinned { iPin ->
            counts.usePinned { cPin ->
                dm_mesh_list_face_groups(
                    sc,
                    meshId.toULong(),
                    iPin.addressOf(0),
                    cPin.addressOf(0).reinterpret(),
                    MAX_FACE_GROUPS.toUInt(),
                ).toInt()
            }
        }
        List(n.coerceIn(0, MAX_FACE_GROUPS)) { i -> FaceGroupInfo(ids[i], counts[i]) }
    }

    override suspend fun smartProject(meshId: Long, angle: Float, margin: Float) {
        runOnKernel { dm_uv_smart_project(it, meshId.toULong(), angle, margin) }
    }

    override suspend fun objectInfo(meshId: Long, name: String): SceneObjectInfo = runOnKernel { sc ->
        memScoped {
            val srv = alloc<DmSurfaceRenderView>()
            val ov = alloc<DmEditOverlayView>()
            dm_mesh_sync_surface_render_view(sc, meshId.toULong(), srv.ptr)
            dm_mesh_sync_edit_overlay(sc, meshId.toULong(), ov.ptr)
            val bounds = if (srv.vertex_count > 0u) {
                BoundingBox(
                    Vec3(srv.bounds_min[0], srv.bounds_min[1], srv.bounds_min[2]),
                    Vec3(srv.bounds_max[0], srv.bounds_max[1], srv.bounds_max[2]),
                )
            } else {
                BoundingBox.UNIT
            }
            SceneObjectInfo(
                id = meshId,
                name = name,
                location = bounds.center,
                vertexCount = if (ov.vertex_count > 0u) ov.vertex_count.toInt() else srv.vertex_count.toInt(),
                triangleCount = srv.tri_count.toInt(),
                edgeCount = ov.edge_count.toInt(),
                bounds = bounds,
                materials = readMaterialNames(sc, meshId).ifEmpty { listOf("") }.mapIndexed { slot, material ->
                    MaterialSlot(material, dm_mesh_material_hides_backs(sc, meshId.toULong(), slot.toUInt()) != 0u)
                },
            )
        }
    }

    override suspend fun raycastAll(ray: RayQuery): List<MeshOnRay> = runOnKernel { sc ->
        memScoped {
            val ids = allocArray<ULongVar>(MOST_MESHES_ON_RAY)
            val depths = allocArray<FloatVar>(MOST_MESHES_ON_RAY)
            val count = with(ray) { dm_scene_raycast_all(sc, ox, oy, oz, dx, dy, dz, tMax, ids, depths, MOST_MESHES_ON_RAY.toUInt()) }
            List(count.toInt()) { MeshOnRay(ids[it].toLong(), depths[it]) }
        }
    }

    override suspend fun raycastScene(ray: RayQuery): SceneRayHit? = runOnKernel { sc ->
        val res = dm_scene_raycast(sc, ray.ox, ray.oy, ray.oz, ray.dx, ray.dy, ray.dz, ray.tMax)
        res.useContents {
            if (hit.hit == 0u || mesh_id == 0uL) {
                null
            } else {
                SceneRayHit(
                    meshId = mesh_id.toLong(),
                    hit = RayHit(
                        t = hit.t,
                        triIndex = hit.tri_index.toInt(),
                        faceIndex = hit.face_index.toInt(),
                        posX = hit.pos_x,
                        posY = hit.pos_y,
                        posZ = hit.pos_z,
                        normX = hit.norm_x,
                        normY = hit.norm_y,
                        normZ = hit.norm_z,
                    ),
                )
            }
        }
    }

    suspend fun exportMesh(meshId: Long, format: MeshExportFormat, skeleton: (CPointer<DmScene>) -> CPointer<DmSkeleton>?): ByteArray =
        runOnKernel { sc ->
            memScoped {
                val lenVar = alloc<size_tVar>()
                val ptr = when (format) {
                    MeshExportFormat.Stl -> dm_mesh_export_stl(sc, meshId.toULong(), lenVar.ptr)
                    MeshExportFormat.ThreeMf -> dm_mesh_export_3mf(
                        sc,
                        meshId.toULong(),
                        null,
                        null,
                        DEFAULT_3MF_COLORS,
                        DEFAULT_3MF_SCALE_MM,
                        DEFAULT_3MF_SUBDIV,
                        lenVar.ptr,
                    )
                    MeshExportFormat.Glb -> dm_io_export_glb_scene(sc, meshId.toULong(), skeleton(sc), lenVar.ptr)
                    MeshExportFormat.Fbx -> dm_io_export_fbx_binary(sc, meshId.toULong(), skeleton(sc), lenVar.ptr)
                    MeshExportFormat.Usda -> dm_io_export_usda(sc, meshId.toULong(), skeleton(sc), lenVar.ptr)
                }
                copyAndFreeBytes(ptr, lenVar.value.toLong())
            }
        }

    override suspend fun readSceneFile(extension: String, bytes: ByteArray): SceneFileContents = runOnKernel { sc ->
        memScoped {
            val skeleton = alloc<CPointerVar<DmSkeleton>>()
            val id = importMesh(sc, extension.lowercase(), bytes, skeleton.ptr)
            check(id > 0L) { readLastError().ifEmpty { "Failed to import .$extension" } }
            val skeletons = listOfNotNull(skeleton.value).map { SceneFileSkeleton(it.toLong(), readBones(it)) }
            val pictures = importedPictures(sc, id)
            val meshes = splitImported(sc, id).map { part ->
                val mesh = fileMesh(sc, part)
                mesh.copy(materials = takeImportedMaterials(sc, part, mesh.materialNames.size, pictures))
            }
            SceneFileContents(meshes, skeletons)
        }
    }

    override suspend fun readProject(source: ProjectSource, length: Long): SceneFileContents {
        val copy = NativeCopy.read(source, 0L, length)
        try {
            return runOnKernel { sc ->
                val ids = importProject(sc, copy.ptr, length)
                val skeletons = generateSequence { dm_scene_take_skeleton(sc) }
                    .map { SceneFileSkeleton(it.toLong(), readBones(it)) }
                    .toList()
                SceneFileContents(ids.map { fileMesh(sc, it) }, skeletons)
            }
        } finally {
            copy.free()
        }
    }

    override suspend fun meshIds(): List<Long> = runOnKernel { sceneMeshIds(it) }

    override suspend fun materialNames(meshId: Long): List<String> = runOnKernel { readMaterialNames(it, meshId) }

    private fun fileMesh(sc: CPointer<DmScene>, id: Long) =
        SceneFileMesh(id, readMeshName(sc, id), readMaterialNames(sc, id), dm_mesh_get_visible(sc, id.toULong()) != 0)

    override fun close() {
        closed = true
        scene?.let { dm_scene_destroy(it) }
        scene = null
    }

    /** Runs [release] and frees the scene as soon as nothing works on it any more. Never waits for that. */
    fun closeWhenIdle(release: () -> Unit): Job = CoroutineScope(Dispatchers.IO).launch {
        mutex.withLock {
            try {
                release()
            } finally {
                close()
            }
        }
    }

    companion object {
        private const val VEC3_STRIDE = 3
        private const val CORNERS = 3
        private const val MAX_FACE_GROUPS = 256
        private const val NAME_BUF_CAP = 256
        private const val HELIX_RADIUS = 1.0f
        private const val HELIX_HEIGHT = 2.4f
        private const val HELIX_TURNS = 2.5f
        private const val HELIX_RES = 48u
        private const val PIPE_RADIUS = 0.16f
        private const val PIPE_SIDES = 12u
        private const val SCATTER_BASE_R = 1.2f
        private const val SCATTER_COUNT = 28u
        private const val SCATTER_MIN_DIST = 0.25f
        private const val SCATTER_CUBE_SIZE = 0.24f
        private const val SCATTER_MIN_SCALE = 0.65f
        private const val SCATTER_MAX_SCALE = 1.35f
        private const val NOISE_SPHERE_R = 1.2f
        private const val NOISE_SCALE = 2.2f
        private const val NOISE_AMP = 0.28f

        fun enforceSelectionInvariantSync(sc: CPointer<DmScene>, allowedMeshIds: LongArray, allowedDomain: SelectionDomain?): Int {
            val domainCode = allowedDomain?.code ?: -1
            return if (allowedMeshIds.isEmpty()) {
                dm_scene_enforce_selection_invariant(sc, null, 0u, domainCode).toInt()
            } else {
                allowedMeshIds.usePinned { pin ->
                    dm_scene_enforce_selection_invariant(
                        sc,
                        pin.addressOf(0).reinterpret(),
                        allowedMeshIds.size.toUInt(),
                        domainCode,
                    ).toInt()
                }
            }
        }

        fun copyAndFreeBytes(ptr: CPointer<UByteVar>?, length: Long): ByteArray {
            if (ptr == null) error(readLastError().ifEmpty { "The export failed" })
            return try {
                check(length in 0..Int.MAX_VALUE) { "The file is too large" }
                ptr.readBytes(length.toInt())
            } finally {
                dm_bytes_free(ptr, length.convert())
            }
        }

        /** Adds the meshes of a project to the scene, in their order. The skeletons wait for `dm_scene_take_skeleton`. */
        fun importProject(sc: CPointer<DmScene>, ptr: CPointer<UByteVar>, length: Long): List<Long> {
            val count = dm_scene_import_project(sc, ptr, length.convert())
            check(count >= 0) { readLastError().ifEmpty { "Failed to open the project" } }
            return sceneMeshIds(sc).takeLast(count)
        }

        fun sceneMeshIds(sc: CPointer<DmScene>): List<Long> = memScoped {
            val count = dm_scene_mesh_count(sc).toInt()
            if (count <= 0) return emptyList()
            val out = allocArray<ULongVar>(count)
            val written = dm_scene_mesh_ids(sc, out, count.toUInt()).toInt()
            List(written.coerceIn(0, count)) { out[it].toLong() }
        }

        private fun readBones(skeleton: CPointer<DmSkeleton>): List<SceneFileBone> = memScoped {
            val info = alloc<DmBoneInfo>()
            val name = allocArray<UByteVar>(NAME_BUF_CAP)
            List(dm_skeleton_bone_count(skeleton).toInt()) { bone ->
                check(dm_skeleton_get_bone_info(skeleton, bone.toUInt(), info.ptr) != 0)
                val length = dm_skeleton_get_bone_name(skeleton, bone.toUInt(), name, NAME_BUF_CAP.toUInt()).toInt()
                val utf8 = name.reinterpret<ByteVar>().readBytes(length.coerceIn(0, NAME_BUF_CAP))
                SceneFileBone(utf8.decodeToString().trimEnd('\u0000'), info.parent)
            }
        }

        /** Reads a file from another program and returns its mesh, or 0. The caller owns the skeleton. */
        fun importMesh(sc: CPointer<DmScene>, ext: String, bytes: ByteArray, skeleton: CPointer<CPointerVar<DmSkeleton>>?): Long {
            if (bytes.isEmpty()) return 0L
            return bytes.usePinned { pin ->
                val ptr = pin.addressOf(0).reinterpret<UByteVar>()
                val len = bytes.size.convert<platform.posix.size_t>()
                when (ext) {
                    "obj" -> dm_mesh_import_obj(sc, ptr.reinterpret(), len)
                    "stl" -> dm_mesh_import_stl(sc, ptr, len)
                    "glb", "gltf" -> dm_io_import_glb_scene(sc, ptr, len, skeleton)
                    "fbx" -> dm_io_import_fbx_auto(sc, ptr, len, skeleton)
                    "usd", "usda" -> dm_io_import_usda(sc, ptr, len, skeleton)
                    else -> 0uL
                }.toLong()
            }
        }

        /** Takes the mesh of a file apart into the objects of the file, and returns their meshes. */
        private fun splitImported(sc: CPointer<DmScene>, meshId: Long): List<Long> = memScoped {
            val count = dm_mesh_split_imported_parts(sc, meshId.toULong(), null, 0.convert())
            if (count == 0uL) return listOf(meshId)
            val ids = allocArray<ULongVar>(count.toInt())
            val written = dm_mesh_split_imported_parts(sc, meshId.toULong(), ids, count)
            if (written == count) List(count.toInt()) { ids[it].toLong() } else listOf(meshId)
        }

        fun readLastError(): String {
            val len = dm_last_error_len().toInt()
            if (len <= 0) return ""
            val buf = ByteArray(len + 1)
            val n = buf.usePinned { pin ->
                dm_last_error_copy(pin.addressOf(0).reinterpret(), (len + 1).toUInt()).toInt()
            }.coerceIn(0, len)
            return buf.decodeToString(0, n)
        }

        fun readMeshName(sc: CPointer<DmScene>, meshId: Long): String {
            val buf = ByteArray(NAME_BUF_CAP)
            val n = buf.usePinned { pin ->
                dm_mesh_get_name(sc, meshId.toULong(), pin.addressOf(0).reinterpret(), NAME_BUF_CAP.toUInt()).toInt()
            }.coerceIn(0, NAME_BUF_CAP)
            return buf.decodeToString(0, n)
        }

        fun readMaterialNames(sc: CPointer<DmScene>, meshId: Long): List<String> {
            val count = dm_mesh_material_count(sc, meshId.toULong()).toInt()
            val buf = ByteArray(NAME_BUF_CAP)
            return List(count.coerceAtLeast(0)) { slot ->
                val n = buf.usePinned { pin ->
                    dm_mesh_material_name(
                        sc,
                        meshId.toULong(),
                        slot.toUInt(),
                        pin.addressOf(0).reinterpret(),
                        NAME_BUF_CAP.toUInt(),
                    ).toInt()
                }.coerceIn(0, NAME_BUF_CAP)
                buf.decodeToString(0, n)
            }
        }
    }
}

private const val NATIVE_MOD_P3 = 3
private const val NATIVE_MOD_P4 = 4
private const val NATIVE_MOD_P5 = 5
private const val NATIVE_MOD_P6 = 6
private const val NATIVE_MOD_P7 = 7
private const val DEFAULT_3MF_COLORS = 8u
private const val DEFAULT_3MF_SCALE_MM = 1000f
private const val DEFAULT_3MF_SUBDIV = 2u
