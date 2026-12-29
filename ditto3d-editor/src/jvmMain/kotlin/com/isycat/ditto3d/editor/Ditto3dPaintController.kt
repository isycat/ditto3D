package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.strokes.LayerStepBytes
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.LayerUvTransformParams
import com.isycat.ditto3d.kernel.MatGraphMeshMap
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.Paint2dUdimDabParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.ReprojectStrokesParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.bakeMissingMeshMaps
import com.isycat.ditto3d.kernel.bakedMap
import com.isycat.ditto3d.kernel.beginPaintEdit
import com.isycat.ditto3d.kernel.belongTo
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.displaceMesh
import com.isycat.ditto3d.kernel.endPaintEdit
import com.isycat.ditto3d.kernel.fillMapDetail
import com.isycat.ditto3d.kernel.hasUvs
import com.isycat.ditto3d.kernel.heightStrength
import com.isycat.ditto3d.kernel.layerSteps
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.maskMapDetail
import com.isycat.ditto3d.kernel.packCustomChannel
import com.isycat.ditto3d.kernel.paint2dUdimDab
import com.isycat.ditto3d.kernel.paintPosition
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.reprojectStrokes
import com.isycat.ditto3d.kernel.setBrushAlpha
import com.isycat.ditto3d.kernel.setBrushAlphaAngle
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setBrushFrontFace
import com.isycat.ditto3d.kernel.setBrushHardness
import com.isycat.ditto3d.kernel.setBrushSymmetryFrame
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setMaskMaps
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.SubstanceMaps
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    internal val stacks = HashMap<PaintSet, DittoSceneMaterialStack>()
    internal val reusableTextures = HashMap<PaintSet, PbrTextureSet>()
    internal val packBuffers = HashMap<PaintSet, PackStagingBuffers>()
    internal val livePreviews = LivePreviewTextures()
    internal val memoryLimit = PaintMemoryLimit(stacks, StackMemoryUse(livePreviews))
    internal val cachedMaterialMaps = HashMap<String, Pair<DittoMatData, NativePbrMapBuffers>>()
    internal val pushedBrushStamps = HashMap<PaintSet, DittoMatData?>()
    internal val pushedBrushAlphas = HashMap<PaintSet, FloatArray?>()
    internal val registeredCustomChannels = HashMap<Pair<PaintSet, String>, ChannelStorage>()
    internal val openPbrInactiveSets = HashSet<PaintSet>()
    internal val mapArena: Arena = Arena.ofAuto()
    internal val ribbonPointsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_FLOAT, MAX_RIBBON_FLOATS)
    internal val tileRectsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, MAX_DIRTY_TILE_RECTS * RECT_INT_COUNT)
    internal val channelMaskSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, 1L)
    internal val pathAtBuf: FloatArray = FloatArray(3)
    internal val pathAheadBuf: FloatArray = FloatArray(3)
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null

    internal class PackStagingBuffers(
        val width: Int,
        val height: Int,
        val targets: DirtyPbrPackTargets,
        var openPbrArgbSeg: MemorySegment? = null,
    )

    override suspend fun resizeStack(set: PaintSet, resolution: Int): Pair<Int, PbrTextureSet> = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, set)
        val size = tileSizeFor(resolution, stack.udimCols * stack.udimRows)
        val replayed = stack.reprojectStrokes(ReprojectStrokesParams(set.mesh, size, size, stack.udimCols, stack.udimRows))
        pushedBrushStamps.remove(set)
        pushedBrushAlphas.remove(set)
        openPbrInactiveSets.remove(set)
        replayed to packStackTextures(set, stack)
    }

    override suspend fun displace(meshId: Long, sets: List<PaintSet>, strength: Float, midlevel: Float): Int =
        doc.actor.runOnKernel { scene ->
            val painted = sets.mapNotNull { stacks[it] }.onEach { it.evaluateDirty() }
            scene.displaceMesh(meshId, painted, strength, midlevel)
        }

    override suspend fun setAlpha(set: PaintSet, width: Int, height: Int, values: FloatArray?, angle: Float) {
        doc.actor.runOnKernel { scene ->
            val tip = if (values != null && width > 0 && height > 0) BrushTip(width, height, values) else null
            syncBrushAlpha(set, ensureStackSync(scene, set), tip, angle)
        }
    }

    internal fun syncBrushAlpha(set: PaintSet, stack: DittoSceneMaterialStack, tip: BrushTip?, angle: Float) {
        val validTip = tip != null && tip.width > 0 && tip.height > 0
        if (validTip && tip.pixels.isNotEmpty()) {
            if (pushedBrushAlphas[set] === tip.pixels) {
                stack.setBrushAlphaAngle(angle)
                return
            }
            stack.setBrushAlpha(tip.width, tip.height, tip.pixels, angle)
            pushedBrushAlphas[set] = tip.pixels
        } else {
            stack.setBrushAlpha(0, 0, null, angle)
            pushedBrushAlphas[set] = null
        }
    }

    override suspend fun paintPosition(set: PaintSet): Long = doc.actor.runOnKernel { stacks[set]?.paintPosition() ?: 0L }

    override suspend fun beginPaintEdit(set: PaintSet, create: Boolean) {
        doc.actor.runOnKernel { scene ->
            val stack = if (create) ensureStackSync(scene, set) else stacks[set]
            stack?.beginPaintEdit()
        }
    }

    override suspend fun endPaintEdit(set: PaintSet, always: Boolean): Boolean = doc.actor.runOnKernel {
        stacks[set]?.endPaintEdit(always) ?: false
    }

    override suspend fun reprojectAfterUvChange(set: PaintSet): PbrTextureSet? =
        doc.actor.runOnKernel { scene -> syncAfterUvChangeSync(scene, set) }

    override suspend fun remesh(meshId: Long, sets: List<PaintSet>, voxel: Float, smoothPasses: Int): PaintedRemesh =
        doc.actor.runOnKernel { scene -> remeshSync(sets) { paint -> scene.modifiers.voxelRemesh(meshId, voxel, smoothPasses, paint) } }

    override suspend fun applyModifiers(meshId: Long, sets: List<PaintSet>, index: Int?): PaintedRemesh =
        doc.actor.runOnKernel { scene -> remeshSync(sets) { paint -> scene.modifiers.applyPainted(meshId, index, paint) } }

    override suspend fun copyLayers(from: PaintSet, to: PaintSet): Boolean = doc.actor.runOnKernel { copyLayersSync(from, to) }

    override suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): ByteArray {
        val sets = setsForExport(meshId)
        return doc.actor.runOnKernel { scene ->
            val painted = sets.mapNotNull { stacks[it] }.onEach { it.evaluateDirty() }
            scene.interchange.exportThreeMf(meshId, painted, modelName, maxColors, scaleToMm, maxSubdiv, paintMode)
        }
    }

    fun ensureStackSync(scene: DittoScene, set: PaintSet): DittoSceneMaterialStack {
        // Fast path: never re-run UV overlay sync on every brush dab once the stack exists.
        stacks[set]?.let { return it }
        // Auto-unwrap only when UV0 is completely missing; Dyntopo preserves exact Corner UV0 so
        // sculpting never wipes an existing paintjob.
        if (!scene.surface.hasUvs(set.mesh)) {
            scene.uv.smartProject(set.mesh, angleLimitRad = SMART_ANGLE_RAD, margin = SMART_MARGIN)
            val srvAfter = scene.surface.syncSurfaceRenderView(set.mesh)
            doc.directMeshInputs = doc.directMeshInputs.map { input ->
                if (input.id == set.mesh) input.copy(surfaceView = srvAfter) else input
            }
        }
        return stacks.getOrPut(set) {
            val importedMaps = if (set !in reusableTextures) texturesOf(set)?.let(::importedFillMaps) else null
            val shape = paintTileShape(scene.detectUdimGrid(set.mesh).first)
            val tileSize = resolveInitialTileSize(shape.tileSize, shape.columns, importedMaps, set)
            val stack = scene.studio.createMaterialStackUdim(tileSize, tileSize, shape.columns, 1)
            stack.belongTo(set.slot)
            stack.setSeamBlendPx(doc.state.paintBrush.seamBlendPx)
            var importedLayer = 0
            val paintId = initializePaintLayers(set, { fill ->
                val ht = (fill.height * 0.5f + 0.5f).coerceIn(0f, 1f)
                val fillId = stack.addFillLayer(fill.baseR, fill.baseG, fill.baseB, fill.metallic, fill.roughness, ht)
                importedMaps?.let {
                    setFillPixels(stack, fillId, it)
                    stack.renameLayer(fillId, IMPORTED_MATERIAL_LAYER_NAME)
                    importedLayer = fillId
                }
                fillId
            }, stack::addPaintLayer)
            stack.syncUvGutter(set.mesh)
            if (importedMaps == null && stack.bakeVertexColorsToLayer(set.mesh, paintId)) {
                val topPaintId = stack.addPaintLayer()
                if (doc.activePaintSet == set) doc.activePaintLayerId = topPaintId
            }
            ensureCustomChannelsSync(set, stack)
            if (importedMaps?.normalArgb != null) {
                val slots = set.slot?.let { it..it } ?: 0..scene.surface.materialNames(set.mesh).lastIndex.coerceAtLeast(0)
                setImportedNormals(set, stack, importedLayer, slots, importedMaps)
            }
            stack.evaluateDirty()
            openPbrInactiveSets.remove(set)
            pushedBrushAlphas.remove(set)
            stack
        }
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

    private fun ensureCustomChannelsSync(set: PaintSet, stack: DittoSceneMaterialStack) {
        for ((name, storage) in channelStorages()) {
            if (registeredCustomChannels.put(set to name, storage) != storage) stack.registerCustomChannel(name, storage)
        }
    }

    /**
     * Stamps an entire interpolated ribbon of 3D dabs in one kernel turn, then runs `evaluateDirty`
     * and `packDirtyPbr` **once** instead of N times — making fast paint sweeps 10x–20x faster.
     */
    override suspend fun beginPaintStroke(set: PaintSet) {
        strokeOpen = true
        doc.actor.runOnKernel { scene -> beginPaintStrokeSync(scene, set) }
    }

    override suspend fun endPaintStroke(set: PaintSet): Pair<Boolean, Int?> {
        strokeOpen = false
        last2dRevMark = null
        val result = doc.actor.runOnKernel {
            endPaintStrokeSync(set) to stacks[set]?.strokeCount()
        }
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        return result
    }

    override suspend fun stepPaintDragAndRender(request: PaintDragStepRequest): PaintDragStepOutcome = doc.actor.runOnKernel { scene ->
        val trace = traceStep(request) { ray -> raycastSync(scene, request.set, ray) }
        val textures = if (trace.runs.isEmpty()) null else paintRunsSync(scene, request.set, trace.runs)
        trace.outcome(textures, rendered = false)
    }

    private fun raycastSync(scene: DittoScene, set: PaintSet, ray: RayQuery): RayHit? =
        stacks[set]?.let { scene.views.raycastPainted(it, set.mesh, ray) } ?: scene.views.raycastMesh(set.mesh, ray)

    override suspend fun raycast(set: PaintSet, ray: RayQuery): RayHit? = doc.actor.runOnKernel { scene -> raycastSync(scene, set, ray) }

    override suspend fun pickSlot(meshId: Long, ray: RayQuery, chosen: Int): Int? =
        doc.actor.runOnKernel { scene -> scene.views.pickMaterialSlot(meshId, ray, chosen) }

    override suspend fun paintRibbon(set: PaintSet, points: List<Vec3>, triIndex: Int, recordUndo: Boolean, pen: PaintPen): PbrTextureSet =
        doc.actor.runOnKernel { scene ->
            paintRibbonSync(scene, set, points, triIndex, recordUndo, pen)
        }

    fun paintRibbonSync(
        scene: DittoScene,
        set: PaintSet,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pen: PaintPen = PaintPen(1f, false, false),
    ): PbrTextureSet = paintRunsSync(scene, set, listOf(PaintRun(points, pen, triIndex, null)), recordUndo)

    /** Paints [runs] in turn and then packs the textures once for them all. */
    private fun paintRunsSync(scene: DittoScene, set: PaintSet, runs: List<PaintRun>, recordUndo: Boolean = false): PbrTextureSet {
        val stack = ensureStackSync(scene, set)
        val brush = doc.state.paintBrush
        val lastPoint = runs.lastOrNull { it.points.isNotEmpty() }?.points?.last() ?: return packStackTextures(set, stack)
        if (brush.tool == PaintToolKind.Eyedropper) {
            pickSurfaceMaterialSync(stack, set, lastPoint)
            return packStackTextures(set, stack)
        }
        val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
        stack.setBrushEmissive(brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
        val camTowardEye = doc.camera.facing()
        stack.setBrushFrontFace(brush.frontFacesOnly, camTowardEye.x, camTowardEye.y, camTowardEye.z)
        stack.setBrushHardness(brush.falloffHardness)
        val layerId = strokeLayer(set, stack, mask = brush.tool == PaintToolKind.MaskPaint)
        for (run in runs) {
            val spec = ribbonSpec(set, run.points, run.triIndex, layerId, recordUndo, run.pen, run.from)
                .copy(landings = run.landings)
            val sym = spec.sym
            stack.setBrushSymmetryFrame(sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis)
            dispatchPaintRibbonSync(stack, spec)
        }
        return packStackTextures(set, stack, updateStrokeCount = false)
    }

    /** The evaluated maps of a linked material, or null when the material is missing. */
    fun resolveNativeMaterialMaps(link: MaterialLink): NativePbrMapBuffers? {
        val data = materials.find(link) ?: return null
        cachedMaterialMaps[data.id]?.takeIf { it.first == data }?.let { return it.second }
        val evaluated = DittoMatEvaluator.evaluate(data, size = MAT_MAP_SIZE)
        val buffers = toNativeBuffers(evaluated)
        if (SubstanceMaps.isReady(data)) cachedMaterialMaps[data.id] = data to buffers
        return buffers
    }

    /** The small maps of a linked fill, made with the baked maps of its mesh when the material reads them. */
    internal fun fillMaterialMaps(link: MaterialLink, set: PaintSet, stack: DittoSceneMaterialStack): NativePbrMapBuffers? {
        val data = materials.find(link) ?: return null
        if (data.meshMapKinds.isEmpty()) return resolveNativeMaterialMaps(link)
        return toNativeBuffers(DittoMatEvaluator.evaluate(data, MAT_MAP_SIZE, meshMaps = meshMapsFor(data, MAT_MAP_SIZE, set, stack)))
    }

    /** The baked maps that a material reads. A mesh with several UV tiles has none that fit a single material. */
    private fun meshMapsFor(material: DittoMatData, edge: Int, set: PaintSet, stack: DittoSceneMaterialStack): List<MatGraphMeshMap> {
        if (stack.width != stack.height) return emptyList()
        stack.bakeMissingMeshMaps(set.mesh)
        return material.meshMapKinds.mapNotNull { stack.bakedMap(it, edge)?.flippedInPlace() }
    }

    override val maxFillMapEdge: Int = if (Runtime.getRuntime().maxMemory() >= LARGE_HEAP_BYTES) 4096 else 2048

    override suspend fun fillMapDetail(place: FillMapPlace): FillMapDetail? = doc.actor.runOnKernel {
        val stack = stacks[place.set] ?: return@runOnKernel null
        val effect = place.maskEffect
        val detail = if (effect == null) stack.fillMapDetail(place.layerId) else stack.maskMapDetail(place.layerId, effect)
        detail?.let { (edge, wanted) -> FillMapDetail(edge, wanted) }
    }

    override suspend fun prepareFillMaps(target: FillMapTarget): PreparedFillMaps {
        val baked = target.set?.let { set ->
            doc.actor.runOnKernel { stacks[set]?.let { stack -> meshMapsFor(target.material, target.bakedEdge, set, stack) } }
        }.orEmpty()
        val maps = withContext(Dispatchers.Default) {
            materialFillMaps(DittoMatEvaluator.evaluateDetail(target.material, target.edge, baked), target.edge)
        }
        return { place ->
            doc.actor.runOnKernel {
                stacks[place.set]?.let { stack ->
                    val effect = place.maskEffect
                    if (effect == null) {
                        setFillPixels(stack, place.layerId, maps)
                    } else {
                        withNativeMaps(maps) { stack.setMaskMaps(place.layerId, effect, it) }
                    }
                    stack.evaluateDirty()
                    packStackTextures(place.set, stack)
                }
            }
        }
    }

    internal fun setFillPixels(stack: DittoSceneMaterialStack, layerId: Int, maps: FillMapPixels) =
        withNativeMaps(maps) { stack.setFillPbrMaps(layerId, it) }

    internal fun withNativeMaps(maps: FillMapPixels, use: (NativePbrMapBuffers) -> Unit) {
        val count = maps.width.toLong() * maps.height.toLong()
        Arena.ofConfined().use { arena ->
            val baseSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            val aormSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            val emSeg = arena.allocate(ValueLayout.JAVA_INT, count)
            MemorySegment.copy(maps.baseArgb, 0, baseSeg, ValueLayout.JAVA_INT, 0L, maps.baseArgb.size)
            MemorySegment.copy(maps.aormArgb, 0, aormSeg, ValueLayout.JAVA_INT, 0L, maps.aormArgb.size)
            MemorySegment.copy(maps.emissiveArgb, 0, emSeg, ValueLayout.JAVA_INT, 0L, maps.emissiveArgb.size)
            use(NativePbrMapBuffers(maps.width, maps.height, baseSeg, aormSeg, emSeg))
        }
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
        val seg = allocatePixels(count)
        if (pixels != null && pixels.size >= count) {
            for (y in 0 until h) {
                val srcOff = (h - 1 - y) * w
                val dstByte = (y * w).toLong() * BYTES_PER_RGBA
                MemorySegment.copy(pixels, srcOff, seg, ValueLayout.JAVA_INT, dstByte, w)
            }
        } else {
            val row = IntArray(w) { fallback }
            for (y in 0 until h) {
                MemorySegment.copy(row, 0, seg, ValueLayout.JAVA_INT, (y * w).toLong() * BYTES_PER_RGBA, w)
            }
        }
        return seg
    }

    override suspend fun hasLayers(set: PaintSet): Boolean = doc.actor.runOnKernel { set in stacks }
    override suspend fun paintedSets(): Set<PaintSet> = doc.actor.runOnKernel { stacks.keys.toSet() }
    override suspend fun peekLayers(set: PaintSet): List<MaterialLayerItem> =
        doc.actor.runOnKernel { stacks[set]?.let(::mapMaterialLayers).orEmpty() }

    override suspend fun readSteps(set: PaintSet, layerId: Int, ofMask: Boolean): LayerSteps? {
        val bytes = doc.actor.runOnKernel { stacks[set]?.layerSteps(layerId, ofMask) } ?: return null
        return if (bytes.isEmpty()) null else withContext(Dispatchers.Default) { LayerStepBytes.decode(bytes) }
    }

    override suspend fun heightStrength(set: PaintSet): Float =
        doc.actor.runOnKernel { stacks[set]?.heightStrength ?: DEFAULT_HEIGHT_STRENGTH }

    override suspend fun lacksUvs(meshId: Long): Boolean = doc.actor.runOnKernel { scene -> !scene.surface.hasUvs(meshId) }

    override suspend fun readStack(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet> = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, set)
        mapMaterialLayers(stack) to packStackTextures(set, stack)
    }

    override suspend fun syncMeshUvGutter(meshId: Long) {
        val updated = doc.actor.runOnKernel {
            stacks.entries.mapNotNull { (set, stack) ->
                if (set.mesh != meshId) return@mapNotNull null
                val before = reusableTextures[set]?.baseColor?.revision
                stack.syncUvGutter(meshId)
                stack.evaluateDirty()
                val textures = packStackTextures(set, stack, updateStrokeCount = false)
                if (textures.baseColor?.revision != before) set to textures else null
            }
        }
        for ((set, textures) in updated) {
            if (picturesOf(set) == null) attachTexture(set, textures)
        }
    }

    override suspend fun applyEdit(set: PaintSet, edit: LayerEdit): Int? = doc.actor.runOnKernel { scene ->
        editNativeStack(set, ensureStackSync(scene, set), edit).also { openPbrInactiveSets.remove(set) }
    }

    override suspend fun executeEdit(set: PaintSet, edit: LayerEdit, live: Boolean): LayerEditResult = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, set)
        val id = editNativeStack(set, stack, edit)
        openPbrInactiveSets.remove(set)
        val preview = if (live && showsPlainTextures(set)) livePreviews.pack(this, set, stack) else null
        if (preview != null) {
            LayerEditResult(id, mapMaterialLayers(stack), preview, stack.heightStrength, settled = false)
        } else {
            stack.evaluateDirty()
            LayerEditResult(id, mapMaterialLayers(stack), packStackTextures(set, stack), stack.heightStrength)
        }
    }

    override suspend fun paint2dDabsFast(set: PaintSet, edits: List<LayerEdit.Dabs2d>): PbrTextureSet = doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, set)
        for (edit in edits) apply2dDabsSync(set, stack, edit)
        packStackTextures(set, stack, updateStrokeCount = false)
    }

    private fun apply2dDabsSync(set: PaintSet, stack: DittoSceneMaterialStack, edit: LayerEdit.Dabs2d) {
        with(edit.brush) {
            val layerId = strokeLayer(set, stack, edit.mask, edit.selected)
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
    }

    override suspend fun refreshCustomSoloTexture(set: PaintSet, channelName: String?) {
        if (channelName == null) {
            doc.customSoloTextures = doc.customSoloTextures - set
            return
        }
        val tex = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, set)
            stack.evaluateDirty()
            packCustomSoloSync(set, stack, channelName)
        }
        if (tex != null) {
            doc.customSoloTextures = doc.customSoloTextures + (set to tex)
        }
    }

    override suspend fun customChannelPreview(set: PaintSet, channelName: String): Texture2D? = doc.actor.runOnKernel {
        val stack = stacks[set] ?: return@runOnKernel null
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

    override fun showTextures(meshId: Long, textures: List<PbrTextureSet>) = doc.attachMeshTextures(meshId, textures)

    override suspend fun dropTextures(set: PaintSet) {
        doc.customSoloTextures -= set
        doc.actor.runOnKernel {
            stacks[set]?.let { livePreviews.release(set, it) }
            reusableTextures.remove(set)
            packBuffers.remove(set)
        }
    }

    override fun attachTextureAfterDrag(set: PaintSet, textures: PbrTextureSet, rendered: Boolean) {
        doc.showMeshTextures(set.mesh, doc.texturesWith(set, textures) ?: return)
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

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        reusableTextures.clear()
        packBuffers.clear()
        livePreviews.clear()
        memoryLimit.clear()
        cachedMaterialMaps.clear()
        pushedBrushStamps.clear()
        pushedBrushAlphas.clear()
        registeredCustomChannels.clear()
        openPbrInactiveSets.clear()
        last2dRevMark = null
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 1024
        const val MAX_AUTO_TILE_SIZE = 2048

        /** Layers that show the pictures of a model are as detailed as those, up to this. */
        const val MAX_IMPORTED_TILE_SIZE = 4096
        private const val LARGE_HEAP_BYTES = 3L shl 30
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

internal fun DittoSceneMaterialStack.registerCustomChannel(name: String, storage: ChannelStorage): Boolean =
    registerCustomChannel(name, storage.default, storage.depth, storage.space, storage.unclamped)
