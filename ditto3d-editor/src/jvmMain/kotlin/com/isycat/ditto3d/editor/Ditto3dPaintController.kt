package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintToolKind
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
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.detectUdimGrid
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.setBrushEmissive
import com.isycat.ditto3d.kernel.setBrushFrontFace
import com.isycat.ditto3d.kernel.setBrushSymmetryFrame
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.kernel.setLayerUvTransform
import com.isycat.ditto3d.kernel.setSeamBlendPx
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.launch
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Substance Painter-grade multi-layer 3D PBR painting controller backed by `dittomesh`'s native
 * `DmMaterialStack`: auto-unwraps meshes missing UV0, caches off-heap `.dittomat` PBR maps for
 * zero-alloc material stamping on both Fill layers and Paint brushes, and honors unified symmetry.
 */
internal class Ditto3dPaintController(internal val doc: Ditto3dDocument) {
    internal val stacks = HashMap<Long, DittoSceneMaterialStack>()
    internal val reusableTextures = HashMap<Long, PbrTextureSet>()
    internal val packBuffers = HashMap<Long, PackStagingBuffers>()
    internal val cachedMaterialMaps = HashMap<String, NativePbrMapBuffers>()
    internal val bakedMeshes = HashSet<Long>()
    internal val mapArena: Arena = Arena.ofAuto()
    internal val ribbonPointsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_FLOAT, MAX_RIBBON_FLOATS)
    internal val tileRectsSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, MAX_DIRTY_TILE_RECTS * RECT_INT_COUNT)
    internal val channelMaskSeg: MemorySegment = mapArena.allocate(ValueLayout.JAVA_INT, 1L)
    internal val fillConfigs = mutableStateMapOf<Pair<Long, Int>, FillLayerConfig>()
    internal val customChannels = mutableStateListOf<String>()
    private val liveMutationInFlight = AtomicBoolean(false)
    private val pendingLiveMutation = AtomicReference<Pair<Long, (DittoSceneMaterialStack) -> Unit>?>(null)

    internal class PackStagingBuffers(val width: Int, val height: Int, val targets: DirtyPbrPackTargets)

    fun ensureStackSync(scene: DittoScene, meshId: Long): DittoSceneMaterialStack {
        // Fast path: never re-run UV overlay sync on every brush dab once the stack exists.
        stacks[meshId]?.let { return it }
        // Auto-unwrap only when UV0 is completely missing; Dyntopo preserves exact Corner UV0 so
        // sculpting never wipes an existing paintjob.
        if (scene.surface.syncUvOverlay(meshId).edgeCount == 0) {
            scene.uv.smartProject(meshId, angleLimitRad = SMART_ANGLE_RAD, margin = SMART_MARGIN)
            val srvAfter = scene.surface.syncSurfaceRenderView(meshId)
            doc.directMeshInputs = doc.directMeshInputs.map { input ->
                if (input.id == meshId) input.copy(surfaceView = srvAfter) else input
            }
        }
        return stacks.getOrPut(meshId) {
            val allowedCols = doc.state.uvPrefs.udimTiles.coerceAtLeast(1)
            val (detectedCols, _) = scene.detectUdimGrid(meshId)
            val cols = detectedCols.coerceIn(1, allowedCols)
            val rows = 1
            val baseRes = doc.state.paintBrush.textureResolution.coerceIn(MIN_TILE_RES, MAX_TILE_RES)
            val tileRes = if (cols * rows > LARGE_UDIM_THRESHOLD) baseRes.coerceAtMost(LARGE_UDIM_TILE_RES) else baseRes
            val stack = scene.studio.createMaterialStackUdim(tileRes, tileRes, cols, rows)
            stack.setSeamBlendPx(doc.state.paintBrush.seamBlendPx)
            val fillId = stack.addFillLayer(DEFAULT_BASE_R, DEFAULT_BASE_G, DEFAULT_BASE_B, metallic = 0f, roughness = DEFAULT_ROUGH)
            fillConfigs[meshId to fillId] = FillLayerConfig(
                baseR = DEFAULT_BASE_R,
                baseG = DEFAULT_BASE_G,
                baseB = DEFAULT_BASE_B,
                metallic = 0f,
                roughness = DEFAULT_ROUGH,
            )
            val paintId = stack.addPaintLayer()
            doc.activePaintLayerId = paintId
            stack.evaluateDirty()
            stack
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
        val pen = Ditto3dPreferencesPages.penPrefs
        val effectiveRadius = brush.radius * pen.radiusMultiplier(pressure, isStylus)
        val effectiveStrength = (brush.strength * brush.flow * pen.strengthMultiplier(pressure, isStylus)).coerceIn(MIN_PAINT_STRENGTH, 1f)
        val effectiveAlpha = pen.opacityMultiplier(pressure, isStylus).coerceIn(MIN_PAINT_STRENGTH, 1f)
        val useEraser = brush.tool == PaintToolKind.Eraser || (isEraser && pen.autoSwitchEraser)
        val layerId = resolveTargetLayerId(stack, brush.tool)
        val sym = brush.effectiveSymmetry(doc.state.sceneSymmetry)
        val falloff = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth }
        if (brush.tool == PaintToolKind.Eyedropper) {
            points.lastOrNull()?.let { pickSurfaceMaterialSync(stack, meshId, it) }
            return packStackTextures(meshId, stack)
        }
        val emMul = if (brush.paintEmissive) brush.emissiveStrength else 0f
        stack.setBrushEmissive(brush.emissiveR * emMul, brush.emissiveG * emMul, brush.emissiveB * emMul)
        val camTowardEye = doc.camera.facing()
        stack.setBrushFrontFace(brush.frontFacesOnly, camTowardEye.x, camTowardEye.y, camTowardEye.z)
        stack.setBrushSymmetryFrame(sym.origin.x, sym.origin.y, sym.origin.z, sym.radialCount, sym.radialAxis)
        val firstPt = points.firstOrNull() ?: return packStackTextures(meshId, stack)
        val baseDab = PaintDab3dParams(
            layerId = layerId,
            cx = firstPt.x,
            cy = firstPt.y,
            cz = firstPt.z,
            channelMask = brush.channelMask,
            r = brush.baseR,
            g = brush.baseG,
            b = brush.baseB,
            a = if (brush.paintOpacity) brush.opacity else effectiveAlpha,
            metallic = brush.metallic,
            roughness = brush.roughness,
            height = (brush.height * 0.5f + 0.5f).coerceIn(0f, 1f),
            radius = effectiveRadius,
            strength = effectiveStrength,
            falloff = falloff,
            symmetryMask = sym.axisMask,
            eraser = useEraser,
            recordUndo = recordUndo,
        )
        dispatchPaintRibbonSync(stack, PaintRibbonSpec(meshId, points, triIndex, baseDab, sym, useEraser))
        return packStackTextures(meshId, stack, updateStrokeCount = false)
    }

    fun resolveNativeMaterialMaps(presetName: String): NativePbrMapBuffers {
        cachedMaterialMaps[presetName]?.let { return it }
        val data = DittoMatRegistry.findByName(presetName)
        val evaluated = DittoMatEvaluator.evaluate(data, size = MAT_MAP_SIZE)
        val buffers = toNativeBuffers(evaluated)
        cachedMaterialMaps[presetName] = buffers
        return buffers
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

    fun syncActiveMeshLayers() {
        val meshId = doc.state.activeObjectId ?: run {
            doc.materialLayers = emptyList()
            doc.activePaintLayerId = null
            return
        }
        doc.context.scope.launch {
            val (layers, tex) = doc.actor.runOnKernel { scene ->
                val stack = ensureStackSync(scene, meshId)
                mapLayers(stack) to packStackTextures(meshId, stack)
            }
            if (doc.state.activeObjectId != meshId) return@launch
            doc.materialLayers = layers
            if (doc.texturesByMesh[meshId].isNullOrEmpty()) {
                doc.attachMeshTexture(meshId, tex)
            }
            if (doc.activePaintLayerId == null || layers.none { it.id == doc.activePaintLayerId }) {
                doc.activePaintLayerId = layers.lastOrNull { it.kind == "Paint" }?.id ?: layers.lastOrNull()?.id
            }
        }
    }

    /**
     * Latest-wins coalesced mutation for high-frequency live drags (Fill color/roughness/metallic/tiling,
     * layer opacity): keeps at most one update in flight and drops stale intermediate drag values so
     * dragging a color slider never queues a backlog of redundant full-texture composites.
     */
    internal fun scheduleLiveStackMutation(block: (DittoSceneMaterialStack) -> Unit) {
        val meshId = doc.state.activeObjectId ?: return
        pendingLiveMutation.set(meshId to block)
        drainLiveStackMutation()
    }

    private fun drainLiveStackMutation() {
        val next = pendingLiveMutation.getAndSet(null) ?: return
        if (!liveMutationInFlight.compareAndSet(false, true)) {
            pendingLiveMutation.compareAndSet(null, next)
            return
        }
        val (meshId, block) = next
        doc.context.scope.launch {
            try {
                val tex = doc.actor.runOnKernel { scene ->
                    val stack = ensureStackSync(scene, meshId)
                    block(stack)
                    stack.evaluateDirty()
                    packStackTextures(meshId, stack)
                }
                doc.attachMeshTexture(meshId, tex)
                if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
            } finally {
                liveMutationInFlight.set(false)
                if (pendingLiveMutation.get() != null) drainLiveStackMutation()
            }
        }
    }

    internal fun mutateActiveStack(announceLabel: String, block: (DittoSceneMaterialStack) -> Unit) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (layers, tex) = doc.actor.runOnKernel { scene ->
                val stack = ensureStackSync(scene, meshId)
                block(stack)
                stack.evaluateDirty()
                mapLayers(stack) to packStackTextures(meshId, stack)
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
        fillConfigs.keys.filter { it.first == meshId }.forEach { fillConfigs.remove(it) }
    }

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        reusableTextures.clear()
        packBuffers.clear()
        cachedMaterialMaps.clear()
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

    private fun mapLayers(stack: DittoSceneMaterialStack): List<MaterialLayerItem> = stack.listLayers().map { info ->
        MaterialLayerItem(
            id = info.id,
            name = info.name,
            kind = if (info.kind == KIND_PAINT) "Paint" else "Fill",
            visible = info.visible,
            opacity = info.opacity,
            blendMode = info.blendMode,
            channelMask = info.channelMask,
            hasMask = info.hasMask,
        )
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 1024
        const val MIN_TILE_RES = 256
        const val MAX_TILE_RES = 2048
        const val LARGE_UDIM_THRESHOLD = 4
        const val LARGE_UDIM_TILE_RES = 512
        const val MAT_MAP_SIZE = 256
        const val SMART_ANGLE_RAD = 0.95f
        const val SMART_MARGIN = 0.02f
        const val KIND_PAINT = 1
        const val BYTES_PER_RGBA = 4
        const val RECT_INT_COUNT = 4L
        const val MAX_DIRTY_TILE_RECTS = 64
        const val MAX_RIBBON_POINTS = 256
        const val MAX_RIBBON_FLOATS = MAX_RIBBON_POINTS * 3L
        const val OPAQUE_ALPHA = 0xFF shl 24
        const val DEFAULT_BASE_R = 0.462f
        const val DEFAULT_BASE_G = 0.476f
        const val DEFAULT_BASE_B = 0.506f
        const val DEFAULT_ROUGH = 0.48f
        const val DEFAULT_GREY_ARGB = 0xFFB8B8BF.toInt()
        const val DEFAULT_AORM_ARGB = 0x80FF7A00.toInt()
        const val MIN_PAINT_STRENGTH = 0.04f
    }
}

internal fun Ditto3dPaintController.loadPresetIntoBrush(material: DittoMatData) {
    val first = material.layers.firstOrNull()?.let { if (it.children.isNotEmpty()) it.children.first() else it }
    doc.state = doc.state.copy(
        activeMaterialName = material.name,
        paintBrush = doc.state.paintBrush.copy(
            materialPresetName = material.name,
            baseR = first?.baseR ?: doc.state.paintBrush.baseR,
            baseG = first?.baseG ?: doc.state.paintBrush.baseG,
            baseB = first?.baseB ?: doc.state.paintBrush.baseB,
            metallic = first?.metallic ?: doc.state.paintBrush.metallic,
            roughness = first?.roughness ?: doc.state.paintBrush.roughness,
            height = first?.height ?: doc.state.paintBrush.height,
        ),
    )
}

internal fun Ditto3dPaintController.updateFillLayer(layerId: Int, transform: (FillLayerConfig) -> FillLayerConfig) {
    val meshId = doc.state.activeObjectId ?: return
    val prev = fillConfigFor(layerId)
    val next = transform(prev)
    fillConfigs[meshId to layerId] = next
    val projChanged = prev.projection != next.projection ||
        prev.tiling != next.tiling ||
        prev.offsetU != next.offsetU ||
        prev.offsetV != next.offsetV ||
        prev.rotationDeg != next.rotationDeg ||
        prev.triplanarHardness != next.triplanarHardness ||
        prev.tileEdgeBlend != next.tileEdgeBlend
    val presetChanged = prev.materialPresetName != next.materialPresetName
    scheduleLiveStackMutation { stack ->
        val preset = next.materialPresetName
        if (next.projection != FillProjectionKind.Uv) {
            ensureBakedSync(stack, meshId)
        }
        if (projChanged) {
            stack.setLayerUvTransform(
                LayerUvTransformParams(
                    layerId = layerId,
                    projectionCode = next.projection.code,
                    tiling = next.tiling,
                    offsetU = next.offsetU,
                    offsetV = next.offsetV,
                    rotationRad = (next.rotationDeg * kotlin.math.PI / 180.0).toFloat(),
                    triplanarHardness = next.triplanarHardness,
                    tileEdgeBlend = next.tileEdgeBlend,
                ),
            )
        }
        if (preset != null) {
            if (presetChanged) {
                stack.setFillPbrMaps(layerId, resolveNativeMaterialMaps(preset))
            }
        } else if (presetChanged) {
            stack.setFillPbrMaps(layerId, null)
        }
        stack.setFillValues(
            FillValuesParams(
                layerId = layerId,
                r = next.baseR,
                g = next.baseG,
                b = next.baseB,
                a = next.opacity,
                metallic = next.metallic,
                roughness = next.roughness,
                height = (next.height * 0.5f + 0.5f).coerceIn(0f, 1f),
                emissiveR = next.emissiveR * next.emissiveStrength,
                emissiveG = next.emissiveG * next.emissiveStrength,
                emissiveB = next.emissiveB * next.emissiveStrength,
            ),
        )
    }
}

internal fun Ditto3dPaintController.addFillLayer() {
    val meshId = doc.state.activeObjectId ?: return
    val brush = doc.state.paintBrush
    mutateActiveStack("Add Fill Layer") { stack ->
        val id = stack.addFillLayer(brush.baseR, brush.baseG, brush.baseB, brush.metallic, brush.roughness)
        fillConfigs[meshId to id] = FillLayerConfig(
            materialPresetName = brush.materialPresetName,
            baseR = brush.baseR,
            baseG = brush.baseG,
            baseB = brush.baseB,
            metallic = brush.metallic,
            roughness = brush.roughness,
            height = brush.height,
            opacity = brush.opacity,
        )
        brush.materialPresetName?.let { preset ->
            stack.setFillPbrMaps(id, resolveNativeMaterialMaps(preset))
        }
        doc.activePaintLayerId = id
    }
}

internal fun Ditto3dPaintController.addPaintLayer() {
    mutateActiveStack("Add Paint Layer") { stack ->
        doc.activePaintLayerId = stack.addPaintLayer()
    }
}

internal fun Ditto3dPaintController.toggleLayerVisible(layerId: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val nextVis = !cur.visible
    doc.materialLayers = doc.materialLayers.map { if (it.id == layerId) it.copy(visible = nextVis) else it }
    mutateActiveStack("") { stack ->
        stack.setLayerProps(
            layerId = layerId,
            visible = nextVis,
            opacity = cur.opacity,
            blendMode = cur.blendMode,
            channelMask = cur.channelMask,
        )
    }
}

internal fun Ditto3dPaintController.updateLayerProps(layerId: Int, opacity: Float, blendMode: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    doc.materialLayers = doc.materialLayers.map {
        if (it.id == layerId) it.copy(opacity = opacity, blendMode = blendMode) else it
    }
    scheduleLiveStackMutation { stack ->
        stack.setLayerProps(
            layerId = layerId,
            visible = cur.visible,
            opacity = opacity,
            blendMode = blendMode,
            channelMask = cur.channelMask,
        )
    }
}

internal fun Ditto3dPaintController.toggleLayerChannel(layerId: Int, channelBit: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    val nextMask = cur.channelMask xor channelBit
    doc.materialLayers = doc.materialLayers.map {
        if (it.id == layerId) it.copy(channelMask = nextMask) else it
    }
    mutateActiveStack("") { stack ->
        stack.setLayerProps(
            layerId = layerId,
            visible = cur.visible,
            opacity = cur.opacity,
            blendMode = cur.blendMode,
            channelMask = nextMask,
        )
    }
}

internal fun Ditto3dPaintController.addSmartMask(layerId: Int, kind: String) {
    mutateActiveStack(if (kind == "ao") "Occlusion Mask" else "Curvature Mask") { stack ->
        val id = doc.state.activeObjectId ?: return@mutateActiveStack
        stack.bakeMeshMaps(id)
        if (kind == "ao") stack.addAoMask(layerId) else stack.addCurvatureMask(layerId)
    }
}

internal fun Ditto3dPaintController.removeLayer(layerId: Int) {
    doc.state.activeObjectId?.let { meshId -> fillConfigs.remove(meshId to layerId) }
    mutateActiveStack("Remove Layer") { stack ->
        stack.removeLayer(layerId)
        val remaining = stack.listLayers()
        if (doc.activePaintLayerId == layerId) {
            doc.activePaintLayerId = remaining.lastOrNull()?.id
        }
    }
}

internal fun Ditto3dPaintController.moveLayer(fromIdx: Int, toIdx: Int) {
    mutateActiveStack("") { stack -> stack.moveLayer(fromIdx, toIdx) }
}
