@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmMaterialStack
import cnames.structs.DmScene
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.strokes.LayerStepBytes
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.cinterop.DmUvOverlayView
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_vertex_colors
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_begin_edit
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_begin_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_brush_path_angle
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_channel_ptr
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_end_edit
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_end_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_fill_map_detail
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_has_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_height_strength
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_history_position
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_count
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_hierarchy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_info
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_live_preview
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_mask_map_detail
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_memory
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_pack_custom_channel_argb_flipped
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_pack_dirty_pbr_tiles_argb_flipped
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_pack_openpbr_lobes_argb_flipped
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_2d_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_material_ribbon
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_smudge
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_custom_3d_dab
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_mask_3d_ribbon
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_particle_brush
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_polygon_fill_3d
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_register_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_rename_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_reproject_strokes
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_rest
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sample_pbr_at_world
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_alignment
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_alpha
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_emissive
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_front_face
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_hardness
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_material_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_symmetry_frame
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_pbr_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_history_budget
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_seam_blend
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_stroke_count
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_udim_grid
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_detect_udim_grid
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_displace_by_stacks
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_dynamesh_with_stacks
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_export_3mf_with_stacks
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_has_uvs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_pick_material_slot
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_uv_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_modifier_apply_with_stacks
import com.isycat.ditto3d.kernel.cinterop.dm_uv_smart_project
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.SubstanceMaps
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.posix.size_t
import platform.posix.size_tVar
import kotlin.time.TimeSource

internal class NativeMaterialStackHandle(
    val ptr: CPointer<DmMaterialStack>,
    var width: Int,
    var height: Int,
    var udimCols: Int,
    var udimRows: Int,
) {
    /** Reads the size and the UV tiles from the kernel, and tells whether they are others now. */
    fun refreshDimensions(): Boolean {
        val before = listOf(width, height, udimCols, udimRows)
        memScoped {
            val first = alloc<UIntVar>()
            val second = alloc<UIntVar>()
            dm_mat_stack_channel_ptr(ptr, 0u, first.ptr, second.ptr)
            width = first.value.toInt()
            height = second.value.toInt()
            if (dm_mat_stack_udim_grid(ptr, first.ptr, second.ptr) != 0) {
                udimCols = first.value.toInt()
                udimRows = second.value.toInt()
            }
        }
        return before != listOf(width, height, udimCols, udimRows)
    }

    fun close() {
        dm_mat_stack_destroy(ptr)
    }
}

internal class NativeMaterialMaps(
    val width: Int,
    val height: Int,
    val baseArgb: IntArray,
    val aormArgb: IntArray,
    val emissiveArgb: IntArray,
)

internal actual class Ditto3dPaintController actual constructor(doc: Ditto3dDocument) : ScenePaintLayers(doc) {
    internal val stacks = HashMap<PaintSet, NativeMaterialStackHandle>()
    internal val reusableTextures = HashMap<PaintSet, PbrTextureSet>()

    /** Textures of the small live copies that stand in for large ones while a slider moves. */
    internal val livePreviews = HashMap<PaintSet, PbrTextureSet>()
    private val memoryLimit = PaintMemoryLimit(
        stacks,
        object : PaintMemoryUse<NativeMaterialStackHandle> {
            override fun bytes(stack: NativeMaterialStackHandle): Long = dm_mat_stack_memory(stack.ptr).toLong()

            override fun rest(set: PaintSet, stack: NativeMaterialStackHandle) {
                livePreviews.remove(set)
                dm_mat_stack_rest(stack.ptr)
            }

            override fun limitHistory(stack: NativeMaterialStackHandle, bytes: Long) =
                dm_mat_stack_set_history_budget(stack.ptr, bytes.toULong())
        },
    )
    internal val cachedMaterialMaps = HashMap<String, Pair<DittoMatData, NativeMaterialMaps>>()
    internal val pushedBrushStamps = HashMap<PaintSet, DittoMatData?>()
    internal val pushedBrushAlphas = HashMap<PaintSet, FloatArray?>()
    internal val registeredCustomChannels = HashMap<Pair<PaintSet, String>, ChannelStorage>()
    internal val openPbrInactiveSets = HashSet<PaintSet>()
    internal val ribbonPoints = FloatArray(MAX_RIBBON_FLOATS)
    internal val tileRects = IntArray(MAX_DIRTY_TILE_RECTS * RECT_STRIDE)
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null

    override suspend fun resizeStack(set: PaintSet, resolution: Int): Pair<Int, PbrTextureSet> = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, set)
        val size = tileSizeFor(resolution, stack.udimCols * stack.udimRows)
        val replayed = dm_mat_stack_reproject_strokes(
            stack.ptr,
            sc,
            set.mesh.toULong(),
            size.toUInt(),
            size.toUInt(),
            stack.udimCols.toUInt(),
            stack.udimRows.toUInt(),
        ).toInt()
        stack.refreshDimensions()
        openPbrInactiveSets.remove(set)
        pushedBrushStamps.remove(set)
        pushedBrushAlphas.remove(set)
        replayed to packStackTextures(set, stack)
    }

    override suspend fun displace(meshId: Long, sets: List<PaintSet>, strength: Float, midlevel: Float): Int = doc.actor.runOnKernel { sc ->
        val painted = evaluatedStacks(sets)
        memScoped {
            dm_mesh_displace_by_stacks(sc, meshId.toULong(), pointers(painted), painted.size.toUInt(), strength, midlevel).toInt()
        }
    }

    override suspend fun setAlpha(set: PaintSet, width: Int, height: Int, values: FloatArray?, angle: Float) {
        doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, set)
            val isWhole = values != null && width > 0 && height > 0 && values.size >= width * height
            syncBrushTip(set, stack, if (isWhole) BrushTip(width, height, values) else null, angle)
        }
    }

    override suspend fun paintPosition(set: PaintSet): Long = doc.actor.runOnKernel {
        stacks[set]?.let { dm_mat_stack_history_position(it.ptr).toLong() } ?: 0L
    }

    override suspend fun beginPaintEdit(set: PaintSet, create: Boolean) {
        doc.actor.runOnKernel { sc ->
            val stack = if (create) ensureStackSync(sc, set) else stacks[set]
            stack?.let { dm_mat_stack_begin_edit(it.ptr) }
        }
    }

    override suspend fun endPaintEdit(set: PaintSet, always: Boolean): Boolean = doc.actor.runOnKernel {
        stacks[set]?.let { dm_mat_stack_end_edit(it.ptr, if (always) 1 else 0) != 0 } ?: false
    }

    override suspend fun remesh(meshId: Long, sets: List<PaintSet>, voxel: Float, smoothPasses: Int): PaintedRemesh =
        doc.actor.runOnKernel { sc ->
            remeshSync(sets) { stacks, count, report ->
                dm_mesh_dynamesh_with_stacks(sc, meshId.toULong(), voxel, 0u, 1f, smoothPasses.toUInt(), 0u, stacks, count, report)
            }
        }

    override suspend fun applyModifiers(meshId: Long, sets: List<PaintSet>, index: Int?): PaintedRemesh = doc.actor.runOnKernel { sc ->
        remeshSync(sets) { stacks, count, report ->
            dm_modifier_apply_with_stacks(sc, meshId.toULong(), index?.toUInt() ?: UInt.MAX_VALUE, stacks, count, report)
        }
    }

    override suspend fun copyLayers(from: PaintSet, to: PaintSet): Boolean = doc.actor.runOnKernel { sc -> copyLayersSync(sc, from, to) }

    override suspend fun reprojectAfterUvChange(set: PaintSet): PbrTextureSet? = doc.actor.runOnKernel { sc ->
        val stack = stacks[set] ?: return@runOnKernel null
        val shape = paintTileShape(detectUdimGridSync(sc, set).first)
        dm_mat_stack_reproject_strokes(
            stack.ptr,
            sc,
            set.mesh.toULong(),
            shape.tileSize.toUInt(),
            shape.tileSize.toUInt(),
            shape.columns.toUInt(),
            1u,
        )
        stack.refreshDimensions()
        openPbrInactiveSets.remove(set)
        pushedBrushStamps.remove(set)
        pushedBrushAlphas.remove(set)
        packStackTextures(set, stack)
    }

    override suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): ByteArray = exportNativePaintedThreeMf(
        NativeThreeMfRequest(meshId, modelName, maxColors, scaleToMm, maxSubdiv, paintMode),
        setsForExport(meshId),
    )

    internal fun ensureStackSync(sc: CPointer<DmScene>, set: PaintSet): NativeMaterialStackHandle {
        stacks[set]?.let { return it }
        val uid = set.mesh.toULong()
        val hasUvs = dm_mesh_has_uvs(sc, uid) != 0
        if (!hasUvs) {
            dm_uv_smart_project(sc, uid, SMART_ANGLE_RAD, SMART_MARGIN)
        }
        val importedMaps = if (set !in reusableTextures) texturesOf(set)?.let(::importedFillMaps) else null
        val shape = paintTileShape(detectUdimGridSync(sc, set).first)
        val tileSize = resolveInitialTileSize(shape.tileSize, shape.columns, importedMaps, set)
        val ptr = requireNotNull(dm_mat_stack_create_udim(tileSize.toUInt(), tileSize.toUInt(), shape.columns.toUInt(), 1u))
        val handle = NativeMaterialStackHandle(ptr, tileSize * shape.columns, tileSize, shape.columns, 1)
        handle.belongTo(set.slot)
        dm_mat_stack_set_seam_blend(ptr, doc.state.paintBrush.seamBlendPx.toUInt())
        var importedLayer = 0
        val paintId = initializePaintLayers(
            set,
            { fill ->
                val ht = (fill.height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
                val fillId = dm_mat_stack_add_fill_layer(
                    ptr,
                    fill.baseR,
                    fill.baseG,
                    fill.baseB,
                    1f,
                    fill.metallic,
                    fill.roughness,
                    ht,
                ).toInt()
                importedMaps?.let {
                    setFillPixels(ptr, fillId, it)
                    nameImportedLayer(ptr, fillId)
                    importedLayer = fillId
                }
                fillId
            },
            { dm_mat_stack_add_paint_layer(ptr).toInt() },
        )
        dm_mat_stack_sync_uv_gutter(ptr, sc, uid)
        if (importedMaps == null && dm_mat_stack_bake_vertex_colors(ptr, sc, uid, paintId.toUInt()) != 0) {
            val topPaintId = dm_mat_stack_add_paint_layer(ptr).toInt()
            if (doc.activePaintSet == set) doc.activePaintLayerId = topPaintId
        }
        ensureCustomChannelsSync(set, handle)
        if (importedMaps?.normalArgb != null) setImportedNormals(sc, set, handle, importedLayer, importedMaps)
        dm_mat_stack_evaluate_dirty(ptr)
        handle.refreshDimensions()
        stacks[set] = handle
        openPbrInactiveSets.remove(set)
        pushedBrushAlphas.remove(set)
        return handle
    }

    private fun resolveInitialTileSize(baseTileSize: Int, columns: Int, importedMaps: FillMapPixels?, set: PaintSet): Int {
        if (columns > 1) return baseTileSize
        if (importedMaps != null) {
            val finest = maxOf(importedMaps.width, importedMaps.height)
            return maxOf(baseTileSize, finest.coerceIn(MIN_TILE_RES, MAX_IMPORTED_TILE_SIZE))
        }
        val tris = doc.state.objectById(set.mesh)?.triangleCount ?: 0
        return if (tris > DENSE_MESH_TRI_THRESHOLD) maxOf(baseTileSize, MAX_AUTO_TILE_SIZE) else baseTileSize
    }

    override val maxFillMapEdge: Int = maxPaintResolution

    override suspend fun fillMapDetail(place: FillMapPlace): FillMapDetail? = doc.actor.runOnKernel {
        val layerId = place.layerId.toUInt()
        val packed = stacks[place.set]?.let { stack ->
            place.maskEffect?.let { dm_mat_stack_mask_map_detail(stack.ptr, layerId, it.toUInt()) }
                ?: dm_mat_stack_fill_map_detail(stack.ptr, layerId)
        } ?: 0uL
        if (packed == 0uL) null else FillMapDetail(packed.toInt(), (packed shr Int.SIZE_BITS).toInt())
    }

    override suspend fun prepareFillMaps(target: FillMapTarget): PreparedFillMaps {
        val baked = target.set?.let { set ->
            doc.actor.runOnKernel { sc -> stacks[set]?.let { stack -> meshMapsFor(sc, target.material, target.bakedEdge, set, stack) } }
        }.orEmpty()
        val maps = withContext(Dispatchers.Default) {
            materialFillMaps(DittoMatEvaluator.evaluateDetail(target.material, target.edge, baked), target.edge)
        }
        return { place ->
            doc.actor.runOnKernel {
                stacks[place.set]?.let { stack ->
                    val effect = place.maskEffect
                    if (effect == null) setFillPixels(stack.ptr, place.layerId, maps) else setMaskMaps(stack, place.layerId, effect, maps)
                    packStackTextures(place.set, stack)
                }
            }
        }
    }

    override suspend fun beginPaintStroke(set: PaintSet) {
        strokeOpen = true
        doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, set)
            if (livePreviews.remove(set) != null) dm_mat_stack_live_preview(stack.ptr, 0u, null)
            val layerId = strokeLayer(set, stack, mask = doc.state.paintBrush.tool == PaintToolKind.MaskPaint)
            dm_mat_stack_begin_paint_stroke(stack.ptr, layerId.toUInt())
        }
    }

    override suspend fun endPaintStroke(set: PaintSet): Pair<Boolean, Int?> {
        strokeOpen = false
        last2dRevMark = null
        val result = doc.actor.runOnKernel {
            val stack = stacks[set] ?: return@runOnKernel (false to null)
            val recorded = dm_mat_stack_end_paint_stroke(stack.ptr) != 0
            memoryLimit.enforce()
            recorded to dm_mat_stack_stroke_count(stack.ptr).toInt()
        }
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        return result
    }

    private class NativeRibbonCall(val set: PaintSet, val runs: List<PaintRun>, val recordUndo: Boolean)

    override suspend fun paintRibbon(set: PaintSet, points: List<Vec3>, triIndex: Int, recordUndo: Boolean, pen: PaintPen): PbrTextureSet =
        doc.actor.runOnKernel { sc ->
            applyPaintRibbonSync(sc, NativeRibbonCall(set, listOf(PaintRun(points, pen, triIndex, null)), recordUndo))
        }

    override suspend fun stepPaintDragAndRender(request: PaintDragStepRequest): PaintDragStepOutcome {
        val snap = doc.state
        val baseTexMap = doc.texturesByMesh
        return doc.actor.runOnKernel { sc ->
            doc.platform.presentReadyFrame()
            val trace = traceStep(request) { ray -> raycastSync(sc, request.set, ray) }
            if (trace.runs.isEmpty()) return@runOnKernel trace.outcome(null, rendered = false)
            val tex = applyPaintRibbonSync(sc, NativeRibbonCall(request.set, trace.runs, recordUndo = false))
            val shown = doc.texturesWith(request.set, tex)
            val mesh = request.set.mesh
            val texMap = if (shown == null || baseTexMap[mesh].isSameAs(shown)) baseTexMap else baseTexMap + (mesh to shown)
            doc.platform.renderImmediately(sc, snap, texMap)
            trace.outcome(tex, rendered = true)
        }
    }

    private fun raycastSync(sc: CPointer<DmScene>, set: PaintSet, ray: RayQuery): RayHit? {
        val mesh = set.mesh.toULong()
        val stack = stacks[set]
        val found = with(ray) {
            if (stack == null) {
                dm_mesh_raycast(sc, mesh, ox, oy, oz, dx, dy, dz, tMax)
            } else {
                dm_mat_stack_raycast(stack.ptr, sc, mesh, ox, oy, oz, dx, dy, dz, tMax)
            }
        }
        return found.useContents {
            if (hit == 0u) null else RayHit(t, tri_index.toInt(), face_index.toInt(), pos_x, pos_y, pos_z, norm_x, norm_y, norm_z)
        }
    }

    override suspend fun raycast(set: PaintSet, ray: RayQuery): RayHit? = doc.actor.runOnKernel { sc -> raycastSync(sc, set, ray) }

    override suspend fun pickSlot(meshId: Long, ray: RayQuery, chosen: Int): Int? = doc.actor.runOnKernel { sc ->
        with(ray) { dm_mesh_pick_material_slot(sc, meshId.toULong(), ox, oy, oz, dx, dy, dz, tMax, chosen) }.takeIf { it >= 0 }
    }

    private fun applyPaintRibbonSync(sc: CPointer<DmScene>, call: NativeRibbonCall): PbrTextureSet {
        val stack = ensureStackSync(sc, call.set)
        val brush = doc.state.paintBrush
        val lastPoint = call.runs.lastOrNull()?.points?.lastOrNull() ?: return packStackTextures(call.set, stack)
        if (brush.tool == PaintToolKind.Eyedropper) {
            pickSurfaceMaterialSync(sc, stack, call.set, lastPoint)
            return packStackTextures(call.set, stack)
        }
        val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
        dm_mat_stack_set_brush_emissive(stack.ptr, brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
        val eye = doc.camera.facing()
        dm_mat_stack_set_brush_front_face(stack.ptr, if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z)
        dm_mat_stack_set_brush_hardness(stack.ptr, brush.falloffHardness)
        val layerId = strokeLayer(call.set, stack, mask = brush.tool == PaintToolKind.MaskPaint)
        for (run in call.runs) {
            val spec = ribbonSpec(call.set, run.points, run.triIndex, layerId, call.recordUndo, run.pen, run.from)
                .copy(landings = run.landings)
            val sym = spec.sym
            dm_mat_stack_set_brush_symmetry_frame(
                stack.ptr,
                sym.origin.x,
                sym.origin.y,
                sym.origin.z,
                sym.effectiveRadialCount.toUInt(),
                sym.radialAxis.toUInt(),
            )
            dispatchPaintRibbonSync(sc, stack, spec)
        }
        doc.platform.presentReadyFrame()
        return packStackTextures(call.set, stack, updateStrokeCount = false)
    }

    override suspend fun hasLayers(set: PaintSet): Boolean = doc.actor.runOnKernel { set in stacks }
    override suspend fun paintedSets(): Set<PaintSet> = doc.actor.runOnKernel { stacks.keys.toSet() }

    override suspend fun peekLayers(set: PaintSet): List<MaterialLayerItem> =
        doc.actor.runOnKernel { stacks[set]?.let(::readMaterialLayers).orEmpty() }

    override suspend fun readSteps(set: PaintSet, layerId: Int, ofMask: Boolean): LayerSteps? {
        val bytes = doc.actor.runOnKernel { stacks[set]?.let { readLayerSteps(it, layerId, ofMask) } } ?: return null
        return if (bytes.isEmpty()) null else withContext(Dispatchers.Default) { LayerStepBytes.decode(bytes) }
    }

    override suspend fun heightStrength(set: PaintSet): Float =
        doc.actor.runOnKernel { stacks[set]?.let { dm_mat_stack_height_strength(it.ptr) } ?: DEFAULT_HEIGHT_STRENGTH }

    override suspend fun lacksUvs(meshId: Long): Boolean = doc.actor.runOnKernel { sc -> dm_mesh_has_uvs(sc, meshId.toULong()) == 0 }

    override suspend fun readStack(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet> = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, set)
        readMaterialLayers(stack) to packStackTextures(set, stack)
    }

    override suspend fun syncMeshUvGutter(meshId: Long) = syncNativeMeshUvGutter(meshId)

    override suspend fun applyEdit(set: PaintSet, edit: LayerEdit): Int? = doc.actor.runOnKernel { sc ->
        editNativeStack(sc, set, ensureStackSync(sc, set), edit).also { openPbrInactiveSets.remove(set) }
    }

    override suspend fun executeEdit(set: PaintSet, edit: LayerEdit, live: Boolean): LayerEditResult = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, set)
        val id = editNativeStack(sc, set, stack, edit)
        openPbrInactiveSets.remove(set)
        val preview = if (live && showsPlainTextures(set)) packLivePreview(set, stack) else null
        if (preview != null) {
            LayerEditResult(id, readMaterialLayers(stack), preview, dm_mat_stack_height_strength(stack.ptr), settled = false)
        } else {
            dm_mat_stack_evaluate_dirty(stack.ptr)
            LayerEditResult(id, readMaterialLayers(stack), packStackTextures(set, stack), dm_mat_stack_height_strength(stack.ptr))
        }
    }

    /** Textures of a small copy that follows the edits of [stack], or null when [stack] is small enough by itself. */
    private fun packLivePreview(set: PaintSet, stack: NativeMaterialStackHandle): PbrTextureSet? = memScoped {
        val size = allocArray<UIntVar>(2)
        val ptr = dm_mat_stack_live_preview(stack.ptr, LiveEdits.EDGE.toUInt(), size) ?: return null
        val small = NativeMaterialStackHandle(ptr, size[0].toInt(), size[1].toInt(), stack.udimCols, stack.udimRows)
        val (textures, isNew) = resolveOrCreateTextureSet(livePreviews, set, small)
        val (rectCount, channels) = packDirtyPbrTiles(small, textures, small.width * small.height, isNew)
        if (rectCount > 0) markChangedTextures(textures, rectCount, channels, isNew)
        textures
    }

    override suspend fun paint2dDabsFast(set: PaintSet, edits: List<LayerEdit.Dabs2d>): PbrTextureSet = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, set)
        for (edit in edits) apply2dDabsSync(set, stack, edit)
        packStackTextures(set, stack, updateStrokeCount = false)
    }

    private fun apply2dDabsSync(set: PaintSet, stack: NativeMaterialStackHandle, edit: LayerEdit.Dabs2d) {
        with(edit.brush) {
            val layerId = strokeLayer(set, stack, edit.mask, edit.selected)
            dm_mat_stack_set_brush_hardness(stack.ptr, falloffHardness)
            dm_mat_stack_set_brush_emissive(stack.ptr, emissiveR * edit.emissive, emissiveG * edit.emissive, emissiveB * edit.emissive)
            val maskVal = if (maskPaintWhite) 1f else 0f
            for ((u, v) in edit.points) {
                dm_mat_stack_paint_2d_udim(
                    stack.ptr,
                    layerId.toUInt(),
                    u,
                    v,
                    channelMask.toUInt(),
                    baseR,
                    baseG,
                    baseB,
                    metallic,
                    roughness,
                    edit.height,
                    edit.radius,
                    edit.strength,
                    edit.falloff.code.toUInt(),
                    if (edit.eraser) 1u else 0u,
                    if (edit.mask) 1u else 0u,
                    maskVal,
                )
            }
        }
    }

    override suspend fun refreshCustomSoloTexture(set: PaintSet, channelName: String?) {
        if (channelName == null) {
            doc.customSoloTextures = doc.customSoloTextures - set
            return
        }
        val tex = doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, set)
            dm_mat_stack_evaluate_dirty(stack.ptr)
            packCustomSoloSync(set, stack, channelName)
        }
        if (tex != null) doc.customSoloTextures = doc.customSoloTextures + (set to tex)
    }

    override suspend fun customChannelPreview(set: PaintSet, channelName: String): Texture2D? = doc.actor.runOnKernel {
        val stack = stacks[set] ?: return@runOnKernel null
        dm_mat_stack_evaluate_dirty(stack.ptr)
        val count = stack.width * stack.height
        if (count <= 0) return@runOnKernel null
        val tex = Texture2D(stack.width, stack.height, IntArray(count))
        val ok = tex.pixels.usePinned { pin ->
            dm_mat_stack_pack_custom_channel_argb_flipped(stack.ptr, channelName, pin.addressOf(0), count.toUInt()) != 0
        }
        tex.takeIf { ok }
    }

    override fun showTextures(meshId: Long, textures: List<PbrTextureSet>) = showTextures(meshId, textures, rendered = false)

    override suspend fun dropTextures(set: PaintSet) {
        doc.customSoloTextures -= set
        doc.actor.runOnKernel {
            stacks[set]?.let { if (livePreviews.remove(set) != null) dm_mat_stack_live_preview(it.ptr, 0u, null) }
            doc.platform.viewport.evictPaintTextures(reusableTextures.remove(set))
        }
    }

    override fun attachTextureAfterDrag(set: PaintSet, textures: PbrTextureSet, rendered: Boolean) {
        doc.texturesWith(set, textures)?.let { showTextures(set.mesh, it, rendered) }
    }

    private fun showTextures(meshId: Long, textures: List<PbrTextureSet>, rendered: Boolean) {
        if (!doc.texturesByMesh[meshId].isSameAs(textures)) doc.texturesByMesh = doc.texturesByMesh + (meshId to textures)
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) {
            val mark = last2dRevMark
            if (!rendered || mark == null || mark.elapsedNow().inWholeMilliseconds >= TEXTURE_2D_DRAG_REFRESH_MS) {
                last2dRevMark = if (rendered) TimeSource.Monotonic.markNow() else null
                doc.textureRevision++
            }
        }
        if (rendered) doc.platform.scheduleIdleFlush() else doc.requestFastRender()
    }

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        for (tex in reusableTextures.values) doc.platform.viewport.evictPaintTextures(tex)
        reusableTextures.clear()
        livePreviews.clear()
        memoryLimit.clear()
        cachedMaterialMaps.clear()
        pushedBrushStamps.clear()
        pushedBrushAlphas.clear()
        registeredCustomChannels.clear()
        openPbrInactiveSets.clear()
        last2dRevMark = null
    }

    /** The evaluated maps of a linked material, or null when the material is missing. */
    internal fun resolveMaterialMaps(link: MaterialLink): NativeMaterialMaps? {
        val data = materials.find(link) ?: return null
        cachedMaterialMaps[data.id]?.takeIf { it.first == data }?.let { return it.second }
        return toMaterialMaps(DittoMatEvaluator.evaluate(data, size = MAT_MAP_SIZE)).also {
            if (SubstanceMaps.isReady(data)) cachedMaterialMaps[data.id] = data to it
        }
    }

    internal fun toMaterialMaps(evaluated: PbrTextureSet): NativeMaterialMaps {
        val base = evaluated.baseColor
        val w = base?.width ?: MAT_MAP_SIZE
        val h = base?.height ?: MAT_MAP_SIZE
        return NativeMaterialMaps(
            width = w,
            height = h,
            baseArgb = flipPixelsY(base?.pixels, w, h, DEFAULT_GREY_ARGB),
            aormArgb = flipPixelsY(evaluated.aorm?.pixels, w, h, DEFAULT_AORM_ARGB),
            emissiveArgb = flipPixelsY(evaluated.emissive?.pixels, w, h, OPAQUE_ALPHA),
        )
    }

    internal fun readMaterialLayers(stack: NativeMaterialStackHandle): List<MaterialLayerItem> {
        val count = dm_mat_stack_layer_count(stack.ptr).toInt()
        if (count <= 0) return emptyList()
        val nameBuf = ByteArray(NAME_BUF_CAP)
        val anchorBuf = ByteArray(NAME_BUF_CAP)
        return List(count) { idx ->
            memScoped {
                val outId = alloc<UIntVar>()
                val outKind = alloc<UIntVar>()
                val outVis = alloc<UIntVar>()
                val outOp = alloc<FloatVar>()
                val outBlend = alloc<UIntVar>()
                val outCh = alloc<UIntVar>()
                val nameLen = nameBuf.usePinned { pin ->
                    dm_mat_stack_layer_info(
                        stack.ptr,
                        idx.toUInt(),
                        outId.ptr,
                        outKind.ptr,
                        outVis.ptr,
                        outOp.ptr,
                        outBlend.ptr,
                        outCh.ptr,
                        pin.addressOf(0).reinterpret(),
                        NAME_BUF_CAP.toUInt(),
                    ).toInt()
                }.coerceIn(0, NAME_BUF_CAP)
                val layerId = outId.value.toInt()
                val outDepth = alloc<UIntVar>()
                val outParent = alloc<UIntVar>()
                val anchorLen = anchorBuf.usePinned { aPin ->
                    dm_mat_stack_layer_hierarchy(
                        stack.ptr,
                        idx.toUInt(),
                        outDepth.ptr,
                        outParent.ptr,
                        aPin.addressOf(0).reinterpret(),
                        NAME_BUF_CAP.toUInt(),
                    ).toInt()
                }.coerceIn(0, NAME_BUF_CAP)
                MaterialLayerItem(
                    id = layerId,
                    name = nameBuf.decodeToString(0, nameLen),
                    kind = ScenePaintLayers.kindLabel(outKind.value.toInt()),
                    visible = outVis.value != 0u,
                    opacity = outOp.value,
                    blendMode = outBlend.value.toInt(),
                    channelMask = outCh.value.toInt(),
                    hasMask = dm_mat_stack_has_mask(stack.ptr, outId.value) != 0,
                    depth = outDepth.value.toInt(),
                    parentGroupId = outParent.value.toInt(),
                    anchorName = if (anchorLen > 0) anchorBuf.decodeToString(0, anchorLen) else null,
                    maskEffects = readMaskEffects(stack, outId.value),
                    filters = readLayerFilters(stack, outId.value),
                )
            }
        }
    }

    /** See [strokeLayer]. */
    internal fun strokeLayer(set: PaintSet, stack: NativeMaterialStackHandle, mask: Boolean, chosen: Int? = chosenLayer(set)): Int =
        strokeLayer(
            set,
            chosen,
            mask,
            read = { readNativeLayerIdKinds(stack) },
            addPaintLayer = { dm_mat_stack_add_paint_layer(stack.ptr).toInt() },
        )

    /** The textures of a set that shows. One of another look gets none until it does. */
    internal fun packStackTextures(set: PaintSet, stack: NativeMaterialStackHandle, updateStrokeCount: Boolean = true): PbrTextureSet {
        if (!doc.shows(set)) return PbrTextureSet()
        memoryLimit.touch(set)
        val w = stack.width
        val h = stack.height
        val count = w * h
        if (updateStrokeCount) {
            val strokes = dm_mat_stack_stroke_count(stack.ptr).toInt()
            if (doc.paintStrokeCount != strokes) doc.paintStrokeCount = strokes
        }
        val previous = reusableTextures[set]
        val (textures, needsRecreate) = resolveOrCreateTextureSet(reusableTextures, set, stack)
        val (rectCount, chMask) = packDirtyPbrTiles(stack, textures, count, needsRecreate)
        if (rectCount <= 0) return textures
        val (mergedCount, isFullRect) = markChangedTextures(textures, rectCount, chMask, needsRecreate)
        val outSet = packOpenPbrLobes(set, stack, textures, mergedCount, isFullRect)
        if (needsRecreate || (isFullRect && !strokeOpen)) {
            doc.platform.viewport.primePaintTextures(outSet, previous.takeIf { needsRecreate })
        }
        doc.customChannelSolo?.let { chName ->
            packCustomSoloSync(set, stack, chName)?.let { soloTex ->
                if (doc.customSoloTextures[set] !== soloTex) {
                    doc.customSoloTextures = doc.customSoloTextures + (set to soloTex)
                }
            }
        }
        return outSet
    }

    /** Merges the changed rectangles. Returns how many are left, and whether they cover the whole texture. */
    private fun markChangedTextures(textures: PbrTextureSet, rectCount: Int, channels: Int, all: Boolean): Pair<Int, Boolean> {
        val base = requireNotNull(textures.baseColor)
        val count = coalesceTileRects(tileRects, rectCount)
        val startsAtCorner = tileRects[0] == 0 && tileRects[1] == 0
        val spansTexture = tileRects[2] == base.width && tileRects[RECT_H_IDX] == base.height
        val isFullRect = all || (count == 1 && startsAtCorner && spansTexture)
        // The kernel names the textures whose pixels changed, also when the change covers the whole texture.
        val ch = if (all) -1 else channels
        notifyDirty((ch and PACK_CH_BASE) != 0, base, count, isFullRect)
        notifyDirty((ch and PACK_CH_AORM) != 0, requireNotNull(textures.aorm), count, isFullRect)
        notifyDirty((ch and PACK_CH_NORMAL) != 0, requireNotNull(textures.normal), count, isFullRect)
        notifyDirty((ch and PACK_CH_EMISSIVE) != 0, requireNotNull(textures.emissive), count, isFullRect)
        return count to isFullRect
    }

    private fun packDirtyPbrTiles(
        stack: NativeMaterialStackHandle,
        textures: PbrTextureSet,
        count: Int,
        needsRecreate: Boolean,
    ): Pair<Int, Int> {
        val baseTex = requireNotNull(textures.baseColor)
        val aormTex = requireNotNull(textures.aorm)
        val normalTex = requireNotNull(textures.normal)
        val emTex = requireNotNull(textures.emissive)
        return memScoped {
            val outChMask = alloc<IntVar>()
            val cnt = baseTex.pixels.usePinned { basePin ->
                aormTex.pixels.usePinned { aormPin ->
                    normalTex.pixels.usePinned { nrmPin ->
                        emTex.pixels.usePinned { emPin ->
                            tileRects.usePinned { rectPin ->
                                dm_mat_stack_pack_dirty_pbr_tiles_argb_flipped(
                                    stack.ptr,
                                    basePin.addressOf(0),
                                    aormPin.addressOf(0),
                                    nrmPin.addressOf(0),
                                    emPin.addressOf(0),
                                    count.toUInt(),
                                    if (needsRecreate) 1 else 0,
                                    rectPin.addressOf(0),
                                    MAX_DIRTY_TILE_RECTS.toUInt(),
                                    outChMask.ptr,
                                )
                            }
                        }
                    }
                }
            }
            cnt to outChMask.value
        }
    }

    internal companion object {
        const val NAME_BUF_CAP = 256
        const val MAX_AUTO_TILE_SIZE = 2048

        /** Layers that show the pictures of a model are as detailed as those, up to this. */
        const val MAX_IMPORTED_TILE_SIZE = 4096
        const val DENSE_MESH_TRI_THRESHOLD = 250_000
        const val MAX_DIRTY_TILE_RECTS = 64
        const val RECT_STRIDE = 4
        const val RECT_H_IDX = 3
        const val MAX_RIBBON_POINTS = 256
        const val VEC3_STRIDE = 3
        const val MAX_RIBBON_FLOATS = MAX_RIBBON_POINTS * VEC3_STRIDE
        const val BAKE_AO_RAYS = 16u
        const val BAKE_SEAM_DILATION = 4u
        const val PACK_CH_BASE = 1
        const val PACK_CH_AORM = 2
        const val PACK_CH_NORMAL = 4
        const val PACK_CH_EMISSIVE = 8
        const val PARTICLE_COUNT = 12u
        const val PARTICLE_STEPS = 14u
        const val PARTICLE_GRAVITY = -0.35f
        const val SAMPLE_PBR_COUNT = 6
        const val SAMPLE_METALLIC_IDX = 3
        const val SAMPLE_ROUGH_IDX = 4
        const val SAMPLE_HEIGHT_IDX = 5
        const val MIN_PICK_ROUGHNESS = 0.02f
        const val HALF_HEIGHT = 0.5f
        const val HEIGHT_UNPACK_SCALE = 2f
        const val TEXTURE_2D_DRAG_REFRESH_MS = 150L
        const val USE_CACHED_BRUSH_STAMP = 0xFFFF_FFFFu

        fun detectUdimGridSync(sc: CPointer<DmScene>, set: PaintSet): Pair<Int, Int> = memScoped {
            val cols = alloc<UIntVar>()
            val rows = alloc<UIntVar>()
            val ok = dm_mesh_detect_udim_grid(sc, set.mesh.toULong(), cols.ptr, rows.ptr) != 0
            if (ok) cols.value.toInt().coerceAtLeast(1) to rows.value.toInt().coerceAtLeast(1) else 1 to 1
        }
    }
}

private fun Ditto3dPaintController.dispatchPaintRibbonSync(
    sc: CPointer<DmScene>,
    stack: NativeMaterialStackHandle,
    spec: PaintRibbonSpec,
) {
    val brush = doc.state.paintBrush
    when {
        brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle ->
            dispatchParticleRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.Brush || brush.tool == PaintToolKind.Eraser ->
            dispatchBrushRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.MaskPaint ->
            dispatchMaskRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.Smudge ->
            dispatchSmudgeRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.Clone ->
            dispatchCloneRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.Stencil ->
            dispatchStencilRibbon(sc, stack, spec)
        brush.tool == PaintToolKind.PolygonFill -> {
            val d = spec.baseDab
            dm_mat_stack_polygon_fill_3d(
                stack.ptr,
                sc,
                spec.set.mesh.toULong(),
                d.layerId.toUInt(),
                spec.triIndex.toUInt(),
                brush.polygonFillMode.code.toUInt(),
                0u,
                d.channelMask.toUInt(),
                d.r,
                d.g,
                d.b,
                d.a,
                d.metallic,
                d.roughness,
                d.height,
                1f,
            )
        }
        else -> Unit
    }
}

private fun Ditto3dPaintController.ensureCustomChannelsSync(set: PaintSet, stack: NativeMaterialStackHandle) {
    for ((name, storage) in channelStorages()) {
        if (registeredCustomChannels.put(set to name, storage) != storage) stack.registerCustomChannel(name, storage)
    }
}

internal fun NativeMaterialStackHandle.registerCustomChannel(name: String, storage: ChannelStorage): Int = with(storage) {
    val hdr = if (unclamped) 1u else 0u
    dm_mat_stack_register_custom_channel(ptr, name, default, default, default, 1f, depth.toUInt(), space.toUInt(), hdr)
}

private fun Ditto3dPaintController.dispatchBrushRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    dm_mat_stack_set_brush_alignment(stack.ptr, brush.alignmentCode(materials).toUInt())
    layDabs(sc, stack, spec) { laid ->
        val d = laid.dab
        if (d.channelMask != 0 || d.eraser) {
            dispatchStandardBrushRibbon(sc, stack, spec, copyRibbonPoints(laid.points), d)
        }
        dispatchCustomChannelRibbon(sc, stack, spec, laid.points, d)
    }
}

/** Has [lay] lay the dabs of [spec] with the tip turned as each wants it. */
private fun Ditto3dPaintController.layDabs(
    sc: CPointer<DmScene>,
    stack: NativeMaterialStackHandle,
    spec: PaintRibbonSpec,
    lay: (BrushDabs) -> Unit,
) {
    val brush = doc.state.paintBrush
    val tip = if (brush.turnsTip) brushTip() else null
    for (laid in brush.dabs(spec, hasTip = tip != null)) {
        if (tip != null && laid.turn != null) {
            val (x, y, z) = laid.points.first()
            val path = laid.ahead?.let {
                dm_mat_stack_brush_path_angle(stack.ptr, sc, spec.set.mesh.toULong(), x, y, z, it.x, it.y, it.z, spec.baseDab.radius)
            } ?: 0f
            syncBrushTip(spec.set, stack, tip, path + laid.turn)
        }
        lay(laid)
    }
    if (tip != null) syncBrushTip(spec.set, stack, tip, brush.angleRad)
}

private fun readNativeLayerIdKinds(stack: NativeMaterialStackHandle): List<MaterialLayerItem> {
    val count = dm_mat_stack_layer_count(stack.ptr).toInt()
    if (count <= 0) return emptyList()
    return memScoped {
        val outId = alloc<UIntVar>()
        val outKind = alloc<UIntVar>()
        List(count) { idx ->
            dm_mat_stack_layer_info(stack.ptr, idx.toUInt(), outId.ptr, outKind.ptr, null, null, null, null, null, 0u)
            MaterialLayerItem(outId.value.toInt(), "", ScenePaintLayers.kindLabel(outKind.value.toInt()))
        }
    }
}

private const val KEEP_CACHED_BRUSH_ALPHA = 0xFFFF_FFFFu

private fun resolveOrCreateTextureSet(
    known: MutableMap<PaintSet, PbrTextureSet>,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
): Pair<PbrTextureSet, Boolean> {
    val (w, h) = stack.width to stack.height
    val count = w * h
    val existing = known[set]
    val matches = existing != null &&
        existing.baseColor?.width == w &&
        existing.baseColor?.height == h &&
        existing.udimCols == stack.udimCols &&
        existing.udimRows == stack.udimRows
    if (matches) return existing to false
    val created = PbrTextureSet(
        baseColor = Texture2D(w, h, IntArray(count)),
        aorm = Texture2D(w, h, IntArray(count)),
        emissive = Texture2D(w, h, IntArray(count)),
        normal = Texture2D(w, h, IntArray(count)),
        udimCols = stack.udimCols,
        udimRows = stack.udimRows,
        hasGlowStrength = true,
    )
    known[set] = created
    return created to true
}

internal fun Ditto3dPaintController.syncBrushTip(set: PaintSet, stack: NativeMaterialStackHandle, tip: BrushTip?, angle: Float) {
    if (tip == null || tip.pixels.isEmpty()) {
        dm_mat_stack_set_brush_alpha(stack.ptr, 0u, 0u, null, angle)
        pushedBrushAlphas[set] = null
        return
    }
    if (pushedBrushAlphas[set] === tip.pixels) {
        dm_mat_stack_set_brush_alpha(stack.ptr, KEEP_CACHED_BRUSH_ALPHA, 0u, null, angle)
        return
    }
    tip.pixels.usePinned { pin ->
        dm_mat_stack_set_brush_alpha(stack.ptr, tip.width.toUInt(), tip.height.toUInt(), pin.addressOf(0), angle)
    }
    pushedBrushAlphas[set] = tip.pixels
}

private fun Ditto3dPaintController.syncCachedBrushStamp(set: PaintSet, stack: NativeMaterialStackHandle, link: MaterialLink?): Boolean {
    val data = link?.let(materials::find)
    if (data == null) {
        if (pushedBrushStamps[set] != null) {
            dm_mat_stack_set_brush_material_maps(stack.ptr, 0u, 0u, null, null, null)
            pushedBrushStamps[set] = null
        }
        return false
    }
    if (pushedBrushStamps[set] != data) {
        val maps = resolveMaterialMaps(data.link()) ?: return false
        maps.baseArgb.usePinned { bp ->
            maps.aormArgb.usePinned { ap ->
                maps.emissiveArgb.usePinned { ep ->
                    dm_mat_stack_set_brush_material_maps(
                        stack.ptr,
                        maps.width.toUInt(),
                        maps.height.toUInt(),
                        bp.addressOf(0),
                        ap.addressOf(0),
                        ep.addressOf(0),
                    )
                }
            }
        }
        if (SubstanceMaps.isReady(data)) pushedBrushStamps[set] = data
    }
    return true
}

private fun Ditto3dPaintController.dispatchStandardBrushRibbon(
    sc: CPointer<DmScene>,
    stack: NativeMaterialStackHandle,
    spec: PaintRibbonSpec,
    count: Int,
    d: PaintDab3dParams,
) {
    val brush = doc.state.paintBrush
    val useCachedStamp = syncCachedBrushStamp(spec.set, stack, brush.materialLink)
    val sym = spec.sym
    val texW = if (useCachedStamp) Ditto3dPaintController.USE_CACHED_BRUSH_STAMP else 0u
    ribbonPoints.usePinned { ptPin ->
        dm_mat_stack_paint_3d_material_ribbon(
            stack.ptr,
            sc,
            spec.set.mesh.toULong(),
            d.layerId.toUInt(),
            ptPin.addressOf(0),
            count.toUInt(),
            d.channelMask.toUInt(),
            d.r,
            d.g,
            d.b,
            d.a,
            d.metallic,
            d.roughness,
            d.height,
            d.radius,
            d.strength,
            d.falloff.code.toUInt(),
            d.symmetryMask.toUInt(),
            sym.origin.x,
            sym.origin.y,
            sym.origin.z,
            sym.effectiveRadialCount.toUInt(),
            sym.radialAxis.toUInt(),
            if (d.eraser) 1u else 0u,
            brush.materialTiling,
            texW,
            0u,
            null,
            null,
            null,
        )
    }
}

private fun Ditto3dPaintController.dispatchCustomChannelRibbon(
    sc: CPointer<DmScene>,
    stack: NativeMaterialStackHandle,
    spec: PaintRibbonSpec,
    points: List<Vec3>,
    d: PaintDab3dParams,
) {
    val active = customBrushChannels(d.channelMask)
    if (active.isEmpty()) return
    openPbrInactiveSets.remove(spec.set)
    ensureCustomChannelsSync(spec.set, stack)
    for (channel in active) {
        val v = if (d.eraser) channel.default else channel.value
        for (pt in points) {
            dm_mat_stack_paint_custom_3d_dab(
                stack.ptr,
                sc,
                spec.set.mesh.toULong(),
                d.layerId.toUInt(),
                channel.name,
                pt.x,
                pt.y,
                pt.z,
                v,
                v,
                v,
                1f,
                d.radius,
                d.strength,
                d.falloff.code.toUInt(),
                d.symmetryMask.toUInt(),
            )
        }
    }
}

private fun Ditto3dPaintController.dispatchMaskRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val targetValue = if (brush.maskPaintWhite && !spec.useEraser) 1f else 0f
    layDabs(sc, stack, spec) { laid ->
        val count = copyRibbonPoints(laid.points)
        ribbonPoints.usePinned { ptPin ->
            dm_mat_stack_paint_mask_3d_ribbon(
                stack.ptr,
                sc,
                spec.set.mesh.toULong(),
                laid.dab.layerId.toUInt(),
                ptPin.addressOf(0),
                count.toUInt(),
                targetValue,
                laid.dab.radius,
                laid.dab.strength,
                laid.dab.falloff.code.toUInt(),
                spec.sym.axisMask.toUInt(),
            )
        }
    }
}

private fun Ditto3dPaintController.dispatchSmudgeRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val d = spec.baseDab
    for (i in spec.points.indices) {
        val pt = spec.points[i]
        val prev = if (i > 0) spec.points[i - 1] else spec.from ?: pt
        dm_mat_stack_paint_3d_smudge(
            stack.ptr,
            sc,
            spec.set.mesh.toULong(),
            d.layerId.toUInt(),
            prev.x,
            prev.y,
            prev.z,
            pt.x,
            pt.y,
            pt.z,
            d.radius,
            d.strength,
            d.falloff.code.toUInt(),
        )
    }
}

private fun Ditto3dPaintController.dispatchParticleRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val d = spec.baseDab
    for (pt in spec.points) {
        dm_mat_stack_paint_particle_brush(
            stack.ptr,
            sc,
            spec.set.mesh.toULong(),
            d.layerId.toUInt(),
            pt.x,
            pt.y,
            pt.z,
            brush.particleKind.code.toUInt(),
            Ditto3dPaintController.PARTICLE_COUNT,
            Ditto3dPaintController.PARTICLE_STEPS,
            0f,
            Ditto3dPaintController.PARTICLE_GRAVITY,
            0f,
            brush.baseR,
            brush.baseG,
            brush.baseB,
            1f,
            brush.metallic,
            brush.roughness,
            (brush.height * Ditto3dPaintController.HALF_HEIGHT + Ditto3dPaintController.HALF_HEIGHT).coerceIn(0f, 1f),
            d.radius,
            d.strength,
            pt.particleSeed().toUInt(),
        )
    }
}

private fun Ditto3dPaintController.pickSurfaceMaterialSync(
    sc: CPointer<DmScene>,
    stack: NativeMaterialStackHandle,
    set: PaintSet,
    hitPos: Vec3,
) {
    val out = FloatArray(Ditto3dPaintController.SAMPLE_PBR_COUNT)
    val ok = out.usePinned { pin ->
        dm_mat_stack_sample_pbr_at_world(stack.ptr, sc, set.mesh.toULong(), hitPos.x, hitPos.y, hitPos.z, pin.addressOf(0)) != 0
    }
    if (!ok) return
    val brush = doc.state.paintBrush
    doc.state = doc.state.copy(
        paintBrush = brush.copy(
            materialPresetName = null,
            materialId = null,
            baseR = out[0].coerceIn(0f, 1f),
            baseG = out[1].coerceIn(0f, 1f),
            baseB = out[2].coerceIn(0f, 1f),
            metallic = out[Ditto3dPaintController.SAMPLE_METALLIC_IDX].coerceIn(0f, 1f),
            roughness = out[Ditto3dPaintController.SAMPLE_ROUGH_IDX].coerceIn(Ditto3dPaintController.MIN_PICK_ROUGHNESS, 1f),
            height = (out[Ditto3dPaintController.SAMPLE_HEIGHT_IDX] * Ditto3dPaintController.HEIGHT_UNPACK_SCALE - 1f).coerceIn(-1f, 1f),
        ),
    )
    doc.announce(Ditto3dStrings.paintPickedMaterial())
}

private fun Ditto3dPaintController.packCustomSoloSync(set: PaintSet, stack: NativeMaterialStackHandle, channelName: String): Texture2D? {
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (count <= 0) return null
    val existing = doc.customSoloTextures[set]?.takeIf { it.width == w && it.height == h }
    val tex = existing ?: Texture2D(w, h, IntArray(count))
    val ok = tex.pixels.usePinned { pin ->
        dm_mat_stack_pack_custom_channel_argb_flipped(stack.ptr, channelName, pin.addressOf(0), count.toUInt()) != 0
    }
    if (!ok) return null
    tex.bumpRevision()
    return tex
}

private fun Ditto3dPaintController.packOpenPbrLobes(
    set: PaintSet,
    stack: NativeMaterialStackHandle,
    textures: PbrTextureSet,
    rectCount: Int,
    isFullRect: Boolean,
): PbrTextureSet {
    val existing = textures.openPbr
    if (existing == null) {
        val hasCustom = doc.paint.customChannels.isNotEmpty() || doc.state.projectSettings.channels.any { !it.builtIn }
        if (!hasCustom || set in openPbrInactiveSets) return textures
    }
    val baseTex = requireNotNull(textures.baseColor)
    val count = stack.width * stack.height
    val lobeTex = existing ?: Texture2D(stack.width, stack.height, IntArray(count))
    val active = lobeTex.pixels.usePinned { lobePin ->
        baseTex.pixels.usePinned { basePin ->
            tileRects.usePinned { rectPin ->
                dm_mat_stack_pack_openpbr_lobes_argb_flipped(
                    stack.ptr,
                    lobePin.addressOf(0),
                    basePin.addressOf(0),
                    count.toUInt(),
                    rectPin.addressOf(0),
                    rectCount.toUInt(),
                ) != 0
            }
        }
    }
    if (!active) {
        if (existing == null) openPbrInactiveSets.add(set)
        return textures
    }
    notifyDirty(true, lobeTex, rectCount, isFullRect || existing == null)
    return if (existing != null) textures else textures.copy(openPbr = lobeTex).also { reusableTextures[set] = it }
}

private fun coalesceTileRects(rects: IntArray, count: Int): Int {
    if (count <= 1) return count
    sortRectsByYX(rects, count)
    val horizCount = mergeHorizontalRects(rects, count)
    if (horizCount <= 1) return horizCount
    sortRectsByXWY(rects, horizCount)
    return mergeVerticalRects(rects, horizCount)
}

private fun sortRectsByYX(rects: IntArray, count: Int) {
    val stride = Ditto3dPaintController.RECT_STRIDE
    val hOff = Ditto3dPaintController.RECT_H_IDX
    for (i in 1 until count) {
        val x = rects[i * stride]
        val y = rects[i * stride + 1]
        val w = rects[i * stride + 2]
        val h = rects[i * stride + hOff]
        var j = i - 1
        while (j >= 0) {
            val jb = j * stride
            val jy = rects[jb + 1]
            if (jy < y || (jy == y && rects[jb] <= x)) break
            copyRectSlot(rects, jb, jb + stride)
            j--
        }
        val dst = (j + 1) * stride
        rects[dst] = x
        rects[dst + 1] = y
        rects[dst + 2] = w
        rects[dst + hOff] = h
    }
}

private fun sortRectsByXWY(rects: IntArray, count: Int) {
    val stride = Ditto3dPaintController.RECT_STRIDE
    val hOff = Ditto3dPaintController.RECT_H_IDX
    for (i in 1 until count) {
        val x = rects[i * stride]
        val y = rects[i * stride + 1]
        val w = rects[i * stride + 2]
        val h = rects[i * stride + hOff]
        var j = i - 1
        while (j >= 0) {
            val jb = j * stride
            val jx = rects[jb]
            val jw = rects[jb + 2]
            val ordered = jx < x || (jx == x && (jw < w || (jw == w && rects[jb + 1] <= y)))
            if (ordered) break
            copyRectSlot(rects, jb, jb + stride)
            j--
        }
        val dst = (j + 1) * stride
        rects[dst] = x
        rects[dst + 1] = y
        rects[dst + 2] = w
        rects[dst + hOff] = h
    }
}

private fun mergeHorizontalRects(rects: IntArray, count: Int): Int {
    val stride = Ditto3dPaintController.RECT_STRIDE
    val hOff = Ditto3dPaintController.RECT_H_IDX
    var out = 0
    for (i in 1 until count) {
        val ob = out * stride
        val ib = i * stride
        val ox = rects[ob]
        val ow = rects[ob + 2]
        val ix = rects[ib]
        if (rects[ob + 1] == rects[ib + 1] && rects[ob + hOff] == rects[ib + hOff] && ix <= ox + ow) {
            rects[ob + 2] = maxOf(ox + ow, ix + rects[ib + 2]) - ox
        } else {
            out++
            if (out != i) copyRectSlot(rects, ib, out * stride)
        }
    }
    return out + 1
}

private fun mergeVerticalRects(rects: IntArray, count: Int): Int {
    val stride = Ditto3dPaintController.RECT_STRIDE
    val hOff = Ditto3dPaintController.RECT_H_IDX
    var out = 0
    for (i in 1 until count) {
        val ob = out * stride
        val ib = i * stride
        val oy = rects[ob + 1]
        val oh = rects[ob + hOff]
        val iy = rects[ib + 1]
        if (rects[ob] == rects[ib] && rects[ob + 2] == rects[ib + 2] && iy <= oy + oh) {
            rects[ob + hOff] = maxOf(oy + oh, iy + rects[ib + hOff]) - oy
        } else {
            out++
            if (out != i) copyRectSlot(rects, ib, out * stride)
        }
    }
    return out + 1
}

private fun copyRectSlot(rects: IntArray, src: Int, dst: Int) {
    rects[dst] = rects[src]
    rects[dst + 1] = rects[src + 1]
    rects[dst + 2] = rects[src + 2]
    rects[dst + Ditto3dPaintController.RECT_H_IDX] = rects[src + Ditto3dPaintController.RECT_H_IDX]
}

private fun Ditto3dPaintController.notifyDirty(dirty: Boolean, tex: Texture2D, rectCount: Int, isFullRect: Boolean) {
    if (!dirty) return
    if (isFullRect) tex.bumpRevision() else tex.markDirtyRects(tileRects, rectCount)
}

private fun Ditto3dPaintController.copyRibbonPoints(points: List<Vec3>): Int {
    val count = points.size.coerceAtMost(Ditto3dPaintController.MAX_RIBBON_POINTS)
    for (i in 0 until count) {
        val pt = points[i]
        val o = i * Ditto3dPaintController.VEC3_STRIDE
        ribbonPoints[o] = pt.x
        ribbonPoints[o + 1] = pt.y
        ribbonPoints[o + 2] = pt.z
    }
    return count
}

internal fun setFillPixels(stackPtr: CPointer<DmMaterialStack>, layerId: Int, maps: FillMapPixels) {
    maps.baseArgb.usePinned { bp ->
        maps.aormArgb.usePinned { ap ->
            maps.emissiveArgb.usePinned { ep ->
                dm_mat_stack_set_fill_pbr_maps(
                    stackPtr,
                    layerId.toUInt(),
                    maps.width.toUInt(),
                    maps.height.toUInt(),
                    bp.addressOf(0),
                    ap.addressOf(0),
                    ep.addressOf(0),
                )
            }
        }
    }
}

private fun nameImportedLayer(stackPtr: CPointer<DmMaterialStack>, layerId: Int) {
    val nameBytes = ScenePaintLayers.IMPORTED_MATERIAL_LAYER_NAME.encodeToByteArray()
    nameBytes.usePinned { pin ->
        dm_mat_stack_rename_layer(
            stackPtr,
            layerId.toUInt(),
            pin.addressOf(0).reinterpret<UByteVar>(),
            nameBytes.size.convert<size_t>(),
        )
    }
}

private fun flipPixelsY(pixels: IntArray?, w: Int, h: Int, fallback: Int): IntArray {
    val count = w * h
    val out = IntArray(count)
    if (pixels != null && pixels.size >= count) {
        for (y in 0 until h) {
            pixels.copyInto(out, destinationOffset = y * w, startIndex = (h - 1 - y) * w, endIndex = (h - y) * w)
        }
    } else {
        out.fill(fallback)
    }
    return out
}

private data class NativeThreeMfRequest(
    val meshId: Long,
    val modelName: String,
    val maxColors: Int,
    val scaleToMm: Float,
    val maxSubdiv: Int,
    val paintMode: Int,
)

private suspend fun Ditto3dPaintController.exportNativePaintedThreeMf(req: NativeThreeMfRequest, sets: List<PaintSet>): ByteArray =
    doc.actor.runOnKernel { sc ->
        val painted = evaluatedStacks(sets)
        memScoped {
            val lenVar = alloc<size_tVar>()
            val ptr = dm_mesh_export_3mf_with_stacks(
                sc,
                req.meshId.toULong(),
                pointers(painted),
                painted.size.toUInt(),
                req.modelName.takeIf { it.isNotBlank() },
                req.maxColors.toUInt(),
                req.scaleToMm,
                req.maxSubdiv.toUInt(),
                req.paintMode.toUInt(),
                lenVar.ptr,
            )
            NativeSceneActor.copyAndFreeBytes(ptr, lenVar.value.toLong())
        }
    }

private suspend fun Ditto3dPaintController.syncNativeMeshUvGutter(meshId: Long) {
    val updated = doc.actor.runOnKernel { sc ->
        stacks.entries.mapNotNull { (set, stack) ->
            if (set.mesh != meshId) return@mapNotNull null
            val before = reusableTextures[set]?.baseColor?.revision
            dm_mat_stack_sync_uv_gutter(stack.ptr, sc, meshId.toULong())
            dm_mat_stack_evaluate_dirty(stack.ptr)
            val textures = packStackTextures(set, stack, updateStrokeCount = false)
            if (textures.baseColor?.revision != before) set to textures else null
        }
    }
    for ((set, textures) in updated) {
        if (picturesOf(set) == null) attachTexture(set, textures)
    }
}
