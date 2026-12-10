package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.moveLayer
import com.isycat.ditto3d.kernel.paint3dDab
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.ditto3d.kernel.removeLayer
import com.isycat.ditto3d.kernel.setLayerProps
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import kotlinx.coroutines.launch

/**
 * Substance Painter-grade multi-layer 3D PBR painting controller backed by `dittomesh`'s native
 * `DmMaterialStack`.
 */
internal class Ditto3dPaintController(internal val doc: Ditto3dDocument) {
    private val stacks = HashMap<Long, DittoSceneMaterialStack>()
    private val reusableTextures = HashMap<Long, PbrTextureSet>()
    internal val customChannels = ArrayList<String>()

    fun customChannelNames(): List<String> = customChannels.toList()

    fun ensureStackSync(scene: DittoScene, meshId: Long): DittoSceneMaterialStack = stacks.getOrPut(meshId) {
        val stack = scene.studio.createMaterialStack(PAINT_TEX_SIZE, PAINT_TEX_SIZE)
        stack.addFillLayer(DEFAULT_BASE_R, DEFAULT_BASE_G, DEFAULT_BASE_B, metallic = 0f, roughness = DEFAULT_ROUGH)
        val paintId = stack.addPaintLayer()
        doc.activePaintLayerId = paintId
        stack.evaluateDirty()
        stack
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
        val effectiveStrength = (brush.strength * pen.strengthMultiplier(pressure, isStylus)).coerceIn(MIN_PAINT_STRENGTH, 1f)
        val effectiveAlpha = pen.opacityMultiplier(pressure, isStylus).coerceIn(MIN_PAINT_STRENGTH, 1f)
        val useEraser = brush.tool == PaintToolKind.Eraser || (isEraser && pen.autoSwitchEraser)
        val layerId = resolvePaintableLayerId(stack)
        val params = PaintDab3dParams(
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
            symmetryMask = if (brush.symmetryX) 1 else 0,
            eraser = useEraser,
            recordUndo = recordUndo,
        )
        if (brush.tool == PaintToolKind.PolygonFill) {
            stack.polygonFill3d(meshId, triIndex, params)
        } else {
            stack.paint3dDab(meshId, params)
        }
        stack.evaluateDirty()
        return packStackTextures(meshId, stack)
    }

    fun syncActiveMeshLayers() {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val layers = doc.actor.runOnKernel { scene ->
                mapLayers(ensureStackSync(scene, meshId))
            }
            doc.materialLayers = layers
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
            doc.texturesByMesh = doc.texturesByMesh + (meshId to listOf(tex))
            if (announceLabel.isNotBlank()) doc.announce(announceLabel)
            doc.requestRender()
            doc.studio.refreshUvPreview()
        }
    }

    fun updateBrush(transform: (PaintBrushState) -> PaintBrushState) {
        doc.state = doc.state.copy(paintBrush = transform(doc.state.paintBrush))
        doc.sculptCursor = doc.sculptCursor?.copy(radius = doc.state.paintBrush.radius)
        doc.requestRender()
    }

    fun closeAll() {
        for (stack in stacks.values) stack.close()
        stacks.clear()
        reusableTextures.clear()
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

    private fun packStackTextures(meshId: Long, stack: DittoSceneMaterialStack): PbrTextureSet {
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
        for (i in 0 until count) {
            val o = i * BYTES_PER_RGBA
            if (o + ALPHA_BYTE_OFFSET < baseRgba.size) {
                val r = baseRgba[o].toInt() and BYTE_MASK
                val g = baseRgba[o + 1].toInt() and BYTE_MASK
                val b = baseRgba[o + 2].toInt() and BYTE_MASK
                basePixels[i] = OPAQUE_ALPHA or (r shl SHIFT_RED) or (g shl SHIFT_GREEN) or b
            } else {
                basePixels[i] = DEFAULT_GREY_ARGB
            }
            val ao = if (o < aoRgba.size) aoRgba[o].toInt() and BYTE_MASK else BYTE_MASK
            val rough = if (o < roughRgba.size) roughRgba[o].toInt() and BYTE_MASK else DEFAULT_ROUGH_BYTE
            val metal = if (o < metalRgba.size) metalRgba[o].toInt() and BYTE_MASK else 0
            aormPixels[i] = OPAQUE_ALPHA or (ao shl SHIFT_RED) or (rough shl SHIFT_GREEN) or metal
        }
        baseTex.bumpRevision()
        aormTex.bumpRevision()
        return set
    }

    internal companion object {
        const val PAINT_TEX_SIZE = 512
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
        const val MIN_PAINT_STRENGTH = 0.04f
    }
}

internal fun Ditto3dPaintController.loadPresetIntoBrush(material: DittoMatData) {
    val first = material.layers.firstOrNull()?.let { if (it.children.isNotEmpty()) it.children.first() else it }
    doc.state = doc.state.copy(
        activeMaterialName = material.name,
        paintBrush = if (first != null) {
            doc.state.paintBrush.copy(
                baseR = first.baseR,
                baseG = first.baseG,
                baseB = first.baseB,
                metallic = first.metallic,
                roughness = first.roughness,
                height = first.height,
            )
        } else {
            doc.state.paintBrush
        },
    )
    doc.announce("Brush: ${material.name}")
}

internal fun Ditto3dPaintController.addFillLayer() {
    val brush = doc.state.paintBrush
    mutateActiveStack("Add Fill Layer") { stack ->
        doc.activePaintLayerId = stack.addFillLayer(brush.baseR, brush.baseG, brush.baseB, brush.metallic, brush.roughness)
    }
}

internal fun Ditto3dPaintController.addPaintLayer() {
    mutateActiveStack("Add Paint Layer") { stack ->
        doc.activePaintLayerId = stack.addPaintLayer()
    }
}

internal fun Ditto3dPaintController.toggleLayerVisible(layerId: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
    mutateActiveStack(if (cur.visible) "Hide Layer" else "Show Layer") { stack ->
        stack.setLayerProps(layerId, visible = !cur.visible, opacity = cur.opacity, blendMode = cur.blendMode)
    }
}

internal fun Ditto3dPaintController.updateLayerProps(layerId: Int, opacity: Float, blendMode: Int) {
    val cur = doc.materialLayers.firstOrNull { it.id == layerId } ?: return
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
    mutateActiveStack("Remove Layer") { stack -> stack.removeLayer(layerId) }
}

internal fun Ditto3dPaintController.moveLayer(fromIdx: Int, toIdx: Int) {
    mutateActiveStack("Reorder Layer") { stack -> stack.moveLayer(fromIdx, toIdx) }
}

internal fun Ditto3dPaintController.registerCustomChannel(name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    if (trimmed !in customChannels) customChannels.add(trimmed)
    mutateActiveStack("Channel: $trimmed") { stack -> stack.registerCustomChannel(trimmed) }
}
