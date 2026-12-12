package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DirtyPbrPackTargets
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.MaskDab3dParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ParticleDab3dParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.packDirtyPbr
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.paintMask3dDab
import com.isycat.ditto3d.kernel.paintParticleBrush
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
import com.isycat.ditto3d.kernel.setLayerProjection
import com.isycat.ditto3d.kernel.setLayerProps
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

/**
 * Substance Painter-grade multi-layer 3D PBR painting controller backed by `dittomesh`'s native
 * `DmMaterialStack`: auto-unwraps meshes missing UV0, caches off-heap `.dittomat` PBR maps for
 * zero-alloc material stamping on both Fill layers and Paint brushes, and honors unified symmetry.
 */
internal class Ditto3dPaintController(internal val doc: Ditto3dDocument) {
    internal val stacks = HashMap<Long, DittoSceneMaterialStack>()
    private val reusableTextures = HashMap<Long, PbrTextureSet>()
    private val packBuffers = HashMap<Long, PackStagingBuffers>()
    internal val cachedMaterialMaps = HashMap<String, NativePbrMapBuffers>()
    private val mapArena: Arena = Arena.ofAuto()
    internal val fillConfigs = mutableStateMapOf<Pair<Long, Int>, FillLayerConfig>()
    internal val customChannels = mutableStateListOf<String>()
    private val liveMutationInFlight = AtomicBoolean(false)
    private val pendingLiveMutation = AtomicReference<Pair<Long, (DittoSceneMaterialStack) -> Unit>?>(null)

    private class PackStagingBuffers(val width: Int, val height: Int, val targets: DirtyPbrPackTargets)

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
            val stack = scene.studio.createMaterialStack(PAINT_TEX_SIZE, PAINT_TEX_SIZE)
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
        val layerId = resolvePaintableLayerId(stack)
        val sym = brush.effectiveSymmetry(doc.state.sceneSymmetry)
        val falloff = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth }
        if (brush.tool == PaintToolKind.Eyedropper) {
            points.lastOrNull()?.let { pickSurfaceMaterialSync(stack, meshId, it) }
            return packStackTextures(meshId, stack)
        }
        for (i in points.indices) {
            val pt = points[i]
            val prevPt = if (i > 0) points[i - 1] else pt
            val dabParams = PaintDab3dParams(
                layerId = layerId,
                cx = pt.x,
                cy = pt.y,
                cz = pt.z,
                channelMask = brush.channelMask,
                r = brush.baseR,
                g = brush.baseG,
                b = brush.baseB,
                a = effectiveAlpha,
                metallic = brush.metallic,
                roughness = brush.roughness,
                height = brush.height,
                radius = effectiveRadius,
                strength = effectiveStrength,
                falloff = falloff,
                symmetryMask = sym.axisMask,
                eraser = useEraser,
                recordUndo = recordUndo && i == 0,
            )
            dispatchPaintToolSync(stack, PaintDispatchSpec(meshId, triIndex, prevPt, pt, dabParams, sym, useEraser))
        }
        stack.evaluateDirty()
        return packStackTextures(meshId, stack)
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
        val existing = stack.listLayers()
        val chosen = doc.activePaintLayerId
        val active = existing.firstOrNull { it.id == chosen && it.kind == KIND_PAINT }
        if (active != null) return active.id
        val fallback = existing.lastOrNull { it.kind == KIND_PAINT }
        if (fallback != null) {
            doc.activePaintLayerId = fallback.id
            return fallback.id
        }
        val created = stack.addPaintLayer()
        doc.activePaintLayerId = created
        return created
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

    internal fun packStackTextures(meshId: Long, stack: DittoSceneMaterialStack): PbrTextureSet {
        val w = stack.width
        val h = stack.height
        val count = w * h
        val isNew = !reusableTextures.containsKey(meshId)
        val set = reusableTextures.getOrPut(meshId) {
            PbrTextureSet(
                baseColor = Texture2D(w, h, IntArray(count)),
                aorm = Texture2D(w, h, IntArray(count)),
                emissive = Texture2D(w, h, IntArray(count)),
                normal = Texture2D(w, h, IntArray(count)),
            )
        }
        val baseTex = set.baseColor ?: Texture2D(w, h, IntArray(count))
        val aormTex = set.aorm ?: Texture2D(w, h, IntArray(count))
        val normTex = set.normal ?: Texture2D(w, h, IntArray(count))
        val emTex = set.emissive ?: Texture2D(w, h, IntArray(count))
        val staging = packBuffers[meshId]?.takeIf { it.width == w && it.height == h }
            ?: PackStagingBuffers(
                width = w,
                height = h,
                targets = DirtyPbrPackTargets(
                    baseArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                    aormArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                    normalArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                    emissiveArgbSeg = mapArena.allocate(ValueLayout.JAVA_INT, count.toLong()),
                    rectSeg = mapArena.allocate(ValueLayout.JAVA_INT, RECT_INT_COUNT),
                ),
            ).also { packBuffers[meshId] = it }

        val dirty = stack.packDirtyPbr(staging.targets, pixelCap = count, fullRepack = isNew) ?: return set
        val isFullRect = isNew || (dirty[2] == w && dirty[3] == h)
        syncPackedTexture(staging.targets.baseArgbSeg, baseTex, dirty, isFullRect)
        syncPackedTexture(staging.targets.aormArgbSeg, aormTex, dirty, isFullRect)
        syncPackedTexture(staging.targets.normalArgbSeg, normTex, dirty, isFullRect)
        syncPackedTexture(staging.targets.emissiveArgbSeg, emTex, dirty, isFullRect)
        return set
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 1024
        const val MAT_MAP_SIZE = 256
        const val SMART_ANGLE_RAD = 0.95f
        const val SMART_MARGIN = 0.02f
        const val KIND_PAINT = 1
        const val BYTES_PER_RGBA = 4
        const val RECT_INT_COUNT = 4L
        const val OPAQUE_ALPHA = 0xFF shl 24
        const val DEFAULT_BASE_R = 0.72f
        const val DEFAULT_BASE_G = 0.72f
        const val DEFAULT_BASE_B = 0.75f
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
    val projChanged = prev.projection != next.projection || prev.tiling != next.tiling
    val presetChanged = prev.materialPresetName != next.materialPresetName
    scheduleLiveStackMutation { stack ->
        val preset = next.materialPresetName
        if (projChanged) {
            stack.setLayerProjection(layerId, next.projection.code, tiling = next.tiling)
        }
        if (preset != null) {
            if (presetChanged) {
                stack.setFillPbrMaps(layerId, resolveNativeMaterialMaps(preset))
            }
        } else {
            if (presetChanged) {
                stack.setFillPbrMaps(layerId, null)
            }
            stack.setFillValues(
                FillValuesParams(
                    layerId = layerId,
                    r = next.baseR,
                    g = next.baseG,
                    b = next.baseB,
                    metallic = next.metallic,
                    roughness = next.roughness,
                    height = next.height,
                ),
            )
        }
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
