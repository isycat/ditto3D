@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmMaterialStack
import cnames.structs.DmScene
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.cinterop.DmUvOverlayView
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_mesh_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_vertex_colors
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_begin_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_channel_ptr
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_displace_mesh
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_end_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_has_mask
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_count
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_hierarchy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_layer_info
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
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_push_undo_snapshot
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_register_custom_channel
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_rename_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_reproject_strokes
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sample_pbr_at_world
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_alignment
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_alpha
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_emissive
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_front_face
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_hardness
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_material_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_symmetry_frame
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_fill_pbr_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_seam_blend
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_stroke_count
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_detect_udim_grid
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_export_3mf_with_mode
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_has_uvs
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_uv_overlay
import com.isycat.ditto3d.kernel.cinterop.dm_uv_smart_project
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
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
    fun refreshDimensions() {
        memScoped {
            val outW = alloc<UIntVar>()
            val outH = alloc<UIntVar>()
            dm_mat_stack_channel_ptr(ptr, 0u, outW.ptr, outH.ptr)
            val w = outW.value.toInt()
            val h = outH.value.toInt()
            if (w > 0 && h > 0) {
                width = w
                height = h
            }
        }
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
    internal val stacks = HashMap<Long, NativeMaterialStackHandle>()
    internal val reusableTextures = HashMap<Long, PbrTextureSet>()
    internal val cachedMaterialMaps = HashMap<String, Pair<DittoMatData, NativeMaterialMaps>>()
    internal val pushedBrushStamps = HashMap<Long, DittoMatData?>()
    internal val bakedMeshes = HashSet<Long>()
    internal val registeredCustomChannels = HashSet<Pair<Long, String>>()
    internal val openPbrInactiveMeshes = HashSet<Long>()
    internal val ribbonPoints = FloatArray(MAX_RIBBON_FLOATS)
    internal val tileRects = IntArray(MAX_DIRTY_TILE_RECTS * RECT_STRIDE)
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null

    override suspend fun resizeStack(meshId: Long, resolution: Int): Pair<Int, PbrTextureSet> = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        val (cols, rows) = detectUdimGridSync(sc, meshId)
        val replayed = dm_mat_stack_reproject_strokes(
            stack.ptr,
            sc,
            meshId.toULong(),
            resolution.toUInt(),
            resolution.toUInt(),
            cols.toUInt(),
            rows.toUInt(),
        ).toInt()
        stack.udimCols = cols
        stack.udimRows = rows
        stack.refreshDimensions()
        bakedMeshes.remove(meshId)
        reusableTextures.remove(meshId)
        openPbrInactiveMeshes.remove(meshId)
        pushedBrushStamps.remove(meshId)
        replayed to packStackTextures(meshId, stack)
    }

    override suspend fun displace(meshId: Long, strength: Float, midlevel: Float): Int = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        dm_mat_stack_evaluate_dirty(stack.ptr)
        dm_mat_stack_displace_mesh(stack.ptr, sc, meshId.toULong(), strength, midlevel).toInt()
    }

    override suspend fun setAlpha(meshId: Long, width: Int, height: Int, values: FloatArray?, angle: Float) {
        doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, meshId)
            val validSize = width > 0 && height > 0
            if (validSize && values != null && values.size >= width * height) {
                values.usePinned { pin ->
                    dm_mat_stack_set_brush_alpha(stack.ptr, width.toUInt(), height.toUInt(), pin.addressOf(0), angle)
                }
            } else {
                dm_mat_stack_set_brush_alpha(stack.ptr, 0u, 0u, null, angle)
            }
        }
    }

    override suspend fun reprojectAfterUvChange(meshId: Long, saveUndo: Boolean): PbrTextureSet? = doc.actor.runOnKernel { sc ->
        val stack = stacks[meshId] ?: return@runOnKernel null
        val shape = paintTileShape(detectUdimGridSync(sc, meshId).first)
        bakedMeshes.remove(meshId)
        if (saveUndo) dm_mat_stack_push_undo_snapshot(stack.ptr)
        dm_mat_stack_reproject_strokes(
            stack.ptr,
            sc,
            meshId.toULong(),
            shape.tileSize.toUInt(),
            shape.tileSize.toUInt(),
            shape.columns.toUInt(),
            1u,
        )
        stack.udimCols = shape.columns
        stack.udimRows = 1
        stack.refreshDimensions()
        reusableTextures.remove(meshId)
        openPbrInactiveMeshes.remove(meshId)
        pushedBrushStamps.remove(meshId)
        packStackTextures(meshId, stack)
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
    )

    internal fun ensureStackSync(sc: CPointer<DmScene>, meshId: Long): NativeMaterialStackHandle {
        stacks[meshId]?.let { return it }
        val uid = meshId.toULong()
        val hasUvs = dm_mesh_has_uvs(sc, uid) != 0
        if (!hasUvs) {
            dm_uv_smart_project(sc, uid, SMART_ANGLE_RAD, SMART_MARGIN)
        }
        val importedMaps = if (meshId !in reusableTextures) {
            doc.texturesByMesh[meshId]?.firstOrNull()?.takeIf { it.hasAny }?.let(::prepareImportedFillMaps)
        } else {
            null
        }
        val shape = paintTileShape(detectUdimGridSync(sc, meshId).first)
        val tileSize = resolveInitialTileSize(shape.tileSize, shape.columns, importedMaps, meshId)
        val ptr = requireNotNull(dm_mat_stack_create_udim(tileSize.toUInt(), tileSize.toUInt(), shape.columns.toUInt(), 1u))
        val handle = NativeMaterialStackHandle(ptr, tileSize * shape.columns, tileSize, shape.columns, 1)
        dm_mat_stack_set_seam_blend(ptr, doc.state.paintBrush.seamBlendPx.toUInt())
        val paintId = initializePaintLayers(
            meshId,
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
                if (importedMaps != null) {
                    applyImportedFillMaps(ptr, fillId, importedMaps)
                }
                fillId
            },
            { dm_mat_stack_add_paint_layer(ptr).toInt() },
        )
        dm_mat_stack_sync_uv_gutter(ptr, sc, uid)
        if (importedMaps == null && dm_mat_stack_bake_vertex_colors(ptr, sc, uid, paintId.toUInt()) != 0) {
            val topPaintId = dm_mat_stack_add_paint_layer(ptr).toInt()
            if (doc.state.activeObjectId == meshId) doc.activePaintLayerId = topPaintId
        }
        ensureCustomChannelsSync(meshId, handle)
        dm_mat_stack_evaluate_dirty(ptr)
        handle.refreshDimensions()
        stacks[meshId] = handle
        openPbrInactiveMeshes.remove(meshId)
        return handle
    }

    private fun resolveInitialTileSize(baseTileSize: Int, columns: Int, importedMaps: ImportedFillMaps?, meshId: Long): Int {
        if (columns > 1) return baseTileSize
        if (importedMaps != null) {
            return maxOf(baseTileSize, importedMaps.width, importedMaps.height).coerceIn(MIN_TILE_RES, MAX_AUTO_TILE_SIZE)
        }
        val tris = doc.state.objectById(meshId)?.triangleCount ?: 0
        return if (tris > DENSE_MESH_TRI_THRESHOLD) maxOf(baseTileSize, MAX_AUTO_TILE_SIZE) else baseTileSize
    }

    internal fun ensureBakedSync(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, meshId: Long) {
        if (bakedMeshes.add(meshId)) {
            dm_mat_stack_bake_mesh_maps(stack.ptr, sc, meshId.toULong(), BAKE_AO_RAYS, BAKE_SEAM_DILATION)
        }
    }

    override suspend fun beginPaintStroke(meshId: Long) {
        doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, meshId)
            val layerId = resolveTargetLayerId(stack, doc.state.paintBrush.tool)
            dm_mat_stack_begin_paint_stroke(stack.ptr, layerId.toUInt())
        }
    }

    override suspend fun endPaintStroke(meshId: Long): Pair<Boolean, Int?> {
        last2dRevMark = null
        val result = doc.actor.runOnKernel {
            val stack = stacks[meshId] ?: return@runOnKernel (false to null)
            val recorded = dm_mat_stack_end_paint_stroke(stack.ptr) != 0
            recorded to dm_mat_stack_stroke_count(stack.ptr).toInt()
        }
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        return result
    }

    private class NativeRibbonCall(val meshId: Long, val points: List<Vec3>, val triIndex: Int, val recordUndo: Boolean, val pen: PaintPen)

    override suspend fun paintRibbon(
        meshId: Long,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pressure: Float,
        isStylus: Boolean,
        isEraser: Boolean,
    ): PbrTextureSet = doc.actor.runOnKernel { sc ->
        applyPaintRibbonSync(sc, NativeRibbonCall(meshId, points, triIndex, recordUndo, PaintPen(pressure, isStylus, isEraser)))
    }

    override suspend fun stepPaintDragAndRender(
        request: PaintDragStepRequest,
        buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
    ): PaintDragStepOutcome? {
        val snap = doc.state
        val baseTexMap = doc.texturesByMesh
        return doc.actor.runOnKernel { sc ->
            val hit = dm_mesh_raycast(
                sc,
                request.meshId.toULong(),
                request.ray.ox,
                request.ray.oy,
                request.ray.oz,
                request.ray.dx,
                request.ray.dy,
                request.ray.dz,
                request.ray.tMax,
            ).useContents {
                if (hit == 0u) null else RayHit(t, tri_index.toInt(), face_index.toInt(), pos_x, pos_y, pos_z, norm_x, norm_y, norm_z)
            } ?: return@runOnKernel null
            val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
            val dist = (hitPos - request.prevDab).length()
            if (dist < request.minDist) return@runOnKernel null
            val pts = buildPoints(request.prevDab, hitPos, dist)
            val pen = PaintPen(request.pressure, request.isStylus, request.isEraser)
            val tex = applyPaintRibbonSync(sc, NativeRibbonCall(request.meshId, pts, hit.triIndex, recordUndo = false, pen = pen))
            val existing = baseTexMap[request.meshId]?.firstOrNull()
            val texMap = if (existing === tex) baseTexMap else baseTexMap + (request.meshId to listOf(tex))
            doc.platform.renderImmediately(sc, snap, texMap)
            PaintDragStepOutcome(
                hitPos = hitPos,
                hitNormal = Vec3(hit.normX, hit.normY, hit.normZ),
                textures = tex,
                rendered = true,
            )
        }
    }

    private fun applyPaintRibbonSync(sc: CPointer<DmScene>, call: NativeRibbonCall): PbrTextureSet {
        val stack = ensureStackSync(sc, call.meshId)
        val brush = doc.state.paintBrush
        if (call.points.isEmpty()) return packStackTextures(call.meshId, stack)
        val layerId = resolveTargetLayerId(stack, brush.tool)
        val spec = ribbonSpec(call.meshId, call.points, call.triIndex, layerId, call.recordUndo, call.pen)
        if (brush.tool == PaintToolKind.Eyedropper) {
            call.points.lastOrNull()?.let { pickSurfaceMaterialSync(sc, stack, call.meshId, it) }
            return packStackTextures(call.meshId, stack)
        }
        val sym = spec.sym
        val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
        dm_mat_stack_set_brush_emissive(stack.ptr, brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
        val eye = doc.camera.facing()
        dm_mat_stack_set_brush_front_face(stack.ptr, if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z)
        dm_mat_stack_set_brush_hardness(stack.ptr, brush.falloffHardness)
        dm_mat_stack_set_brush_symmetry_frame(
            stack.ptr,
            sym.origin.x,
            sym.origin.y,
            sym.origin.z,
            sym.effectiveRadialCount.toUInt(),
            sym.radialAxis.toUInt(),
        )
        dispatchPaintRibbonSync(sc, stack, spec)
        return packStackTextures(call.meshId, stack, updateStrokeCount = false)
    }

    override suspend fun readStack(meshId: Long): Pair<List<MaterialLayerItem>, PbrTextureSet> = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        readMaterialLayers(stack) to packStackTextures(meshId, stack)
    }

    override suspend fun executeEdit(meshId: Long, edit: LayerEdit, saveUndo: Boolean): LayerEditResult = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        if (saveUndo) dm_mat_stack_push_undo_snapshot(stack.ptr)
        val id = editNativeStack(sc, meshId, stack, edit)
        openPbrInactiveMeshes.remove(meshId)
        dm_mat_stack_evaluate_dirty(stack.ptr)
        LayerEditResult(id, readMaterialLayers(stack), packStackTextures(meshId, stack))
    }

    override suspend fun paint2dDabsFast(meshId: Long, edit: LayerEdit.Dabs2d): PbrTextureSet = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        apply2dDabsSync(stack, edit)
        packStackTextures(meshId, stack, updateStrokeCount = false)
    }

    private fun apply2dDabsSync(stack: NativeMaterialStackHandle, edit: LayerEdit.Dabs2d) {
        with(edit.brush) {
            val layerId = edit.selected.takeIf { edit.mask } ?: resolvePaintableLayerId(stack)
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

    override suspend fun refreshCustomSoloTexture(meshId: Long, channelName: String?) {
        if (channelName == null) {
            doc.customSoloTextures = doc.customSoloTextures - meshId
            return
        }
        val tex = doc.actor.runOnKernel { sc ->
            val stack = ensureStackSync(sc, meshId)
            dm_mat_stack_evaluate_dirty(stack.ptr)
            packCustomSoloSync(meshId, stack, channelName)
        }
        if (tex != null) doc.customSoloTextures = doc.customSoloTextures + (meshId to tex)
    }

    override suspend fun customChannelPreview(meshId: Long, channelName: String): Texture2D? = doc.actor.runOnKernel {
        val stack = stacks[meshId] ?: return@runOnKernel null
        dm_mat_stack_evaluate_dirty(stack.ptr)
        val count = stack.width * stack.height
        if (count <= 0) return@runOnKernel null
        val tex = Texture2D(stack.width, stack.height, IntArray(count))
        val ok = tex.pixels.usePinned { pin ->
            dm_mat_stack_pack_custom_channel_argb_flipped(stack.ptr, channelName, pin.addressOf(0), count.toUInt()) != 0
        }
        tex.takeIf { ok }
    }

    override fun attachTexture(meshId: Long, textures: PbrTextureSet) = attachTextureAfterDrag(meshId, textures, rendered = false)

    override fun attachTextureAfterDrag(meshId: Long, textures: PbrTextureSet, rendered: Boolean) {
        if (doc.texturesByMesh[meshId]?.firstOrNull() !== textures) {
            doc.texturesByMesh = doc.texturesByMesh + (meshId to listOf(textures))
        }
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
        reusableTextures.clear()
        cachedMaterialMaps.clear()
        pushedBrushStamps.clear()
        bakedMeshes.clear()
        registeredCustomChannels.clear()
        openPbrInactiveMeshes.clear()
        last2dRevMark = null
    }

    internal fun resolveMaterialMaps(presetName: String): NativeMaterialMaps {
        val data = DittoMatRegistry.findByName(presetName)
        cachedMaterialMaps[presetName]?.takeIf { it.first == data }?.let { return it.second }
        val evaluated = DittoMatEvaluator.evaluate(data, size = MAT_MAP_SIZE)
        val base = evaluated.baseColor
        val w = base?.width ?: MAT_MAP_SIZE
        val h = base?.height ?: MAT_MAP_SIZE
        val maps = NativeMaterialMaps(
            width = w,
            height = h,
            baseArgb = flipPixelsY(base?.pixels, w, h, DEFAULT_GREY_ARGB),
            aormArgb = flipPixelsY(evaluated.aorm?.pixels, w, h, DEFAULT_AORM_ARGB),
            emissiveArgb = flipPixelsY(evaluated.emissive?.pixels, w, h, OPAQUE_ALPHA),
        )
        cachedMaterialMaps[presetName] = data to maps
        return maps
    }

    internal fun readMaterialLayers(stack: NativeMaterialStackHandle): List<MaterialLayerItem> {
        val count = dm_mat_stack_layer_count(stack.ptr).toInt()
        if (count <= 0) return emptyList()
        val nameBuf = ByteArray(NAME_BUF_CAP)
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
                val anchorBuf = ByteArray(NAME_BUF_CAP)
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
                )
            }
        }
    }

    internal fun resolvePaintableLayerId(stack: NativeMaterialStackHandle): Int {
        val chosen = doc.activePaintLayerId
        if (chosen != null && doc.materialLayers.any { it.id == chosen && it.kind == "Paint" }) return chosen
        val existing = readMaterialLayers(stack)
        val resolved = existing.firstOrNull { it.id == chosen && it.kind == "Paint" }?.id
            ?: existing.lastOrNull { it.kind == "Paint" }?.id
            ?: dm_mat_stack_add_paint_layer(stack.ptr).toInt()
        if (doc.activePaintLayerId != resolved) doc.activePaintLayerId = resolved
        return resolved
    }

    internal fun resolveTargetLayerId(stack: NativeMaterialStackHandle, tool: PaintToolKind): Int {
        val chosen = doc.activePaintLayerId
        val cachedHit = chosen?.let { id -> doc.materialLayers.firstOrNull { it.id == id } }
            ?.takeIf { tool == PaintToolKind.MaskPaint || it.kind == "Paint" }
        return when {
            cachedHit != null -> cachedHit.id
            tool == PaintToolKind.MaskPaint -> {
                val existing = readMaterialLayers(stack)
                if (chosen != null && existing.any { it.id == chosen }) {
                    chosen
                } else {
                    (existing.lastOrNull()?.id ?: dm_mat_stack_add_paint_layer(stack.ptr).toInt()).also { doc.activePaintLayerId = it }
                }
            }
            else -> resolvePaintableLayerId(stack)
        }
    }

    internal fun packStackTextures(meshId: Long, stack: NativeMaterialStackHandle, updateStrokeCount: Boolean = true): PbrTextureSet {
        val w = stack.width
        val h = stack.height
        val count = w * h
        if (updateStrokeCount) {
            val strokes = dm_mat_stack_stroke_count(stack.ptr).toInt()
            if (doc.paintStrokeCount != strokes) doc.paintStrokeCount = strokes
        }
        val (set, needsRecreate) = resolveOrCreateTextureSet(meshId, stack, w, h, count)
        val (rectCount, chMask) = packDirtyPbrTiles(stack, set, count, needsRecreate)
        if (rectCount <= 0) return set
        val mergedCount = coalesceTileRects(tileRects, rectCount)
        val fullCover = mergedCount == 1 && tileRects[0] == 0 && tileRects[1] == 0 && tileRects[2] == w && tileRects[RECT_H_IDX] == h
        val isFullRect = needsRecreate || fullCover
        val ch = if (isFullRect) -1 else chMask
        val outSet = packOpenPbrLobes(meshId, stack, set, mergedCount, isFullRect)
        notifyDirty((ch and PACK_CH_BASE) != 0, requireNotNull(set.baseColor), mergedCount, isFullRect)
        notifyDirty((ch and PACK_CH_AORM) != 0, requireNotNull(set.aorm), mergedCount, isFullRect)
        notifyDirty((ch and PACK_CH_NORMAL) != 0, requireNotNull(set.normal), mergedCount, isFullRect)
        notifyDirty((ch and PACK_CH_EMISSIVE) != 0, requireNotNull(set.emissive), mergedCount, isFullRect)
        doc.customChannelSolo?.let { chName ->
            packCustomSoloSync(meshId, stack, chName)?.let { soloTex ->
                if (doc.customSoloTextures[meshId] !== soloTex) {
                    doc.customSoloTextures = doc.customSoloTextures + (meshId to soloTex)
                }
            }
        }
        return outSet
    }

    private fun packDirtyPbrTiles(
        stack: NativeMaterialStackHandle,
        set: PbrTextureSet,
        count: Int,
        needsRecreate: Boolean,
    ): Pair<Int, Int> {
        val baseTex = requireNotNull(set.baseColor)
        val aormTex = requireNotNull(set.aorm)
        val normalTex = requireNotNull(set.normal)
        val emTex = requireNotNull(set.emissive)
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

    private fun resolveOrCreateTextureSet(
        meshId: Long,
        stack: NativeMaterialStackHandle,
        w: Int,
        h: Int,
        count: Int,
    ): Pair<PbrTextureSet, Boolean> {
        val existing = reusableTextures[meshId]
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
        )
        reusableTextures[meshId] = created
        return created to true
    }

    internal companion object {
        const val NAME_BUF_CAP = 256
        const val MAX_AUTO_TILE_SIZE = 2048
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

        fun detectUdimGridSync(sc: CPointer<DmScene>, meshId: Long): Pair<Int, Int> = memScoped {
            val cols = alloc<UIntVar>()
            val rows = alloc<UIntVar>()
            val ok = dm_mesh_detect_udim_grid(sc, meshId.toULong(), cols.ptr, rows.ptr) != 0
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
                spec.meshId.toULong(),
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

private fun Ditto3dPaintController.ensureCustomChannelsSync(meshId: Long, stack: NativeMaterialStackHandle) {
    for (ch in doc.state.projectSettings.customChannels()) {
        if (registeredCustomChannels.add(meshId to ch.name)) {
            val d = ch.defaultValue
            dm_mat_stack_register_custom_channel(stack.ptr, ch.name, d, d, d, 1f, 0u, 0u, 0u)
        }
    }
    for (name in customChannels) {
        if (registeredCustomChannels.add(meshId to name)) {
            dm_mat_stack_register_custom_channel(stack.ptr, name, 0f, 0f, 0f, 1f, 0u, 0u, 0u)
        }
    }
}

private fun Ditto3dPaintController.dispatchBrushRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val scattered = applyBrushScatter(spec.points, spec.baseDab.radius, brush.scatter)
    val count = copyRibbonPoints(scattered)
    dm_mat_stack_set_brush_alignment(stack.ptr, brush.alignmentCode().toUInt())
    val d = applyBrushJitter(spec.baseDab, brush.sizeJitter, brush.flowJitter)
    if (d.channelMask != 0 || d.eraser) {
        dispatchStandardBrushRibbon(sc, stack, spec, count, d)
    }
    dispatchCustomChannelRibbon(sc, stack, spec, scattered, d)
}

private fun Ditto3dPaintController.syncCachedBrushStamp(meshId: Long, stack: NativeMaterialStackHandle, presetName: String?): Boolean {
    if (presetName == null) {
        if (pushedBrushStamps[meshId] != null) {
            dm_mat_stack_set_brush_material_maps(stack.ptr, 0u, 0u, null, null, null)
            pushedBrushStamps[meshId] = null
        }
        return false
    }
    val data = DittoMatRegistry.findByName(presetName)
    if (pushedBrushStamps[meshId] != data) {
        val maps = resolveMaterialMaps(presetName)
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
        pushedBrushStamps[meshId] = data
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
    val useCachedStamp = syncCachedBrushStamp(spec.meshId, stack, brush.materialPresetName)
    val sym = spec.sym
    val texW = if (useCachedStamp) Ditto3dPaintController.USE_CACHED_BRUSH_STAMP else 0u
    ribbonPoints.usePinned { ptPin ->
        dm_mat_stack_paint_3d_material_ribbon(
            stack.ptr,
            sc,
            spec.meshId.toULong(),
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
    val active = resolveActiveCustomChannels(d.channelMask)
    if (active.isEmpty()) return
    openPbrInactiveMeshes.remove(spec.meshId)
    ensureCustomChannelsSync(spec.meshId, stack)
    for ((name, defVal) in active) {
        val v = if (d.eraser) defVal else (customBrushValues[name] ?: defVal).coerceIn(0f, 1f)
        for (pt in points) {
            dm_mat_stack_paint_custom_3d_dab(
                stack.ptr,
                sc,
                spec.meshId.toULong(),
                d.layerId.toUInt(),
                name,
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

private fun Ditto3dPaintController.resolveActiveCustomChannels(stdChannelMask: Int): List<Pair<String, Float>> {
    val projectChannels = doc.state.projectSettings.customChannels()
    return buildList {
        for (ch in projectChannels) {
            if (customBrushEnabled[ch.name] == true) add(ch.name to ch.defaultValue)
        }
        for (name in customChannels) {
            if (customBrushEnabled[name] == true && none { it.first == name }) add(name to 0f)
        }
        val solo = doc.customChannelSolo
        if (isEmpty() && solo != null && stdChannelMask == 0) {
            val def = projectChannels.firstOrNull { it.name == solo }?.defaultValue ?: 0f
            add(solo to def)
        }
    }
}

private fun Ditto3dPaintController.dispatchMaskRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val count = copyRibbonPoints(spec.points)
    val targetLayerId = doc.activePaintLayerId ?: spec.baseDab.layerId
    val targetValue = if (brush.maskPaintWhite && !spec.useEraser) 1f else 0f
    ribbonPoints.usePinned { ptPin ->
        dm_mat_stack_paint_mask_3d_ribbon(
            stack.ptr,
            sc,
            spec.meshId.toULong(),
            targetLayerId.toUInt(),
            ptPin.addressOf(0),
            count.toUInt(),
            targetValue,
            spec.baseDab.radius,
            spec.baseDab.strength,
            spec.baseDab.falloff.code.toUInt(),
            spec.sym.axisMask.toUInt(),
        )
    }
}

private fun Ditto3dPaintController.dispatchSmudgeRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val d = spec.baseDab
    for (i in spec.points.indices) {
        val pt = spec.points[i]
        val prev = if (i > 0) spec.points[i - 1] else pt
        dm_mat_stack_paint_3d_smudge(
            stack.ptr,
            sc,
            spec.meshId.toULong(),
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
            spec.meshId.toULong(),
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
    meshId: Long,
    hitPos: Vec3,
) {
    val out = FloatArray(Ditto3dPaintController.SAMPLE_PBR_COUNT)
    val ok = out.usePinned { pin ->
        dm_mat_stack_sample_pbr_at_world(stack.ptr, sc, meshId.toULong(), hitPos.x, hitPos.y, hitPos.z, pin.addressOf(0)) != 0
    }
    if (!ok) return
    val brush = doc.state.paintBrush
    doc.state = doc.state.copy(
        paintBrush = brush.copy(
            materialPresetName = null,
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

private fun Ditto3dPaintController.packCustomSoloSync(meshId: Long, stack: NativeMaterialStackHandle, channelName: String): Texture2D? {
    val w = stack.width
    val h = stack.height
    val count = w * h
    if (count <= 0) return null
    val existing = doc.customSoloTextures[meshId]?.takeIf { it.width == w && it.height == h }
    val tex = existing ?: Texture2D(w, h, IntArray(count))
    val ok = tex.pixels.usePinned { pin ->
        dm_mat_stack_pack_custom_channel_argb_flipped(stack.ptr, channelName, pin.addressOf(0), count.toUInt()) != 0
    }
    if (!ok) return null
    tex.bumpRevision()
    return tex
}

private fun Ditto3dPaintController.packOpenPbrLobes(
    meshId: Long,
    stack: NativeMaterialStackHandle,
    set: PbrTextureSet,
    rectCount: Int,
    isFullRect: Boolean,
): PbrTextureSet {
    val existing = set.openPbr
    if (existing == null) {
        val hasCustom = doc.paint.customChannels.isNotEmpty() || doc.state.projectSettings.customChannels().isNotEmpty()
        if (!hasCustom || meshId in openPbrInactiveMeshes) return set
    }
    val baseTex = requireNotNull(set.baseColor)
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
        if (existing == null) openPbrInactiveMeshes.add(meshId)
        return set
    }
    notifyDirty(true, lobeTex, rectCount, isFullRect || existing == null)
    return if (existing != null) set else set.copy(openPbr = lobeTex).also { reusableTextures[meshId] = it }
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

private fun applyImportedFillMaps(stackPtr: CPointer<DmMaterialStack>, layerId: Int, maps: ImportedFillMaps) {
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

private suspend fun Ditto3dPaintController.exportNativePaintedThreeMf(req: NativeThreeMfRequest): ByteArray = doc.actor.runOnKernel { sc ->
    val stack = stacks[req.meshId]?.also { dm_mat_stack_evaluate_dirty(it.ptr) }
    memScoped {
        val lenVar = alloc<size_tVar>()
        val ptr = dm_mesh_export_3mf_with_mode(
            sc,
            req.meshId.toULong(),
            stack?.ptr,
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
