package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.LayerUvTransformParams
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.displaceMeshFromHeight
import com.isycat.ditto3d.kernel.hasUvs
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.packCustomChannel
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.pushUndoSnapshot
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setBrushAlpha
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setBrushFrontFace
import com.isycat.ditto3d.kernel.setBrushHardness
import com.isycat.ditto3d.kernel.setBrushSymmetryFrame
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.launch
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.TimeSource

/**
 * Substance Painter-grade multi-layer 3D PBR painting controller backed by `dittomesh`'s native
 * `DmMaterialStack`: auto-unwraps meshes missing UV0, caches off-heap `.dittomat` PBR maps for
 * zero-alloc material stamping on both Fill layers and Paint brushes, and honors unified symmetry.
 */
internal actual class Ditto3dPaintController actual constructor(doc: Ditto3dDocument) : ScenePaintLayers(doc) {
    internal val stacks = HashMap<Long, DittoSceneMaterialStack>()
    internal val reusableTextures = HashMap<Long, PbrTextureSet>()
    internal val packBuffers = HashMap<Long, PackStagingBuffers>()
    internal val cachedMaterialMaps = HashMap<String, Pair<DittoMatData, NativePbrMapBuffers>>()
    internal val pushedBrushStamps = HashMap<Long, DittoMatData?>()
    internal val bakedMeshes = HashSet<Long>()
    internal val registeredCustomChannels = HashSet<Pair<Long, String>>()
    internal val mapArena: Arena = Arena.ofAuto()
    internal val ribbonPointsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_FLOAT, MAX_RIBBON_FLOATS)
    internal val tileRectsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, MAX_DIRTY_TILE_RECTS * RECT_INT_COUNT)
    internal val channelMaskSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, 1L)
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null

    internal class PackStagingBuffers(
        val width: Int,
        val height: Int,
        val targets: DirtyPbrPackTargets,
        var openPbrArgbSeg: MemorySegment? = null,
    )

    override suspend fun resizeStack(meshId: Long, resolution: Int): Pair<Int, PbrTextureSet> = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        val (cols, rows) = scene.detectUdimGrid(meshId)
        val replayed = stack.reprojectStrokes(ReprojectStrokesParams(meshId, resolution, resolution, cols, rows))
        bakedMeshes.remove(meshId)
        pushedBrushStamps.remove(meshId)
        replayed to packStackTextures(meshId, stack)
    }

    override suspend fun displace(meshId: Long, strength: Float, midlevel: Float): Int = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        stack.evaluateDirty()
        stack.displaceMeshFromHeight(meshId, strength, midlevel)
    }

    override suspend fun setAlpha(meshId: Long, width: Int, height: Int, values: FloatArray?, angle: Float) {
        doc.actor.runOnKernel { scene -> ensureStackSync(scene, meshId).setBrushAlpha(width, height, values, angle) }
    }

    override suspend fun reprojectAfterUvChange(meshId: Long, saveUndo: Boolean): PbrTextureSet? =
        doc.actor.runOnKernel { scene -> syncAfterUvChangeSync(scene, meshId, saveUndo) }

    override suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): ByteArray = doc.actor.runOnKernel { scene ->
        val stack = stacks[meshId]?.also { it.evaluateDirty() }
        scene.interchange.exportThreeMf(meshId, stack, modelName, maxColors, scaleToMm, maxSubdiv, paintMode)
    }

    fun ensureStackSync(scene: DittoScene, meshId: Long): DittoSceneMaterialStack {
        // Fast path: never re-run UV overlay sync on every brush dab once the stack exists.
        stacks[meshId]?.let { return it }
        // Auto-unwrap only when UV0 is completely missing; Dyntopo preserves exact Corner UV0 so
        // sculpting never wipes an existing paintjob.
        if (!scene.surface.hasUvs(meshId)) {
            scene.uv.smartProject(meshId, angleLimitRad = SMART_ANGLE_RAD, margin = SMART_MARGIN)
            val srvAfter = scene.surface.syncSurfaceRenderView(meshId)
            doc.directMeshInputs = doc.directMeshInputs.map { input ->
                if (input.id == meshId) input.copy(surfaceView = srvAfter) else input
            }
        }
        return stacks.getOrPut(meshId) {
            val importedMaps = if (meshId !in reusableTextures) {
                doc.texturesByMesh[meshId]?.firstOrNull()?.takeIf { it.hasAny }?.let(::prepareImportedFillMaps)
            } else {
                null
            }
            val shape = paintTileShape(scene.detectUdimGrid(meshId).first)
            val tileSize = resolveInitialTileSize(shape.tileSize, shape.columns, importedMaps, meshId)
            val stack = scene.studio.createMaterialStackUdim(tileSize, tileSize, shape.columns, 1)
            stack.setSeamBlendPx(doc.state.paintBrush.seamBlendPx)
            val paintId = initializePaintLayers(meshId, { fill ->
                val ht = (fill.height * 0.5f + 0.5f).coerceIn(0f, 1f)
                val fillId = stack.addFillLayer(fill.baseR, fill.baseG, fill.baseB, fill.metallic, fill.roughness, ht)
                if (importedMaps != null) {
                    applyImportedFillMaps(stack, fillId, importedMaps)
                }
                fillId
            }, stack::addPaintLayer)
            stack.syncUvGutter(meshId)
            if (importedMaps == null && stack.bakeVertexColorsToLayer(meshId, paintId)) {
                val topPaintId = stack.addPaintLayer()
                if (doc.state.activeObjectId == meshId) doc.activePaintLayerId = topPaintId
            }
            ensureCustomChannelsSync(meshId, stack)
            stack.evaluateDirty()
            stack
        }
    }

    private fun resolveInitialTileSize(baseTileSize: Int, columns: Int, importedMaps: ImportedFillMaps?, meshId: Long): Int {
        if (columns > 1) return baseTileSize
        if (importedMaps != null) {
            return maxOf(baseTileSize, importedMaps.width, importedMaps.height).coerceIn(MIN_TILE_RES, MAX_AUTO_TILE_SIZE)
        }
        val tris = doc.state.objectById(meshId)?.triangleCount ?: 0
        return if (tris > DENSE_MESH_TRI_THRESHOLD) maxOf(baseTileSize, MAX_AUTO_TILE_SIZE) else baseTileSize
    }

    private fun ensureCustomChannelsSync(meshId: Long, stack: DittoSceneMaterialStack) {
        for (ch in doc.state.projectSettings.customChannels()) {
            if (registeredCustomChannels.add(meshId to ch.name)) {
                val d = ch.defaultValue
                stack.registerCustomChannel(ch.name, d, d, d, 1f)
            }
        }
        for (name in customChannels) {
            if (registeredCustomChannels.add(meshId to name)) {
                stack.registerCustomChannel(name)
            }
        }
    }

    internal fun ensureBakedSync(stack: DittoSceneMaterialStack, meshId: Long) {
        if (bakedMeshes.add(meshId)) {
            stack.bakeMeshMaps(meshId)
        }
    }

    /**
     * Stamps an entire interpolated ribbon of 3D dabs in one kernel turn, then runs `evaluateDirty`
     * and `packDirtyPbr` **once** instead of N times — making fast paint sweeps 10x–20x faster.
     */
    override suspend fun beginPaintStroke(meshId: Long) = doc.actor.runOnKernel { scene ->
        beginPaintStrokeSync(scene, meshId)
    }

    override suspend fun endPaintStroke(meshId: Long): Pair<Boolean, Int?> {
        last2dRevMark = null
        val result = doc.actor.runOnKernel {
            endPaintStrokeSync(meshId) to stacks[meshId]?.strokeCount()
        }
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        return result
    }

    override suspend fun stepPaintDragAndRender(
        request: PaintDragStepRequest,
        buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
    ): PaintDragStepOutcome? = doc.actor.runOnKernel { scene ->
        val hit = scene.views.raycastMesh(request.meshId, request.ray) ?: return@runOnKernel null
        val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
        val dist = (hitPos - request.prevDab).length()
        if (dist < request.minDist) return@runOnKernel null
        val pts = buildPoints(request.prevDab, hitPos, dist)
        val tex = paintRibbonSync(
            scene = scene,
            meshId = request.meshId,
            points = pts,
            triIndex = hit.triIndex,
            recordUndo = false,
            pressure = request.pressure,
            isStylus = request.isStylus,
            isEraser = request.isEraser,
        )
        PaintDragStepOutcome(
            hitPos = hitPos,
            hitNormal = Vec3(hit.normX, hit.normY, hit.normZ),
            textures = tex,
            rendered = false,
        )
    }

    override suspend fun paintRibbon(
        meshId: Long,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pressure: Float,
        isStylus: Boolean,
        isEraser: Boolean,
    ): PbrTextureSet = doc.actor.runOnKernel { scene ->
        paintRibbonSync(scene, meshId, points, triIndex, recordUndo, pressure, isStylus, isEraser)
    }

    fun paintRibbonSync(
        scene: DittoScene,
        meshId: Long,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pressure: Float = 1f,
        isStylus: Boolean = false,
        isEraser: Boolean = false,
    ): PbrTextureSet {
        val stack = ensureStackSync(scene, meshId)
        val brush = doc.state.paintBrush
        if (points.isEmpty()) return packStackTextures(meshId, stack)
        val layerId = resolveTargetLayerId(stack, brush.tool)
        val spec = ribbonSpec(meshId, points, triIndex, layerId, recordUndo, PaintPen(pressure, isStylus, isEraser))
        val sym = spec.sym
        if (brush.tool == PaintToolKind.Eyedropper) {
            points.lastOrNull()?.let { pickSurfaceMaterialSync(stack, meshId, it) }
            return packStackTextures(meshId, stack)
        }
        val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
        stack.setBrushEmissive(brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
        val camTowardEye = doc.camera.facing()
        stack.setBrushFrontFace(brush.frontFacesOnly, camTowardEye.x, camTowardEye.y, camTowardEye.z)
        stack.setBrushHardness(brush.falloffHardness)
        stack.setBrushSymmetryFrame(sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis)
        dispatchPaintRibbonSync(stack, spec)
        return packStackTextures(meshId, stack, updateStrokeCount = false)
    }

    fun resolveNativeMaterialMaps(presetName: String): NativePbrMapBuffers {
        val data = DittoMatRegistry.findByName(presetName)
        cachedMaterialMaps[presetName]?.takeIf { it.first == data }?.let { return it.second }
        val evaluated = DittoMatEvaluator.evaluate(data, size = MAT_MAP_SIZE)
        val buffers = toNativeBuffers(evaluated)
        cachedMaterialMaps[presetName] = data to buffers
        return buffers
    }

    private fun applyImportedFillMaps(stack: DittoSceneMaterialStack, layerId: Int, maps: ImportedFillMaps) {
        val count = maps.width.toLong() * maps.height.toLong()
        Arena.ofConfined().use { arena ->
            val baseSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            val aormSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            val emSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            MemorySegment.copy(maps.baseArgb, 0, baseSeg, ValueLayout.JAVA_INT, 0L, maps.baseArgb.size)
            MemorySegment.copy(maps.aormArgb, 0, aormSeg, ValueLayout.JAVA_INT, 0L, maps.aormArgb.size)
            MemorySegment.copy(maps.emissiveArgb, 0, emSeg, ValueLayout.JAVA_INT, 0L, maps.emissiveArgb.size)
            stack.setFillPbrMaps(layerId, NativePbrMapBuffers(maps.width, maps.height, baseSeg, aormSeg, emSeg))
        }
        stack.renameLayer(layerId, IMPORTED_MATERIAL_LAYER_NAME)
    }

    private fun toNativeBuffers(set: PbrTextureSet): NativePbrMapBuffers {
        val base = set.baseColor
        val w = base?.width ?: MAT_MAP_SIZE
        val h = base?.height ?: MAT_MAP_SIZE
        val baseSeg = copyPixelsOffHeapFlippedY(base?.pixels, w, h, DEFAULT_GREY_ARGB)
        val aormSeg = copyPixelsOffHeapFlippedY(set.aorm?.pixels, w, h, DEFAULT_AORM_ARGB)
        val emSeg = copyPixelsOffHeapFlippedY(set.emissive?.pixels, w, h, OPAQUE_ALPHA)
        return NativePbrMapBuffers(w, h, baseSeg, aormSeg, emSeg)
    }

    // MaterialLayerStack stores v=0 at row 0 (bottom-up), while Texture2D is top-down (v=1 at row 0).
    private fun copyPixelsOffHeapFlippedY(pixels: IntArray?, w: Int, h: Int, fallback: Int): MemorySegment {
        val count = w * h
        val seg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong())
        if (pixels != null && pixels.size >= count) {
            for (y in 0 until h) {
                val srcOff = (h - 1 - y) * w
                val dstByte = (y * w).toLong() * BYTES_PER_RGBA
                MemorySegment.copy(pixels, srcOff, seg, ValueLayout.JAVA_INT, dstByte, w)
            }
        } else {
            for (i in 0 until count) seg.set(ValueLayout.JAVA_INT, i.toLong() * BYTES_PER_RGBA, fallback)
        }
        return seg
    }

    override suspend fun readStack(meshId: Long): Pair<List<MaterialLayerItem>, PbrTextureSet> = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        mapMaterialLayers(stack) to packStackTextures(meshId, stack)
    }

    override suspend fun executeEdit(meshId: Long, edit: LayerEdit, saveUndo: Boolean): LayerEditResult = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        if (saveUndo) stack.pushUndoSnapshot()
        val id = editNativeStack(meshId, stack, edit)
        stack.evaluateDirty()
        LayerEditResult(id, mapMaterialLayers(stack), packStackTextures(meshId, stack))
    }

    override suspend fun paint2dDabsFast(meshId: Long, edit: LayerEdit.Dabs2d): PbrTextureSet = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        with(edit.brush) {
            val layerId = edit.selected.takeIf { edit.mask } ?: resolvePaintableLayerId(stack)
            stack.setBrushHardness(falloffHardness)
            stack.setBrushEmissive(emissiveR * edit.emissive, emissiveG * edit.emissive, emissiveB * edit.emissive)
            val maskVal = if (maskPaintWhite) 1f else 0f
            for ((u, v) in edit.points) {
                stack.paint2dUdimDab(
                    Paint2dUdimDabParams(
                        layerId,
                        u,
                        v,
                        channelMask,
                        baseR,
                        baseG,
                        baseB,
                        metallic,
                        roughness,
                        edit.height,
                        edit.radius,
                        edit.strength,
                        edit.falloff,
                        edit.eraser,
                        edit.mask,
                        maskVal,
                    ),
                )
            }
        }
        packStackTextures(meshId, stack, updateStrokeCount = false)
    }

    override suspend fun refreshCustomSoloTexture(meshId: Long, channelName: String?) {
        if (channelName == null) {
            doc.customSoloTextures = doc.customSoloTextures - meshId
            return
        }
        val tex = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, meshId)
            stack.evaluateDirty()
            packCustomSoloSync(meshId, stack, channelName)
        }
        if (tex != null) {
            doc.customSoloTextures = doc.customSoloTextures + (meshId to tex)
        }
    }

    override suspend fun customChannelPreview(meshId: Long, channelName: String): Texture2D? = doc.actor.runOnKernel {
        val stack = stacks[meshId] ?: return@runOnKernel null
        stack.evaluateDirty()
        val count = stack.width * stack.height
        if (count <= 0) return@runOnKernel null
        Arena.ofConfined().use { arena ->
            val seg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
            if (!stack.packCustomChannel(channelName, seg, count)) return@runOnKernel null
            val pixels = seg.toArray(ValueLayout.JAVA_INT)
            Texture2D(stack.width, stack.height, pixels)
        }
    }

    override fun attachTexture(meshId: Long, textures: PbrTextureSet) = doc.attachMeshTexture(meshId, textures)

    override fun attachTextureAfterDrag(meshId: Long, textures: PbrTextureSet, rendered: Boolean) {
        val existing = doc.texturesByMesh[meshId]
        val alreadyAttached = existing != null && existing.size == 1 && existing[0] === textures &&
            doc.directMeshInputs.any { it.id == meshId && it.materialTextures.size == 1 && it.materialTextures[0] === textures }
        if (!alreadyAttached) {
            val list = listOf(textures)
            doc.texturesByMesh = doc.texturesByMesh + (meshId to list)
            val cur = doc.directMeshInputs
            if (cur.isNotEmpty()) {
                doc.directMeshInputs = cur.map { input ->
                    if (input.id == meshId) input.copy(materialTextures = list) else input
                }
            }
        }
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) {
            val mark = last2dRevMark
            if (mark == null || mark.elapsedNow().inWholeMilliseconds >= TEXTURE_2D_DRAG_REFRESH_MS) {
                last2dRevMark = TimeSource.Monotonic.markNow()
                doc.textureRevision++
            }
        }
        doc.requestFastRender()
    }

    internal fun mutateActiveStack(announceLabel: String, block: (DittoSceneMaterialStack) -> Unit) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (layers, tex) = doc.actor.runOnKernel { scene ->
                val stack = ensureStackSync(scene, meshId)
                if (announceLabel.isNotBlank()) stack.pushUndoSnapshot()
                block(stack)
                stack.evaluateDirty()
                mapMaterialLayers(stack) to packStackTextures(meshId, stack)
            }
            doc.materialLayers = layers
            doc.attachMeshTexture(meshId, tex)
            if (announceLabel.isNotBlank()) {
                recordPaintEdit(meshId, announceLabel)
                doc.announce(announceLabel)
            }
            if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
        }
    }

    fun releaseMesh(meshId: Long) {
        stacks.remove(meshId)?.close()
        reusableTextures.remove(meshId)
        packBuffers.remove(meshId)
        pushedBrushStamps.remove(meshId)
        registeredCustomChannels.removeAll { it.first == meshId }
        fillConfigs.keys.filter { it.first == meshId }.forEach { fillConfigs.remove(it) }
    }

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        reusableTextures.clear()
        packBuffers.clear()
        cachedMaterialMaps.clear()
        pushedBrushStamps.clear()
        registeredCustomChannels.clear()
        last2dRevMark = null
    }

    internal fun resolvePaintableLayerId(stack: DittoSceneMaterialStack): Int {
        val chosen = doc.activePaintLayerId
        if (chosen != null && doc.materialLayers.any { it.id == chosen && it.kind == "Paint" }) return chosen
        val existing = stack.listLayers()
        val resolved = existing.firstOrNull { it.id == chosen && it.kind == KIND_PAINT }?.id
            ?: existing.lastOrNull { it.kind == KIND_PAINT }?.id
            ?: stack.addPaintLayer()
        if (doc.activePaintLayerId != resolved) doc.activePaintLayerId = resolved
        return resolved
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 1024
        const val MAX_AUTO_TILE_SIZE = 2048
        const val DENSE_MESH_TRI_THRESHOLD = 250_000
        const val BYTES_PER_RGBA = 4
        const val RECT_INT_COUNT = 4L
        const val MAX_DIRTY_TILE_RECTS = 64
        const val MAX_RIBBON_POINTS = 256
        const val MAX_RIBBON_FLOATS = MAX_RIBBON_POINTS * 3L
        const val MIN_PAINT_STRENGTH = 0.04f
        const val TEXTURE_2D_DRAG_REFRESH_MS = 150L
    }
}
