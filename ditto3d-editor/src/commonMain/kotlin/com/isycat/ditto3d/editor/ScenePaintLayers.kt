package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.dittomat.DittoMatData
import kotlinx.coroutines.launch

internal expect class Ditto3dPaintController(doc: Ditto3dDocument) : ScenePaintLayers

internal suspend fun Ditto3dDocument.syncPaintAfterUvChange(id: Long, saveUndo: Boolean = true): Boolean {
    val reprojected = paint.reprojectAfterUvChange(id, saveUndo) ?: return false
    paint.attachTexture(id, reprojected)
    return true
}

internal data class PaintTileShape(val tileSize: Int, val columns: Int)

internal interface PaintStrokes {
    suspend fun beginPaintStroke(meshId: Long)
    suspend fun endPaintStroke(meshId: Long): Pair<Boolean, Int?>
    suspend fun paintRibbon(
        meshId: Long,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pressure: Float = 1f,
        isStylus: Boolean = false,
        isEraser: Boolean = false,
    ): PbrTextureSet

    fun attachTextureAfterDrag(meshId: Long, textures: PbrTextureSet, rendered: Boolean)

    suspend fun stepPaintDragAndRender(
        request: PaintDragStepRequest,
        buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
    ): PaintDragStepOutcome?

    suspend fun paint2dDabsFast(meshId: Long, edit: LayerEdit.Dabs2d): PbrTextureSet
}

internal interface PaintStackReader {
    suspend fun readStack(meshId: Long): Pair<List<MaterialLayerItem>, PbrTextureSet>
    suspend fun readLayers(meshId: Long): List<MaterialLayerItem> = readStack(meshId).first
}

internal abstract class ScenePaintLayers(internal val doc: Ditto3dDocument) :
    PaintStrokes,
    PaintStackReader {
    internal val fillConfigs = mutableStateMapOf<Pair<Long, Int>, FillLayerConfig>()
    internal val customChannels = mutableStateListOf<String>()
    internal val customBrushEnabled = mutableStateMapOf<String, Boolean>()
    internal val customBrushValues = mutableStateMapOf<String, Float>()

    internal abstract suspend fun resizeStack(meshId: Long, resolution: Int): Pair<Int, PbrTextureSet>
    internal abstract suspend fun displace(meshId: Long, strength: Float, midlevel: Float): Int
    internal abstract suspend fun setAlpha(meshId: Long, width: Int, height: Int, values: FloatArray?, angle: Float)
    internal var customAlpha: DecodedBrushAlpha? = null
    internal val loadedAlphas = mutableStateListOf<DecodedBrushAlpha>()

    internal abstract suspend fun reprojectAfterUvChange(meshId: Long, saveUndo: Boolean = true): PbrTextureSet?
    internal abstract suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int = DEFAULT_3MF_MAX_COLORS,
        scaleToMm: Float = DEFAULT_3MF_SCALE_MM,
        maxSubdiv: Int = DEFAULT_3MF_MAX_SUBDIV,
        paintMode: Int = DEFAULT_3MF_PAINT_MODE,
    ): ByteArray
    internal abstract fun attachTexture(meshId: Long, textures: PbrTextureSet)
    override fun attachTextureAfterDrag(meshId: Long, textures: PbrTextureSet, rendered: Boolean) = attachTexture(meshId, textures)
    override suspend fun stepPaintDragAndRender(
        request: PaintDragStepRequest,
        buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
    ): PaintDragStepOutcome? = defaultStepPaintDragAndRender(request, buildPoints)
    internal abstract suspend fun executeEdit(meshId: Long, edit: LayerEdit, saveUndo: Boolean): LayerEditResult
    override suspend fun paint2dDabsFast(meshId: Long, edit: LayerEdit.Dabs2d): PbrTextureSet =
        executeEdit(meshId, edit, saveUndo = false).textures
    internal open suspend fun refreshCustomSoloTexture(meshId: Long, channelName: String?) = Unit

    /** A fresh grayscale texture of one custom channel's composite, for the 2D view; null where the platform cannot pack it. */
    internal open suspend fun customChannelPreview(meshId: Long, channelName: String): com.isycat.ditto3d.viewport.Texture2D? = null

    internal val stroke2d = Paint2dStrokeQueue(this)

    private val pending = mutableMapOf<Pair<Long, Int>, LayerEdit>()
    private var draining = false

    internal fun updateLive(meshId: Long, slot: Int, edit: LayerEdit) {
        val key = meshId to slot
        val previous = pending[key]
        pending[key] = if (edit is LayerEdit.ConfigureFill && previous is LayerEdit.ConfigureFill && previous.changeMaps) {
            edit.copy(changeMaps = true)
        } else {
            edit
        }
        if (draining) return
        draining = true
        doc.context.scope.launch {
            try {
                while (pending.isNotEmpty()) {
                    val key = pending.keys.first()
                    val next = pending.remove(key) ?: continue
                    val result = executeEdit(key.first, next, saveUndo = false)
                    attachTexture(key.first, result.textures)
                    if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
                }
            } finally {
                draining = false
            }
        }
    }

    internal companion object {
        const val MAT_MAP_SIZE = 256
        const val OPAQUE_ALPHA = 0xFF shl 24
        const val NEUTRAL_HEIGHT_ALPHA = 0x80 shl 24
        const val RGB_MASK = 0x00FF_FFFF
        const val DEFAULT_GREY_ARGB = 0xFFB8B8BF.toInt()
        const val DEFAULT_AORM_ARGB = 0x80FF7A00.toInt()
        const val IMPORTED_MATERIAL_LAYER_NAME = "Imported Material"
        const val SMART_ANGLE_RAD = 0.95f
        const val SMART_MARGIN = 0.02f
        const val KIND_PAINT = 1
        const val KIND_GRAPH = 2
        const val KIND_ADJUST = 3
        const val KIND_GROUP = 4

        fun kindLabel(kindCode: Int): String = when (kindCode) {
            KIND_PAINT -> "Paint"
            KIND_GRAPH -> "Graph"
            KIND_ADJUST -> "Adjust"
            KIND_GROUP -> "Group"
            else -> "Fill"
        }
        const val MIN_TILE_RES = 256
        const val MAX_TILE_RES = 4096
        const val LARGE_UDIM_THRESHOLD = 4
        const val LARGE_UDIM_TILE_RES = 512
        const val DEFAULT_BASE_R = 0.462f
        const val DEFAULT_BASE_G = 0.476f
        const val DEFAULT_BASE_B = 0.506f
        const val DEFAULT_ROUGH = 0.48f
        const val DEFAULT_3MF_MAX_COLORS = 8
        const val DEFAULT_3MF_SCALE_MM = 1000f
        const val DEFAULT_3MF_MAX_SUBDIV = 2
        const val DEFAULT_3MF_PAINT_MODE = 2
    }
}

internal class Paint2dStrokeQueue(private val layers: ScenePaintLayers) {
    private sealed interface Op {
        data class Begin(val meshId: Long) : Op
        data class Dabs(val meshId: Long, val edit: LayerEdit.Dabs2d) : Op
        data class End(val meshId: Long, val label: String) : Op
    }

    private val ops = ArrayDeque<Op>()
    private var draining = false

    fun begin(meshId: Long) {
        ops.addLast(Op.Begin(meshId))
        drain()
    }

    private fun Op.canMergeDabs(meshId: Long, edit: LayerEdit.Dabs2d): Boolean {
        if (this !is Op.Dabs || this.meshId != meshId) return false
        return this.edit.selected == edit.selected && this.edit.mask == edit.mask
    }

    fun queueDabs(meshId: Long, edit: LayerEdit.Dabs2d) {
        val last = ops.lastOrNull()
        if (last != null && last.canMergeDabs(meshId, edit)) {
            val prev = (ops.removeLast() as Op.Dabs).edit
            ops.addLast(Op.Dabs(meshId, edit.copy(points = prev.points + edit.points)))
        } else {
            ops.addLast(Op.Dabs(meshId, edit))
        }
        drain()
    }

    fun end(meshId: Long, label: String) {
        ops.addLast(Op.End(meshId, label))
        drain()
    }

    private fun drain() {
        if (draining) return
        draining = true
        val doc = layers.doc
        doc.context.scope.launch {
            try {
                while (ops.isNotEmpty()) {
                    when (val op = ops.removeFirst()) {
                        is Op.Begin -> layers.beginPaintStroke(op.meshId)
                        is Op.Dabs -> layers.attachTexture(op.meshId, layers.paint2dDabsFast(op.meshId, op.edit))
                        is Op.End -> finishStroke(op.meshId, op.label)
                    }
                }
            } finally {
                draining = false
            }
        }
    }

    private suspend fun finishStroke(meshId: Long, label: String) {
        val doc = layers.doc
        val (recorded, strokes) = layers.endPaintStroke(meshId)
        if (recorded) {
            doc.textureRevision++
            layers.recordPaintEdit(meshId, label)
        }
        if (strokes != null && doc.paintStrokeCount != strokes) {
            doc.paintStrokeCount = strokes
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
    }
}

internal fun Ditto3dPaintController.fillConfigFor(layerId: Int): FillLayerConfig {
    val meshId = doc.state.activeObjectId ?: return FillLayerConfig()
    return fillConfigs[meshId to layerId] ?: FillLayerConfig()
}

internal fun Ditto3dPaintController.updateBrush(transform: (PaintBrushState) -> PaintBrushState) {
    doc.state = doc.state.copy(paintBrush = transform(doc.state.paintBrush))
    doc.sculptCursor = doc.sculptCursor?.copy(
        radius = doc.state.paintBrush.radius,
        innerRatio = doc.state.paintBrush.falloffHardness,
    )
    doc.requestFastRender()
}

internal fun Ditto3dPaintController.loadPresetIntoBrush(material: DittoMatData) {
    val flatLayers = material.layers.flatMap { layer -> layer.children.ifEmpty { listOf(layer) } }
    val visibleLayers = flatLayers.filter { it.visible }
    val first = visibleLayers.firstOrNull() ?: flatLayers.firstOrNull()
    val firstEmissive = visibleLayers.firstOrNull { it.enableEmissive && it.emissive > EMISSIVE_EPS }
    val allEnabled = visibleLayers.isEmpty()
    val updated = doc.state.paintBrush.copy(
        materialPresetName = material.name,
        baseR = first?.baseR ?: ScenePaintLayers.DEFAULT_BASE_R,
        baseG = first?.baseG ?: ScenePaintLayers.DEFAULT_BASE_G,
        baseB = first?.baseB ?: ScenePaintLayers.DEFAULT_BASE_B,
        metallic = first?.metallic ?: 0f,
        roughness = first?.roughness ?: ScenePaintLayers.DEFAULT_ROUGH,
        height = first?.height ?: 0f,
        opacity = first?.opacity ?: 1f,
    ).withPresetChannels(visibleLayers, firstEmissive, allEnabled)
    doc.state = doc.state.copy(activeMaterialName = material.name, paintBrush = updated)
}

private fun PaintBrushState.withPresetChannels(
    visibleLayers: List<com.isycat.dittomat.MatLayer>,
    firstEmissive: com.isycat.dittomat.MatLayer?,
    allEnabled: Boolean,
): PaintBrushState = copy(
    emissiveR = firstEmissive?.baseR ?: 0f,
    emissiveG = firstEmissive?.baseG ?: 0f,
    emissiveB = firstEmissive?.baseB ?: 0f,
    emissiveStrength = firstEmissive?.emissive ?: 0f,
    paintBaseColor = allEnabled || visibleLayers.any { it.enableBaseColor },
    paintMetallic = allEnabled || visibleLayers.any { it.enableMetallic },
    paintRoughness = allEnabled || visibleLayers.any { it.enableRoughness },
    paintHeight = allEnabled || visibleLayers.any { it.enableHeight },
    paintEmissive = firstEmissive != null,
    paintOpacity = visibleLayers.any { it.opacity < FULL_OPACITY_EPS },
)

private const val EMISSIVE_EPS = 0.001f
private const val FULL_OPACITY_EPS = 0.999f

internal fun ScenePaintLayers.reprojectActiveResolution(tileResolution: Int) {
    val meshId = doc.state.activeObjectId ?: return
    val res = tileResolution.coerceIn(ScenePaintLayers.MIN_TILE_RES, ScenePaintLayers.MAX_TILE_RES)
    doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = res))
    doc.context.scope.launch {
        val (replayed, tex) = resizeStack(meshId, res)
        attachTexture(meshId, tex)
        doc.announce(Ditto3dStrings.paintReprojected(count = replayed, size = res))
    }
}

internal fun ScenePaintLayers.applyCrackFreeDisplacement() {
    val meshId = doc.state.activeObjectId ?: return
    val strength = doc.state.paintBrush.displacementStrength
    doc.context.scope.launch {
        if (displace(meshId, strength, midlevel = .5f) > 0) doc.refreshGeometryAfterEdit(meshId, Ditto3dStrings.paintHeightDisplacement())
    }
}

internal data class BakeMapsRequest(
    val highPolyMeshId: Long = 0L,
    val resolution: Int? = null,
    val cageExtrusion: Float = BakeHighPolyParams.DEFAULT_CAGE_EXTRUSION,
    val aoRays: Int = BakeHighPolyParams.DEFAULT_AO_RAYS,
    val seamDilationPx: Int = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
    val mapMask: Int = BakeMapFlags.ALL,
    val flipGreen: Boolean = false,
)

internal fun Ditto3dStudioActions.bakeMaterialMaps(req: BakeMapsRequest = BakeMapsRequest()) {
    val meshId = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val targetRes = req.resolution?.coerceIn(ScenePaintLayers.MIN_TILE_RES, ScenePaintLayers.MAX_TILE_RES)
        if (targetRes != null && targetRes != doc.state.paintBrush.textureResolution) {
            doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = targetRes))
            doc.paint.resizeStack(meshId, targetRes)
        }
        val result = doc.paint.executeEdit(
            meshId,
            LayerEdit.Bake(
                force = true,
                highPolyMeshId = req.highPolyMeshId,
                cageExtrusion = req.cageExtrusion,
                aoRays = req.aoRays,
                seamDilationPx = req.seamDilationPx,
                mapMask = req.mapMask,
                flipGreen = req.flipGreen,
            ),
            saveUndo = false,
        )
        doc.paint.attachTexture(meshId, result.textures)
        doc.announce(Ditto3dStrings.paintBaked())
    }
}

internal fun ScenePaintLayers.syncActiveMeshLayers() {
    val meshId = doc.state.activeObjectId ?: run {
        doc.materialLayers = emptyList()
        doc.activePaintLayerId = null
        return
    }
    doc.context.scope.launch {
        val snapshot = if (doc.texturesByMesh[meshId].isNullOrEmpty()) readStack(meshId) else null
        val layers = snapshot?.first ?: readLayers(meshId)
        if (doc.state.activeObjectId != meshId) return@launch
        doc.materialLayers = layers
        if (snapshot != null && doc.texturesByMesh[meshId].isNullOrEmpty()) {
            attachTexture(meshId, snapshot.second)
        }
        if (doc.activePaintLayerId == null || layers.none { it.id == doc.activePaintLayerId }) {
            doc.activePaintLayerId = layers.lastOrNull { it.kind == "Paint" }?.id ?: layers.lastOrNull()?.id
        }
    }
}

internal fun ScenePaintLayers.paintTileShape(detectedColumns: Int): PaintTileShape {
    val columns = detectedColumns.coerceIn(1, doc.state.uvPrefs.udimTiles.coerceAtLeast(1))
    val requested = doc.state.paintBrush.textureResolution.coerceIn(
        ScenePaintLayers.MIN_TILE_RES,
        ScenePaintLayers.MAX_TILE_RES,
    )
    val tileSize = if (columns > ScenePaintLayers.LARGE_UDIM_THRESHOLD) {
        requested.coerceAtMost(ScenePaintLayers.LARGE_UDIM_TILE_RES)
    } else {
        requested
    }
    return PaintTileShape(tileSize, columns)
}

internal inline fun ScenePaintLayers.initializePaintLayers(meshId: Long, addFill: (FillLayerConfig) -> Int, addPaint: () -> Int): Int {
    val fill = FillLayerConfig(
        baseR = ScenePaintLayers.DEFAULT_BASE_R,
        baseG = ScenePaintLayers.DEFAULT_BASE_G,
        baseB = ScenePaintLayers.DEFAULT_BASE_B,
        metallic = 0f,
        roughness = ScenePaintLayers.DEFAULT_ROUGH,
    )
    val fillId = addFill(fill)
    fillConfigs[meshId to fillId] = fill
    val paintId = addPaint()
    if (doc.state.activeObjectId == meshId) doc.activePaintLayerId = paintId
    return paintId
}
