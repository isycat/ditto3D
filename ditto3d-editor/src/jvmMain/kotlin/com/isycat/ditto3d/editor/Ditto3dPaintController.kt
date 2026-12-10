package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.FillValuesParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.NativePbrMapBuffers
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.setFillPbrMaps
import com.isycat.ditto3d.kernel.setFillValues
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

/**
 * Substance Painter-grade multi-layer 3D PBR painting controller backed by `dittomesh`'s native
 * `DmMaterialStack`: auto-unwraps meshes missing UV0, caches off-heap `.dittomat` PBR maps for
 * zero-alloc material stamping on both Fill layers and Paint brushes, and honors unified symmetry.
 */
internal class Ditto3dPaintController(internal val doc: Ditto3dDocument) {
    private val stacks = HashMap<Long, DittoSceneMaterialStack>()
    private val reusableTextures = HashMap<Long, PbrTextureSet>()
    private val cachedMaterialMaps = HashMap<String, NativePbrMapBuffers>()
    private val uvTopologyKey = HashMap<Long, Pair<Long, Int>>()
    private val mapArena: Arena = Arena.ofAuto()
    internal val fillConfigs = mutableStateMapOf<Int, FillLayerConfig>()
    internal val customChannels = mutableStateListOf<String>()

    fun fillConfigFor(layerId: Int): FillLayerConfig = fillConfigs[layerId] ?: FillLayerConfig()

    fun ensureStackSync(scene: DittoScene, meshId: Long): DittoSceneMaterialStack {
        // Re-unwrap automatically when UV0 is missing OR after Dyntopo/Edit topology changes
        // so sculpted triangles never inherit stale/zero UVs and painting stays 1:1 aligned.
        val srvBefore = scene.surface.syncSurfaceRenderView(meshId)
        val topoKey = srvBefore.generations.topology to srvBefore.triCount
        val prevKey = uvTopologyKey[meshId]
        val needsUnwrap = scene.surface.syncUvOverlay(meshId).edgeCount == 0 ||
            (prevKey != null && prevKey != topoKey)
        if (needsUnwrap) {
            scene.uv.smartProject(meshId, angleLimitRad = SMART_ANGLE_RAD, margin = SMART_MARGIN)
            val srvAfter = scene.surface.syncSurfaceRenderView(meshId)
            uvTopologyKey[meshId] = srvAfter.generations.topology to srvAfter.triCount
            doc.directMeshInputs = doc.directMeshInputs.map { input ->
                if (input.id == meshId) input.copy(surfaceView = srvAfter) else input
            }
        } else if (prevKey == null) {
            uvTopologyKey[meshId] = topoKey
        }
        return stacks.getOrPut(meshId) {
            val stack = scene.studio.createMaterialStack(PAINT_TEX_SIZE, PAINT_TEX_SIZE)
            val fillId = stack.addFillLayer(DEFAULT_BASE_R, DEFAULT_BASE_G, DEFAULT_BASE_B, metallic = 0f, roughness = DEFAULT_ROUGH)
            fillConfigs[fillId] = FillLayerConfig(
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

    fun paintAtSync(
        scene: DittoScene,
        meshId: Long,
        hitPos: Vec3,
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
        val dabParams = PaintDab3dParams(
            layerId = layerId,
            cx = hitPos.x,
            cy = hitPos.y,
            cz = hitPos.z,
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
            recordUndo = recordUndo,
        )
        if (brush.tool == PaintToolKind.PolygonFill) {
            stack.polygonFill3d(meshId, triIndex, dabParams)
        } else {
            val matMaps = brush.materialPresetName?.let(::resolveNativeMaterialMaps)
            stack.paint3dMaterialDab(
                meshId,
                MaterialDab3dParams(
                    dab = dabParams,
                    symOriginX = sym.origin.x,
                    symOriginY = sym.origin.y,
                    symOriginZ = sym.origin.z,
                    radialCount = sym.radialCount,
                    radialAxis = sym.radialAxis,
                    tiling = brush.materialTiling,
                    maps = matMaps,
                ),
            )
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

    fun invalidateMaterialCache(presetName: String) {
        cachedMaterialMaps.remove(presetName)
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
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val (layers, tex) = doc.actor.runOnKernel { scene ->
                val stack = ensureStackSync(scene, meshId)
                mapLayers(stack) to packStackTextures(meshId, stack)
            }
            doc.materialLayers = layers
            if (doc.texturesByMesh[meshId].isNullOrEmpty()) {
                doc.attachMeshTexture(meshId, tex)
            }
            if (doc.activePaintLayerId == null || layers.none { it.id == doc.activePaintLayerId }) {
                doc.activePaintLayerId = layers.lastOrNull { it.kind == "Paint" }?.id ?: layers.lastOrNull()?.id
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
            doc.studio.refreshUvPreview()
        }
    }

    fun updateBrush(transform: (PaintBrushState) -> PaintBrushState) {
        doc.state = doc.state.copy(paintBrush = transform(doc.state.paintBrush))
        doc.sculptCursor = doc.sculptCursor?.copy(radius = doc.state.paintBrush.radius)
        doc.requestFastRender()
    }

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        reusableTextures.clear()
        cachedMaterialMaps.clear()
    }

    private fun resolvePaintableLayerId(stack: DittoSceneMaterialStack): Int {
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
        )
    }

    internal fun packStackTextures(meshId: Long, stack: DittoSceneMaterialStack): PbrTextureSet {
        val w = stack.width
        val h = stack.height
        val count = w * h
        val baseRgba = stack.packChannelRgba8(CH_BASE_COLOR, srgb = true)
        val metalRgba = stack.packChannelRgba8(CH_METALLIC, srgb = false)
        val roughRgba = stack.packChannelRgba8(CH_ROUGHNESS, srgb = false)
        val aoRgba = stack.packChannelRgba8(CH_AO, srgb = false)

        val set = reusableTextures.getOrPut(meshId) {
            PbrTextureSet(
                baseColor = Texture2D(w, h, IntArray(count)),
                aorm = Texture2D(w, h, IntArray(count)),
            )
        }
        val baseTex = set.baseColor ?: Texture2D(w, h, IntArray(count))
        val aormTex = set.aorm ?: Texture2D(w, h, IntArray(count))
        val basePixels = baseTex.pixels
        val aormPixels = aormTex.pixels
        // Flip Y on pack: MaterialLayerStack stores v=0 at row 0 (bottom-up), while GpuViewportShaders
        // and UvEditorCanvas sample Texture2D top-down (v=1 at row 0).
        for (y in 0 until h) {
            val srcRow = (h - 1 - y) * w
            val dstRow = y * w
            for (x in 0 until w) {
                val dstIdx = dstRow + x
                val o = (srcRow + x) * BYTES_PER_RGBA
                if (o + ALPHA_BYTE_OFFSET < baseRgba.size) {
                    val r = baseRgba[o].toInt() and BYTE_MASK
                    val g = baseRgba[o + 1].toInt() and BYTE_MASK
                    val b = baseRgba[o + 2].toInt() and BYTE_MASK
                    basePixels[dstIdx] = OPAQUE_ALPHA or (r shl SHIFT_RED) or (g shl SHIFT_GREEN) or b
                } else {
                    basePixels[dstIdx] = DEFAULT_GREY_ARGB
                }
                val ao = if (o < aoRgba.size) aoRgba[o].toInt() and BYTE_MASK else BYTE_MASK
                val rough = if (o < roughRgba.size) roughRgba[o].toInt() and BYTE_MASK else DEFAULT_ROUGH_BYTE
                val metal = if (o < metalRgba.size) metalRgba[o].toInt() and BYTE_MASK else 0
                aormPixels[dstIdx] = OPAQUE_ALPHA or (ao shl SHIFT_RED) or (rough shl SHIFT_GREEN) or metal
            }
        }
        baseTex.bumpRevision()
        aormTex.bumpRevision()
        return set
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 512
        const val MAT_MAP_SIZE = 128
        const val SMART_ANGLE_RAD = 0.95f
        const val SMART_MARGIN = 0.02f
        const val KIND_PAINT = 1
        const val CH_BASE_COLOR = 0
        const val CH_METALLIC = 1
        const val CH_ROUGHNESS = 2
        const val CH_AO = 5
        const val BYTES_PER_RGBA = 4
        const val ALPHA_BYTE_OFFSET = 3
        const val SHIFT_RED = 16
        const val SHIFT_GREEN = 8
        const val BYTE_MASK = 0xFF
        const val OPAQUE_ALPHA = 0xFF shl 24
        const val DEFAULT_BASE_R = 0.72f
        const val DEFAULT_BASE_G = 0.72f
        const val DEFAULT_BASE_B = 0.75f
        const val DEFAULT_ROUGH = 0.48f
        const val DEFAULT_ROUGH_BYTE = 122
        const val DEFAULT_GREY_ARGB = 0xFFB8B8BF.toInt()
        const val DEFAULT_AORM_ARGB = 0xFFFF7A00.toInt()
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
    val next = transform(fillConfigFor(layerId))
    fillConfigs[layerId] = next
    mutateActiveStack("") { stack ->
        val preset = next.materialPresetName
        if (preset != null) {
            stack.setFillPbrMaps(layerId, resolveNativeMaterialMaps(preset))
        } else {
            stack.setFillPbrMaps(layerId, null)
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
    val brush = doc.state.paintBrush
    mutateActiveStack("Add Fill Layer") { stack ->
        val id = stack.addFillLayer(brush.baseR, brush.baseG, brush.baseB, brush.metallic, brush.roughness)
        fillConfigs[id] = FillLayerConfig(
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
        stack.setLayerProps(layerId, visible = nextVis, opacity = cur.opacity, blendMode = cur.blendMode)
    }
}

internal fun Ditto3dPaintController.updateLayerProps(layerId: Int, opacity: Float, blendMode: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    doc.materialLayers = doc.materialLayers.map {
        if (it.id == layerId) it.copy(opacity = opacity, blendMode = blendMode) else it
    }
    mutateActiveStack("") { stack ->
        stack.setLayerProps(layerId, visible = cur.visible, opacity = opacity, blendMode = blendMode)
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
    fillConfigs.remove(layerId)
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
