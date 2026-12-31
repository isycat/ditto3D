package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.BakeMatchMode
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.dittomat.DittoMatData
import kotlinx.coroutines.launch

internal expect class Ditto3dPaintController(doc: Ditto3dDocument) : ScenePaintLayers

internal suspend fun Ditto3dDocument.syncPaintAfterUvChange(id: Long): Boolean {
    val sets = paint.setsOf(id)
    for (set in sets) {
        paint.reprojectAfterUvChange(set)?.let { paint.attachTexture(set, it) }
        paint.evaluateFillsForNewUvs(set)
    }
    return sets.isNotEmpty()
}

internal data class PaintTileShape(val tileSize: Int, val columns: Int)

/** How a remesh ended, with the textures of the sets of paint layers that show. */
internal class PaintedRemesh(val report: RemeshReport, val textures: Map<PaintSet, PbrTextureSet>)

internal interface PaintStrokes {
    suspend fun beginPaintStroke(set: PaintSet)

    /** The material slot of a mesh that a stroke along [ray] is for: [chosen] where it lies in front or close behind. Null beside the mesh. */
    suspend fun pickSlot(meshId: Long, ray: RayQuery, chosen: Int): Int?

    /** Where [ray] meets the faces that a set with layers belongs to. */
    suspend fun raycast(set: PaintSet, ray: RayQuery): RayHit?
    suspend fun endPaintStroke(set: PaintSet): Pair<Boolean, Int?>
    suspend fun paintRibbon(
        set: PaintSet,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pen: PaintPen = PaintPen(1f, false, false),
    ): PbrTextureSet

    fun attachTextureAfterDrag(set: PaintSet, textures: PbrTextureSet, rendered: Boolean)

    suspend fun stepPaintDragAndRender(request: PaintDragStepRequest): PaintDragStepOutcome

    /** Paints [edits] in turn and packs the textures once for them all. */
    suspend fun paint2dDabsFast(set: PaintSet, edits: List<LayerEdit.Dabs2d>): PbrTextureSet
}

internal interface PaintStackReader {
    suspend fun readStack(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet>
    suspend fun readLayers(set: PaintSet): List<MaterialLayerItem> = readStack(set).first
    suspend fun hasLayers(set: PaintSet): Boolean

    /** All sets that have layers, also those that only undoing can bring back. */
    suspend fun paintedSets(): Set<PaintSet>

    /** The layers of a set, or none if it has none yet. Unlike [readLayers], this makes no layers and no textures. */
    suspend fun peekLayers(set: PaintSet): List<MaterialLayerItem>

    /** How a paint layer or a mask was painted, or null where that is not known. */
    suspend fun readSteps(set: PaintSet, layerId: Int, ofMask: Boolean): LayerSteps?

    /** How steep the bumps are that painted height makes in a set, [DEFAULT_HEIGHT_STRENGTH] while it has no layers. */
    suspend fun heightStrength(set: PaintSet): Float
    suspend fun lacksUvs(meshId: Long): Boolean
}

/** The undo history that the kernel keeps for each set of layers. */
internal interface PaintHistory {
    /** Where the layers of a set are in their undo history. 0 for a set without layers. */
    suspend fun paintPosition(set: PaintSet): Long

    /** Starts an edit, which is one step of the undo history up to [endPaintEdit]. With [create], the set gets layers if it has none. */
    suspend fun beginPaintEdit(set: PaintSet, create: Boolean)

    /** Ends an edit, and tells whether it left a step: when it changed the layers, or in any case with [always]. */
    suspend fun endPaintEdit(set: PaintSet, always: Boolean): Boolean
}

/** Changes to the layers of a set. */
internal interface PaintEdits {
    /** Makes an edit without blending the layers, for when many of them follow each other. Returns the layer that it made. */
    suspend fun applyEdit(set: PaintSet, edit: LayerEdit): Int?

    /** With [live], the result may be a small copy of the textures, which takes a fraction of the time. See [LayerEditResult.settled]. */
    suspend fun executeEdit(set: PaintSet, edit: LayerEdit, live: Boolean = false): LayerEditResult
}

/** What takes the layers of a mesh along to another surface. */
internal interface PaintMoves {
    /** Rebuilds a mesh as even quads, and moves the layers of its [sets] to the new UVs. */
    suspend fun remesh(meshId: Long, sets: List<PaintSet>, voxel: Float, smoothPasses: Int): PaintedRemesh

    /** Applies the modifier at [index], or all of them, to a mesh. A Voxel Remesh among them moves the layers of its [sets] to the new UVs. */
    suspend fun applyModifiers(meshId: Long, sets: List<PaintSet>, index: Int?): PaintedRemesh

    /** Gives [to] a copy of the layers of [from] instead of its own. Their meshes have the same UVs. False if [from] has none. */
    suspend fun copyLayers(from: PaintSet, to: PaintSet): Boolean

    /** Keeps existing paint stacks' UV gutters and seams aligned after a mesh's UVs change or undo/redo. */
    suspend fun syncMeshUvGutter(meshId: Long) = Unit
}

internal abstract class ScenePaintLayers(internal val doc: Ditto3dDocument) :
    PaintStrokes,
    PaintStackReader,
    PaintHistory,
    PaintEdits,
    PaintMoves,
    FillMapSource {
    internal val fillConfigs = mutableStateMapOf<Pair<PaintSet, Int>, FillLayerConfig>()

    /** [fillConfigs] as the undo history knows them, without the edits that still wait. */
    internal val fills = LiveValue(read = { fillConfigs.toMap() }, write = { fillConfigs.replaceAll(it) })
    internal val materials = SceneMaterials()

    /** What the sets of the looks that don't show came with, where they are not painted yet. */
    internal val restingTextures = HashMap<PaintSet, List<PbrTextureSet>>()

    /** The sets whose layers came from a project or another set, so that their undo history doesn't tell what was done to them. */
    internal val broughtWork = HashSet<PaintSet>()

    /** Whether somebody worked on the layers of a set, which otherwise only show what the mesh came with. */
    internal suspend fun holdsWork(set: PaintSet): Boolean = set in broughtWork || paintPosition(set) != 0L

    /** The highest id that a look got in this document. */
    internal var lastLook = 0
    internal val customChannels = mutableStateListOf<String>()
    internal val customBrushEnabled = mutableStateMapOf<String, Boolean>()
    internal val customBrushValues = mutableStateMapOf<String, Float>()

    /** Gives each UV tile of a texture another size. How many tiles there are stays as it is. */
    internal abstract suspend fun resizeStack(set: PaintSet, resolution: Int): Pair<Int, PbrTextureSet>

    /** Moves the vertices of a mesh by the height that is painted on it in [sets]. */
    internal abstract suspend fun displace(meshId: Long, sets: List<PaintSet>, strength: Float, midlevel: Float): Int
    internal abstract suspend fun setAlpha(set: PaintSet, width: Int, height: Int, values: FloatArray?, angle: Float)
    internal var customAlpha: DecodedBrushAlpha? = null
    internal val loadedAlphas = mutableStateListOf<DecodedBrushAlpha>()

    internal abstract suspend fun reprojectAfterUvChange(set: PaintSet): PbrTextureSet?

    internal abstract suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int = DEFAULT_3MF_MAX_COLORS,
        scaleToMm: Float = DEFAULT_3MF_SCALE_MM,
        maxSubdiv: Int = DEFAULT_3MF_MAX_SUBDIV,
        paintMode: Int = DEFAULT_3MF_PAINT_MODE,
    ): ByteArray

    /** Shows [textures] on a mesh, one for each of its materials or one for all of it. */
    internal abstract fun showTextures(meshId: Long, textures: List<PbrTextureSet>)

    /** Frees the textures of a set that goes out of sight. The next look at its layers makes them again. */
    internal abstract suspend fun dropTextures(set: PaintSet)

    override fun attachTextureAfterDrag(set: PaintSet, textures: PbrTextureSet, rendered: Boolean) = attachTexture(set, textures)

    /** How far the clone source is from the place being painted, held from the start of a stroke to its end. */
    internal var cloneOffset: Vec3 = Vec3.ZERO

    internal open suspend fun refreshCustomSoloTexture(set: PaintSet, channelName: String?) = Unit

    /** A fresh grayscale texture of one custom channel's composite, for the 2D view; null where the platform cannot pack it. */
    internal open suspend fun customChannelPreview(set: PaintSet, channelName: String): com.isycat.ditto3d.viewport.Texture2D? = null

    internal val stroke2d = Paint2dStrokeQueue(this)
    internal val fillDetail = FillDetail(this)
    internal val substances = SubstanceEdits(this)

    /** True from the start of a paint stroke to its end. */
    internal var strokeOpen = false

    /** The setting of a mask effect or filter that is being dragged. */
    internal var settingDrag: Any? = null

    /** Edits from controls that are being dragged. */
    internal val liveEdits = LiveEdits(this)
    internal val shownSteps = ShownSteps(this)
    internal val hiddenPaint = HiddenPaint(this)
    internal var syncLayersJob: kotlinx.coroutines.Job? = null

    internal companion object {
        const val MAT_MAP_SIZE = 256
        const val OPAQUE_ALPHA = 0xFF shl 24
        const val NEUTRAL_HEIGHT_ALPHA = 0x80 shl 24
        const val RGB_MASK = 0x00FF_FFFF
        const val DEFAULT_GREY_ARGB = 0xFFB8B8BF.toInt()
        const val DEFAULT_AORM_ARGB = 0x80FF7A00.toInt()
        const val FLAT_NORMAL_ARGB = 0xFF8080FF.toInt()
        const val IMPORTED_MATERIAL_LAYER_NAME = "Imported material"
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

        /** With several UV tiles, each has this size at most. All of them make one texture, and graphics cards end at 16384. */
        const val MAX_UDIM_TILE_RES = 4096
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
        data class Begin(val set: PaintSet) : Op
        data class Dabs(val set: PaintSet, val edits: List<LayerEdit.Dabs2d>) : Op
        data class End(val set: PaintSet, val label: String) : Op
        data class Cancel(val set: PaintSet, val label: String) : Op
    }

    private val ops = ArrayDeque<Op>()
    private var draining = false

    fun begin(set: PaintSet) {
        ops.addLast(Op.Begin(set))
        drain()
    }

    /** Dabs that wait for the kernel go to it together, each with the pen and brush that it was made with. */
    fun queueDabs(set: PaintSet, edits: List<LayerEdit.Dabs2d>) {
        if (edits.isEmpty()) return
        val last = ops.lastOrNull()
        if (last is Op.Dabs && last.set == set) {
            ops[ops.lastIndex] = Op.Dabs(set, edits.fold(last.edits, ::append))
        } else {
            ops.addLast(Op.Dabs(set, edits))
        }
        drain()
    }

    private fun append(edits: List<LayerEdit.Dabs2d>, next: LayerEdit.Dabs2d): List<LayerEdit.Dabs2d> {
        val last = edits.lastOrNull()
        if (last == null || last.copy(points = next.points) != next) return edits + next
        return edits.dropLast(1) + last.copy(points = last.points + next.points)
    }

    fun end(set: PaintSet, label: String) {
        ops.addLast(Op.End(set, label))
        drain()
    }

    /** Takes the stroke back, with the dabs of it that the kernel has not seen yet. */
    fun cancel(set: PaintSet, label: String) {
        ops.addLast(Op.Cancel(set, label))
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
                        is Op.Begin -> {
                            layers.doc.history.beginGesture(EditScope.paint(op.set)) { layers.endPaintStroke(op.set) }
                            layers.beginPaintStroke(op.set)
                        }
                        is Op.Dabs -> layers.attachTexture(op.set, layers.paint2dDabsFast(op.set, op.edits))
                        is Op.End -> finishStroke(op.set, op.label)
                        is Op.Cancel -> doc.history.endGesture(op.label, cancelled = true) {
                            layers.runEdit(op.set, LayerEdit.CancelStroke)
                        }
                    }
                }
            } finally {
                draining = false
            }
        }
    }

    private suspend fun finishStroke(set: PaintSet, label: String) {
        val doc = layers.doc
        var strokes: Int? = null
        doc.history.endGesture(label) {
            val (recorded, count) = layers.endPaintStroke(set)
            strokes = count
            if (recorded) doc.textureRevision++
        }
        strokes?.let { if (doc.paintStrokeCount != it) doc.paintStrokeCount = it }
        if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
    }
}

internal fun Ditto3dPaintController.fillConfigFor(layerId: Int): FillLayerConfig {
    val set = doc.activePaintSet ?: return FillLayerConfig()
    return fillConfigs[set to layerId] ?: FillLayerConfig()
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
        materialId = material.id,
        baseR = first?.baseR ?: ScenePaintLayers.DEFAULT_BASE_R,
        baseG = first?.baseG ?: ScenePaintLayers.DEFAULT_BASE_G,
        baseB = first?.baseB ?: ScenePaintLayers.DEFAULT_BASE_B,
        metallic = first?.metallic ?: 0f,
        roughness = first?.roughness ?: ScenePaintLayers.DEFAULT_ROUGH,
        height = first?.height ?: 0f,
        opacity = first?.opacity ?: 1f,
    ).withPresetChannels(visibleLayers, firstEmissive, allEnabled)
    doc.state = doc.state.copy(activeMaterial = material.link(), paintBrush = updated)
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
    val set = doc.activePaintSet ?: return
    val res = tileResolution.coerceIn(ScenePaintLayers.MIN_TILE_RES, largestTileIn(set))
    doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = res))
    doc.history.edit(Ditto3dStrings.paintResolution(), EditScope.paint(set)) {
        val (replayed, tex) = resizeStack(set, res)
        attachTexture(set, tex)
        fillDetail.refresh()
        val size = tex.baseColor?.let { it.height / tex.udimRows.coerceAtLeast(1) } ?: res
        doc.announce(Ditto3dStrings.paintReprojected(count = replayed, size = size))
    }
}

internal fun ScenePaintLayers.applyCrackFreeDisplacement() {
    val meshId = doc.state.activeObjectId ?: return
    val strength = doc.state.paintBrush.displacementStrength
    doc.editGeometry(meshId, Ditto3dStrings.paintHeightDisplacement()) { displace(meshId, setsForExport(meshId), strength, midlevel = .5f) }
}

internal data class BakePartTarget(
    val meshId: Long,
    val highPolyMeshIds: List<Long>,
    val occluderMeshIds: List<Long> = emptyList(),
    val cageMeshId: Long = 0L,
)

internal data class BakeMapsRequest(
    val highPolyMeshId: Long = 0L,
    val resolution: Int? = null,
    val cageExtrusion: Float = BakeHighPolyParams.AUTOMATIC_CAGE,
    val aoRays: Int = BakeHighPolyParams.DEFAULT_AO_RAYS,
    val seamDilationPx: Int = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
    val mapMask: Int = BakeMapFlags.ALL,
    val highPolyMeshIds: List<Long> = emptyList(),
    val occluderMeshIds: List<Long> = emptyList(),
    val matchMode: BakeMatchMode = BakeMatchMode.ALL,
    val aoOcclusion: BakeAoOcclusion = BakeAoOcclusion.ALWAYS,
    val cageMeshId: Long = 0L,
    val partTargets: List<BakePartTarget> = emptyList(),
)

internal fun Ditto3dStudioActions.bakeMaterialMaps(req: BakeMapsRequest = BakeMapsRequest()) {
    val activeSet = doc.activePaintSet
    val targets = if (req.partTargets.isNotEmpty()) {
        req.partTargets.map { target -> doc.paintSet(target.meshId) to target }
    } else if (activeSet != null) {
        val single = BakePartTarget(
            meshId = activeSet.mesh,
            highPolyMeshIds = req.highPolyMeshIds.ifEmpty { listOfNotNull(req.highPolyMeshId.takeIf { it != 0L }) },
            occluderMeshIds = req.occluderMeshIds,
            cageMeshId = req.cageMeshId,
        )
        listOf(activeSet to single)
    } else {
        return
    }
    val sets = targets.map { it.first }
    doc.history.edit(Ditto3dStrings.paintBaked(), EditScope(painted = sets)) {
        val targetRes = req.resolution?.coerceIn(ScenePaintLayers.MIN_TILE_RES, sets.minOf { doc.paint.largestTileIn(it) })
        val resize = targetRes != null && targetRes != doc.state.paintBrush.textureResolution
        if (resize) {
            doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(textureResolution = targetRes))
        }
        for ((set, part) in targets) {
            if (resize) {
                doc.paint.resizeStack(set, targetRes)
            }
            val result = doc.paint.executeEdit(
                set,
                LayerEdit.Bake(
                    force = true,
                    highPolyMeshId = part.highPolyMeshIds.firstOrNull() ?: 0L,
                    cageExtrusion = req.cageExtrusion,
                    aoRays = req.aoRays,
                    seamDilationPx = req.seamDilationPx,
                    mapMask = req.mapMask,
                    highPolyMeshIds = part.highPolyMeshIds,
                    occluderMeshIds = part.occluderMeshIds,
                    matchMode = req.matchMode,
                    aoOcclusion = req.aoOcclusion,
                    cageMeshId = part.cageMeshId,
                ),
            )
            doc.paint.attachTexture(set, result.textures)
            doc.paint.refreshMeshDrivenFills(set)
        }
        if (resize) doc.paint.fillDetail.refresh()
        doc.announce(Ditto3dStrings.paintBaked())
    }
}

internal fun ScenePaintLayers.paintTileShape(detectedColumns: Int): PaintTileShape {
    val columns = detectedColumns.coerceIn(1, doc.state.uvPrefs.udimTiles.coerceAtLeast(1))
    return PaintTileShape(tileSizeFor(doc.state.paintBrush.textureResolution, columns), columns)
}

private fun ScenePaintLayers.largestTileIn(set: PaintSet): Int = largestTileOf(texturesOf(set)?.let { it.udimCols * it.udimRows } ?: 1)

/** The size of each of [tiles] UV tiles when [resolution] is asked for. Many tiles have to be small to fit in memory. */
internal fun tileSizeFor(resolution: Int, tiles: Int): Int {
    val largest = if (tiles > ScenePaintLayers.LARGE_UDIM_THRESHOLD) ScenePaintLayers.LARGE_UDIM_TILE_RES else largestTileOf(tiles)
    return resolution.coerceIn(ScenePaintLayers.MIN_TILE_RES, largest)
}

/** Gives a set its first layers now, so that they are no part of the step that follows. */
internal inline fun ScenePaintLayers.initializePaintLayers(set: PaintSet, addFill: (FillLayerConfig) -> Int, addPaint: () -> Int): Int {
    val fill = FillLayerConfig(
        baseR = ScenePaintLayers.DEFAULT_BASE_R,
        baseG = ScenePaintLayers.DEFAULT_BASE_G,
        baseB = ScenePaintLayers.DEFAULT_BASE_B,
        metallic = 0f,
        roughness = ScenePaintLayers.DEFAULT_ROUGH,
    )
    val fillId = addFill(fill)
    fills.change { it + ((set to fillId) to fill) }
    val paintId = addPaint()
    if (doc.activePaintSet == set) doc.activePaintLayerId = paintId
    return paintId
}
