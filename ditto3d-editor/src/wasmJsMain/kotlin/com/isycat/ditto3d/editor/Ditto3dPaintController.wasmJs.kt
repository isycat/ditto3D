@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.LayerFilterBytes
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.ThreeMfOptions
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.strokes.LayerStepBytes
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import com.isycat.ditto3d.core.toJsFloats
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.RemeshOutcome
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.paintTexture
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.MaterialWorker
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

internal actual class Ditto3dPaintController actual constructor(doc: Ditto3dDocument) : ScenePaintLayers(doc) {
    private var evaluator: MaterialWorker? = null
    private var materialCache: Pair<DittoMatData, JsArray<JsAny?>>? = null
    internal var sentStampPreset: Pair<PaintSet, DittoMatData>? = null
    private val brushExtras = WorkerBrushExtras(this)
    private var pendingDragTexture: Pair<PaintSet, PbrTextureSet>? = null
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null
    internal val ready = mutableSetOf<PaintSet>()
    internal val changes = Mutex()

    internal suspend fun ensureStack(set: PaintSet) {
        if (set in ready) return
        val actor = doc.actor
        val columns = asInt(actor.paintCommand(set, "prepare", SMART_ANGLE_RAD, SMART_MARGIN))
        val shape = paintTileShape(columns)
        val imported = texturesOf(set)?.let(::importedFillMaps)
        actor.paintCommand(
            set,
            "create",
            shape.tileSizeFor(imported),
            shape.columns,
            doc.state.paintBrush.seamBlendPx,
            set.slotCode,
        )
        try {
            var importedLayer = 0
            initializePaintLayers(
                set,
                { fill ->
                    val ht = (fill.height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
                    val layer =
                        actor.paintCommand(set, "fill", fill.baseR, fill.baseG, fill.baseB, 1, fill.metallic, fill.roughness, ht)
                    val id = asInt(layer)
                    imported?.let { showImportedMaps(set, id, it) }
                    importedLayer = id
                    id
                },
                {
                    val paintLayer = asInt(actor.paintCommand(set, "paint"))
                    if (imported == null) actor.paintCommand(set, "bakeColors", paintLayer)
                    paintLayer
                },
            )
            if (imported?.normalArgb != null) showImportedNormals(set, importedLayer, imported)
            ready.add(set)
            if (sentStampPreset?.first == set) sentStampPreset = null
            brushExtras.forget(set)
        } finally {
            if (set !in ready) actor.paintCommand(set, "release")
        }
    }

    override suspend fun hasLayers(set: PaintSet): Boolean = changes.withLock { set in ready }
    override suspend fun paintedSets(): Set<PaintSet> = changes.withLock { ready.toSet() }

    override suspend fun peekLayers(set: PaintSet): List<MaterialLayerItem> = changes.withLock {
        if (set in ready) layerItems(asLayers(doc.actor.paintCommand(set, "layers"))) else emptyList()
    }

    override suspend fun readSteps(set: PaintSet, layerId: Int, ofMask: Boolean): LayerSteps? = changes.withLock {
        val bytes = if (set in ready) readLayerSteps(doc.actor, set, layerId, ofMask) else ByteArray(0)
        if (bytes.isEmpty()) null else LayerStepBytes.decode(bytes)
    }

    override suspend fun heightStrength(set: PaintSet): Float = changes.withLock {
        if (set in ready) readHeightStrength(set) else DEFAULT_HEIGHT_STRENGTH
    }

    private suspend fun readHeightStrength(set: PaintSet): Float = asFloat(doc.actor.paintCommand(set, "heightStrength"))

    override suspend fun lacksUvs(meshId: Long): Boolean = asInt(doc.actor.paintCommand(PaintSet(meshId), "hasUvs")) == 0

    override suspend fun raycast(set: PaintSet, ray: RayQuery): RayHit? = changes.withLock { doc.actor.raycastPaint(set, ray) }
    override suspend fun pickSlot(meshId: Long, ray: RayQuery, chosen: Int): Int? = doc.actor.pickPaintSlot(meshId, ray, chosen)

    override suspend fun readStack(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet> = changes.withLock {
        ensureStack(set)
        snapshot(set)
    }

    override suspend fun syncMeshUvGutter(meshId: Long) {
        val sets = changes.withLock { ready.filter { it.mesh == meshId } }
        for (set in sets) {
            if (picturesOf(set) != null) continue
            val textures = changes.withLock {
                if (set !in ready) return@withLock null
                if (asInt(doc.actor.paintCommand(set, "syncUvGutter")) == 0) return@withLock null
                snapshot(set).second
            }
            if (textures != null) attachTexture(set, textures)
        }
    }

    override suspend fun resizeStack(set: PaintSet, resolution: Int): Pair<Int, PbrTextureSet> = changes.withLock {
        ensureStack(set)
        if (sentStampPreset?.first == set) sentStampPreset = null
        val tiles = asInt(doc.actor.paintCommand(set, "tiles"))
        val count = asInt(doc.actor.paintCommand(set, "resize", tileSizeFor(resolution, tiles)))
        count to snapshot(set).second
    }

    override suspend fun displace(meshId: Long, sets: List<PaintSet>, strength: Float, midlevel: Float): Int = changes.withLock {
        doc.actor.displace(meshId, sets.map { it.key }, strength, midlevel)
    }

    override suspend fun setAlpha(set: PaintSet, width: Int, height: Int, values: FloatArray?, angle: Float) {
        changes.withLock {
            ensureStack(set)
            val payload = values?.let { JsArray<JsAny?>().also { maps -> maps[0] = it.toJsFloats() } }
            doc.actor.paintCommand(set, "alpha", width, height, angle, maps = payload)
        }
    }

    override suspend fun paintPosition(set: PaintSet): Long = changes.withLock {
        if (set in ready) asInt(doc.actor.paintCommand(set, "historyPosition")).toLong() else 0L
    }

    override suspend fun beginPaintEdit(set: PaintSet, create: Boolean) {
        changes.withLock {
            if (create) ensureStack(set)
            if (set in ready) doc.actor.paintCommand(set, "beginEdit")
        }
    }

    override suspend fun endPaintEdit(set: PaintSet, always: Boolean): Boolean = changes.withLock {
        set in ready && asInt(doc.actor.paintCommand(set, "endEdit", if (always) 1 else 0)) != 0
    }

    override suspend fun reprojectAfterUvChange(set: PaintSet): PbrTextureSet? = changes.withLock {
        if (set !in ready) return@withLock null
        if (sentStampPreset?.first == set) sentStampPreset = null
        val actor = doc.actor
        val shape = paintTileShape(asInt(actor.paintCommand(set, "columns")))
        actor.paintCommand(set, "reproject", shape.tileSize, shape.columns, 1)
        snapshot(set).second
    }

    override suspend fun remesh(meshId: Long, sets: List<PaintSet>, voxel: Float, smoothPasses: Int): PaintedRemesh = changes.withLock {
        remeshed(sets, doc.actor.remesh(meshId, sets.map { it.key }, voxel, smoothPasses))
    }

    override suspend fun applyModifiers(meshId: Long, sets: List<PaintSet>, index: Int?): PaintedRemesh = changes.withLock {
        remeshed(sets, doc.actor.applyModifiersWithPaint(meshId, sets.map { it.key }, index))
    }

    private suspend fun remeshed(sets: List<PaintSet>, report: RemeshReport): PaintedRemesh {
        if (report.outcome != RemeshOutcome.Done) return PaintedRemesh(report, emptyMap())
        val moved = sets.filter { it in ready }
        if (sentStampPreset?.first in moved) sentStampPreset = null
        return PaintedRemesh(report, moved.filter(doc::shows).associateWith { snapshot(it).second })
    }

    override suspend fun copyLayers(from: PaintSet, to: PaintSet): Boolean = changes.withLock {
        if (from !in ready) return@withLock false
        doc.actor.paintCommand(to, "copy", to.slotCode, maps = textArgument(from.key))
        ready.add(to)
        if (sentStampPreset?.first == to) sentStampPreset = null
        brushExtras.forget(to)
        true
    }

    override suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): ByteArray {
        val sets = setsForExport(meshId).map { it.key }
        return changes.withLock {
            doc.actor.exportPaintedThreeMf(meshId, sets, modelName, ThreeMfOptions(maxColors, scaleToMm, maxSubdiv, paintMode))
        }
    }

    private suspend fun target(set: PaintSet): Int {
        val mask = doc.state.paintBrush.tool == PaintToolKind.MaskPaint
        val id = asInt(doc.actor.paintCommand(set, "target", chosenLayer(set) ?: -1, if (mask) 1 else 0))
        if (doc.activePaintSet == set) doc.activePaintLayerId = id
        return id
    }

    override val maxFillMapEdge: Int = WEB_FILL_MAP_EDGE

    override suspend fun fillMapDetail(place: FillMapPlace): FillMapDetail? = changes.withLock {
        if (place.set !in ready) return@withLock null
        readFillDetail(doc.actor, place).takeIf { it.edge > 0 }
    }

    /** Uses a worker of its own, so that a brush material never waits behind it. */
    override suspend fun prepareFillMaps(target: FillMapTarget): PreparedFillMaps {
        val edge = target.edge
        val baked = changes.withLock {
            target.set?.takeIf { it in ready }?.let { bakedMaps(it, target.material, target.bakedEdge) }
        }
        val maps = when (target.material.substance) {
            null -> evaluateApart(target.material, edge, baked)
            else -> substanceStamps(target.material, edge)
        }
        return { place ->
            changes.withLock {
                if (place.set in ready) {
                    applyDetailMaps(doc.actor, place, copyStampMaps(maps), edge)
                    snapshot(place.set).second
                } else {
                    null
                }
            }
        }
    }

    private suspend fun evaluateApart(material: DittoMatData, edge: Int, baked: JsAny?): JsArray<JsAny?> {
        val worker = MaterialWorker()
        return try {
            worker.evaluate(material.toJson(), null, edge, baked).await<JsArray<JsAny?>>()
        } finally {
            worker.close()
        }
    }

    override suspend fun beginPaintStroke(set: PaintSet) {
        strokeOpen = true
        changes.withLock {
            ensureStack(set)
            val mask = if (doc.state.paintBrush.tool == PaintToolKind.MaskPaint) 1 else 0
            val layerId = asInt(doc.actor.paintCommand(set, "beginTarget", chosenLayer(set) ?: -1, mask))
            if (doc.activePaintSet == set) doc.activePaintLayerId = layerId
        }
    }

    override suspend fun endPaintStroke(set: PaintSet): Pair<Boolean, Int?> = changes.withLock {
        strokeOpen = false
        val pending = pendingDragTexture
        if (pending != null && pending.first == set) {
            doc.texturesWith(set, pending.second)?.let { doc.texturesByMesh += set.mesh to it }
            pendingDragTexture = null
        }
        last2dRevMark = null
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        if (set !in ready) return@withLock false to null
        val recorded = asInt(doc.actor.paintCommand(set, "end")) != 0
        recorded to asInt(doc.actor.paintCommand(set, "count"))
    }

    override suspend fun stepPaintDragAndRender(request: PaintDragStepRequest): PaintDragStepOutcome = changes.withLock {
        val set = request.set
        val brush = doc.state.paintBrush
        ensureStack(set)
        val isStampBrush = (brush.tool == PaintToolKind.Brush || brush.tool == PaintToolKind.Eraser) &&
            brush.emissionMode != BrushEmissionMode.Particle
        val stampMaps = if (isStampBrush) materialMapsIfChanged(set, brush.materialLink) else null
        brushExtras.send(set, brush)
        val args = dragStepArgs(request, brush, hasPreset = isStampBrush && brush.materialLink?.let(materials::find) != null)
        val maps = JsArray<JsAny?>().also { maps ->
            maps[0] = paintPathValues(request).toJsFloats()
            if (stampMaps != null) for (i in 0 until STAMP_MAPS) maps[i + 1] = stampMaps[i]
        }
        val step = asDragStepResult(checkNotNull(doc.actor.paintCommandRaw(set, "paintDragStep", args, maps)))
        val lastDab = vectorOf(step.lastDab)
        val textures = if (step.painted && brush.tool != PaintToolKind.Eyedropper) dragStepTextures(set, step) else null
        if (step.painted && brush.tool == PaintToolKind.Eyedropper) lastDab?.let { pickMaterial(set, it) }
        PaintDragStepOutcome(
            end = PaintPathEnd(request.samples.last().ray, vectorOf(step.hit), step.sinceDab, lastDab),
            hitNormal = vectorOf(step.normal),
            textures = textures,
            rendered = textures != null,
        )
    }

    private fun dragStepTextures(set: PaintSet, step: PaintDragStepResult): PbrTextureSet {
        if (doc.activePaintSet == set && doc.activePaintLayerId != step.layerId) doc.activePaintLayerId = step.layerId
        val textures = textureSetFromMaps(step.maps, step.width, step.height, step.columns, step.rows)
        doc.texturesWith(set, textures)?.let { doc.platform.sceneView.updateMaterialDirty(set.mesh, it) }
        return textures
    }

    override suspend fun paint2dDabsFast(set: PaintSet, edits: List<LayerEdit.Dabs2d>): PbrTextureSet = changes.withLock {
        ensureStack(set)
        for (edit in edits.dropLast(1)) paint2dDabs(set, "dabs2d", edit)
        val snap = asTextureStream(checkNotNull(paint2dDabs(set, "dabs2dAndStream", edits.last())))
        textureSetFromMaps(snap.maps, snap.width, snap.height, snap.columns, snap.rows)
    }

    private suspend fun paint2dDabs(set: PaintSet, command: String, edit: LayerEdit.Dabs2d): JsAny? = with(edit.brush) {
        val points = FloatArray(edit.points.size * 2)
        for (i in edit.points.indices) {
            val (u, v) = edit.points[i]
            points[i * 2] = u
            points[i * 2 + 1] = v
        }
        val args = listOf<Number>(
            edit.selected ?: -1,
            if (edit.mask) 1 else 0,
            emissiveR * edit.emissive,
            emissiveG * edit.emissive,
            emissiveB * edit.emissive,
            falloffHardness,
            channelMask,
            baseR,
            baseG,
            baseB,
            metallic,
            roughness,
            edit.height,
            edit.radius,
            edit.strength,
            edit.falloff.ordinal,
            if (edit.eraser) 1 else 0,
            if (edit.mask) 1 else 0,
            if (maskPaintWhite) 1 else 0,
        )
        doc.actor.paintCommandRaw(set, command, args, maps = JsArray<JsAny?>().also { it[0] = points.toJsFloats() })
    }

    private fun dragStepArgs(request: PaintDragStepRequest, brush: PaintBrushState, hasPreset: Boolean): List<Number> {
        val eye = doc.camera.facing()
        val emission = if (brush.paintEmissive) brush.emissiveStrength else 0f
        val spec = ribbonSpec(request.set, listOf(Vec3.ZERO), 0, -1, recordUndo = false)
        val sym = spec.sym
        val d = spec.baseDab
        val isParticle = brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle
        return buildList {
            addAll(listOf(dragToolCode(brush.tool), chosenLayer(request.set) ?: -1, if (isParticle) 1 else 0, request.start.ray.tMax))
            addAll(
                listOf(
                    brush.emissiveR * emission, brush.emissiveG * emission, brush.emissiveB * emission,
                    if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z, brush.falloffHardness,
                    sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis, brush.alignmentCode(materials),
                ),
            )
            addAll(listOf(d.channelMask, d.r, d.g, d.b, d.metallic, d.roughness, d.height, d.falloff.code, d.symmetryMask))
            appendToolExtras(this, brush, eye, hasPreset)
        }
    }

    private fun appendToolExtras(out: MutableList<Number>, brush: PaintBrushState, eye: Vec3, hasPreset: Boolean) {
        when (brush.tool) {
            PaintToolKind.Brush, PaintToolKind.Eraser -> out.addAll(
                listOf(
                    brush.scatter,
                    brush.sizeJitter,
                    brush.flowJitter,
                    brush.materialTiling,
                    if (hasPreset) MAT_MAP_SIZE else 0,
                    brush.particleKind.code,
                ) + tipTurns(brush),
            )
            PaintToolKind.MaskPaint -> out.addAll(
                listOf(if (brush.maskPaintWhite) 1 else 0, brush.scatter, brush.sizeJitter, brush.flowJitter) + tipTurns(brush),
            )
            PaintToolKind.Clone -> with(cloneOffset) { out.addAll(listOf(x, y, z)) }
            PaintToolKind.Stencil -> {
                val (right, up) = stencilCameraAxes(eye)
                val angleRad = (brush.angleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
                out.addAll(
                    listOf(
                        right.x, right.y, right.z, up.x, up.y, up.z,
                        brush.stencilScale, angleRad, brush.stencilPattern.code,
                    ),
                )
            }
            PaintToolKind.PolygonFill -> out.add(brush.polygonFillMode.code)
            PaintToolKind.Smudge, PaintToolKind.Eyedropper -> Unit
        }
    }

    private suspend fun materialMapsIfChanged(set: PaintSet, link: MaterialLink?): JsArray<JsAny?>? {
        val data = link?.let(materials::find)
        if (data == null) {
            if (sentStampPreset?.first == set) sentStampPreset = null
            return null
        }
        return if (sentStampPreset?.first == set && sentStampPreset?.second == data) {
            null
        } else {
            materialMaps(link)?.also { sentStampPreset = set to data }
        }
    }

    override suspend fun paintRibbon(set: PaintSet, points: List<Vec3>, triIndex: Int, recordUndo: Boolean, pen: PaintPen): PbrTextureSet =
        changes.withLock {
            ensureStack(set)
            if (points.isNotEmpty()) {
                if (doc.state.paintBrush.tool == PaintToolKind.Eyedropper) {
                    pickMaterial(set, points.last())
                } else {
                    val layerId = target(set)
                    dispatch(ribbonSpec(set, points, triIndex, layerId, recordUndo, pen))
                }
            }
            snapshot(set).second
        }

    private suspend fun pickMaterial(set: PaintSet, point: Vec3) {
        val sample = doc.actor.paintCommand(set, "sample", point.x, point.y, point.z)
        if (!hasSample(sample)) return
        val values = FloatArray(6) { sampleChannel(sample, it).coerceIn(0f, 1f) }
        doc.state = doc.state.copy(
            paintBrush = doc.state.paintBrush.copy(
                materialPresetName = null,
                materialId = null,
                baseR = values[0],
                baseG = values[1],
                baseB = values[2],
                metallic = values[3],
                roughness = values[4].coerceAtLeast(MIN_PICK_ROUGHNESS),
                height = (values[SAMPLE_HEIGHT_IDX] * HEIGHT_UNPACK_SCALE - 1f).coerceIn(-1f, 1f),
            ),
        )
        doc.announce(Ditto3dStrings.paintPickedMaterial())
    }

    private suspend fun dispatch(spec: PaintRibbonSpec) {
        val brush = doc.state.paintBrush
        val sym = spec.sym
        val actor = doc.actor
        val id = spec.set
        val eye = doc.camera.facing()
        val emission = if (brush.paintEmissive) brush.emissiveStrength else 0f
        actor.paintCommand(
            id, "brush", brush.emissiveR * emission, brush.emissiveG * emission, brush.emissiveB * emission,
            if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z, brush.falloffHardness,
            sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis, brush.alignmentCode(materials),
        )
        brushExtras.send(id, brush)
        val d = spec.baseDab
        val layer = d.layerId
        when (brush.tool) {
            PaintToolKind.MaskPaint -> layDabs(actor, spec, brush, hasTip = brushTip() != null) { laid ->
                actor.paintCommand(
                    id, "maskRibbon", layer, if (brush.maskPaintWhite && !spec.useEraser) 1 else 0,
                    laid.dab.radius, laid.dab.strength, d.falloff.code, sym.axisMask, maps = pointMaps(laid.points),
                )
            }
            PaintToolKind.PolygonFill -> actor.paintCommand(
                id, "polygon", layer, spec.triIndex, brush.polygonFillMode.code, 0,
                d.channelMask, d.r, d.g, d.b, d.a, d.metallic, d.roughness, d.height, 1,
            )
            PaintToolKind.Smudge -> actor.paintCommand(
                id,
                "smudge",
                layer,
                d.radius,
                d.strength,
                d.falloff.code,
                maps = pointMaps(spec.points),
            )
            PaintToolKind.Clone -> dispatchClone(spec)
            PaintToolKind.Stencil -> dispatchStencil(actor, spec, brush, eye)
            PaintToolKind.Brush, PaintToolKind.Eraser -> dispatchBrushOrEraser(spec, brush)
            PaintToolKind.Eyedropper -> pickMaterial(id, spec.points.last())
        }
    }

    private suspend fun dispatchClone(spec: PaintRibbonSpec) {
        val d = spec.baseDab
        doc.actor.paintCommand(
            spec.set, "clone", d.layerId, cloneOffset.x, cloneOffset.y, cloneOffset.z,
            d.radius, d.strength, d.falloff.code, spec.sym.axisMask, maps = pointMaps(spec.points),
        )
    }

    private suspend fun dispatchBrushOrEraser(spec: PaintRibbonSpec, brush: PaintBrushState) {
        val d = spec.baseDab
        val id = spec.set
        if (brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle) {
            for (pt in spec.points) {
                doc.actor.paintCommand(
                    id, "particle", d.layerId, pt.x, pt.y, pt.z, brush.particleKind.code, PARTICLES, PARTICLE_STEPS, 0, GRAVITY, 0,
                    d.r, d.g, d.b, 1, d.metallic, d.roughness, d.height, d.radius, d.strength, pt.particleSeed(),
                )
            }
            return
        }
        dispatchDabs(doc.actor, spec, brush, hasTip = brushTip() != null, materialMaps(brush.materialLink))
    }

    override suspend fun readLayers(set: PaintSet): List<MaterialLayerItem> = changes.withLock {
        ensureStack(set)
        layerItems(asLayers(doc.actor.paintCommand(set, "layers")))
    }

    private suspend fun snapshot(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet> {
        if (!doc.shows(set)) return layerItems(asLayers(doc.actor.paintCommand(set, "layers"))) to PbrTextureSet()
        return readSnapshot(asSnapshot(doc.actor.paintCommand(set, "snapshotRgba")))
    }

    private fun readSnapshot(snapshot: StackSnapshot): Pair<List<MaterialLayerItem>, PbrTextureSet> = layerItems(snapshot.layers) to
        textureSetFromMaps(snapshot.maps, snapshot.width, snapshot.height, snapshot.columns, snapshot.rows)

    /** Textures of a small copy that follows the edits, or null when the full ones are small enough. */
    private suspend fun livePreview(set: PaintSet): Pair<List<MaterialLayerItem>, PbrTextureSet>? {
        val small = asSnapshot(doc.actor.paintCommand(set, "liveRgba", LiveEdits.EDGE))
        return if (small.maps.length > 0) readSnapshot(small) else null
    }

    override suspend fun applyEdit(set: PaintSet, edit: LayerEdit): Int? = changes.withLock {
        ensureStack(set)
        changeStack(set, edit)
    }

    override suspend fun executeEdit(set: PaintSet, edit: LayerEdit, live: Boolean): LayerEditResult = changes.withLock {
        ensureStack(set)
        val id = changeStack(set, edit)
        val preview = if (live && doc.shows(set) && showsPlainTextures(set)) livePreview(set) else null
        val (layers, textures) = preview ?: snapshot(set)
        LayerEditResult(id, layers, textures, readHeightStrength(set), settled = preview == null)
    }

    private suspend fun changeStack(set: PaintSet, edit: LayerEdit): Int? {
        val actor = doc.actor
        when (edit) {
            is LayerEdit.Create -> return createLayer(set, edit)
            is LayerEdit.ChannelOverride -> actor.paintCommand(
                set,
                "override",
                edit.layerId,
                edit.channelId,
                if (edit.enabled) 1 else 0,
                edit.blendMode,
                edit.opacity,
            )
            is LayerEdit.MoveToGroup -> actor.paintCommand(set, "moveToGroup", edit.layerId, edit.groupId)
            is LayerEdit.Place -> actor.paintCommand(set, "place", edit.layerId, edit.targetId, if (edit.above) 1 else 0)
            is LayerEdit.AnchorMaskRef -> actor.paintCommand(
                set, "anchorRef", edit.layerId, edit.channelCode, 0f, 1f, if (edit.invert) 1 else 0, 0, 1f,
                maps = textArgument(edit.anchorName),
            )
            is LayerEdit.ColorFormat -> with(edit) {
                actor.paintCommand(set, "colorFormat", colorDepth, colorSpace, if (hdrUnclamped) 1 else 0)
            }
            is LayerEdit.ResizeUdim -> actor.paintCommand(set, "reproject", edit.tileResolution, edit.cols, edit.rows)
            is LayerEdit.SeamBlend -> actor.paintCommand(set, "seamBlend", edit.pixels)
            is LayerEdit.HeightStrength -> actor.paintCommand(set, "setHeightStrength", edit.strength)
            is LayerEdit.RefreshFillMaps -> refreshFillMaps(set, edit)
            is LayerEdit.ConfigureFill -> configureFillLayer(actor, set, edit) { link -> materialMaps(link, set) }
            is LayerEdit.ActiveFaceGroup -> actor.paintCommand(set, "activeFaceGroup", if (edit.id == null) 0 else 1, edit.id ?: 0)
            is LayerEdit.FaceGroupMask -> actor.paintCommand(set, "faceGroupMask", edit.layerId, edit.group, edit.featherPx)
            is LayerEdit.Dabs2d -> paintDabs2dLayer(actor, set, edit)
            is LayerEdit.Bake -> bakeHighPolyMaps(actor, set, edit)
            is LayerEdit.MaskEffects -> writeMaskEffects(actor, set, edit) { link -> materialMaps(link, set) }
            is LayerEdit.Filters -> writeFilters(actor, set, edit)
            is LayerEdit.Pixels -> showPixels(set, edit)
            is LayerEdit.Steps -> writeLayerSteps(actor, set, edit)
            is LayerEdit.FillPixels -> showFillPixels(set, edit.layerId, edit.maps)
            is LayerEdit.Name -> actor.paintCommand(
                set,
                if (edit.anchor) "anchor" else "name",
                edit.layerId,
                maps = textArgument(edit.text),
            )
            is LayerEdit.CustomChannel -> registerChannel(set, edit.name)
            is LayerEdit.Props -> with(edit.layer) {
                actor.paintCommand(set, "properties", id, if (visible) 1 else 0, opacity, blendMode, channelMask)
            }
            is LayerEdit.Remove -> actor.paintCommand(set, "remove", edit.layerId)
            is LayerEdit.Move -> actor.paintCommand(set, "move", edit.from, edit.to)
            is LayerEdit.FillMask -> actor.paintCommand(set, "fillMask", edit.layerId, if (edit.white) 1 else 0)
            is LayerEdit.InvertMask -> actor.paintCommand(set, "invertMask", edit.layerId)
            is LayerEdit.ClearMask -> actor.paintCommand(set, "clearMask", edit.layerId)
            is LayerEdit.Seek -> actor.paintCommand(set, "seekHistory", edit.position)
            LayerEdit.CancelStroke -> cancelStroke(set)
        }
        return null
    }

    private suspend fun cancelStroke(set: PaintSet) {
        strokeOpen = false
        pendingDragTexture = null
        doc.actor.paintCommand(set, "cancel")
    }

    private suspend fun refreshFillMaps(set: PaintSet, edit: LayerEdit.RefreshFillMaps) {
        edit.links.forEach { (id, link) -> materialMaps(link, set)?.let { applyMaterialMaps(doc.actor, set, id, it) } }
        if (edit.maskMaterials.isEmpty()) return
        layerItems(asLayers(doc.actor.paintCommand(set, "layers"))).forEachMaskMaterial { layer, effect, link ->
            if (link.id in edit.maskMaterials) {
                materialMaps(link, set)?.let { applyMaskMaterial(doc.actor, set, layer, effect, it) }
            }
        }
    }

    private suspend fun createLayer(set: PaintSet, edit: LayerEdit.Create): Int? {
        val actor = doc.actor
        return when (edit) {
            LayerEdit.Paint -> asInt(actor.paintCommand(set, "paint"))
            is LayerEdit.AddGroup -> asInt(
                actor.paintCommand(set, "addGroup", if (edit.passThrough) 1 else 0, maps = textArgument(edit.name)),
            ).takeIf { it > 0 }
            is LayerEdit.ImportMaterialX -> asInt(
                actor.paintCommand(set, "importMtlx", maps = textArgument(edit.xml)),
            ).takeIf { it > 0 }
            is LayerEdit.Fill -> addFillLayer(actor, set, edit.config) { link -> materialMaps(link, set) }
            is LayerEdit.Smart -> applySmart(set, edit) { changeStack(set, it) }
            is LayerEdit.Duplicate -> asInt(actor.paintCommand(set, "duplicate", edit.layerId)).takeIf { it > 0 }
        }
    }

    /** The baked maps that a material reads from a mesh, for the material worker. */
    private suspend fun bakedMaps(set: PaintSet, material: DittoMatData, edge: Int): JsAny? {
        val kinds = material.meshMapKinds
        if (kinds.isEmpty()) return null
        doc.actor.paintCommand(set, "ensureBaked")
        return doc.actor.paintCommandRaw(set, "bakedMaps", listOf(edge) + kinds)
    }

    /** The small maps of a material. With [set], it reads the baked maps of that mesh if it uses any. */
    private suspend fun materialMaps(link: MaterialLink?, set: PaintSet? = null): JsArray<JsAny?>? {
        val data = link?.let(materials::find) ?: return null
        if (data.substance != null) return substanceStamps(data, MAT_MAP_SIZE)
        val baked = set?.let { bakedMaps(it, data, MAT_MAP_SIZE) }
        val maps = materialCache?.takeIf { it.first == data && baked == null }?.second ?: run {
            val worker = evaluator ?: MaterialWorker().also { evaluator = it }
            worker.evaluate(data.toJson(), null, MAT_MAP_SIZE, baked).await<JsArray<JsAny?>>().also {
                if (baked == null) materialCache = data to it
            }
        }
        // The scene worker takes ownership of all transferred buffers. Retain the evaluated preset across stroke steps.
        return copyStampMaps(maps)
    }

    fun closeAll() {
        evaluator?.close()
        evaluator = null
        materialCache = null
        sentStampPreset = null
        brushExtras.clear()
        pendingDragTexture = null
        last2dRevMark = null
        ready.clear()
    }

    override suspend fun dropTextures(set: PaintSet) {
        doc.customSoloTextures -= set
        changes.withLock { if (set in ready) doc.actor.paintCommand(set, "dropTextures") }
    }

    override fun showTextures(meshId: Long, textures: List<PbrTextureSet>) {
        if (pendingDragTexture?.first?.mesh == meshId) pendingDragTexture = null
        doc.texturesByMesh = doc.texturesByMesh + (meshId to textures)
        doc.textureRevision++
        doc.requestFastRender()
    }

    override fun attachTextureAfterDrag(set: PaintSet, textures: PbrTextureSet, rendered: Boolean) {
        if (!rendered) {
            attachTexture(set, textures)
            return
        }
        pendingDragTexture = set to textures
        val needs2dRefresh = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2dRefresh) {
            val mark = last2dRevMark
            if (mark == null || mark.elapsedNow().inWholeMilliseconds >= TEXTURE_2D_DRAG_REFRESH_MS) {
                last2dRevMark = TimeSource.Monotonic.markNow()
                doc.texturesWith(set, textures)?.let { doc.texturesByMesh += set.mesh to it }
                doc.textureRevision++
            }
        }
    }
}

/** The path as `readPaintPath` in paint-path.mjs reads it: where the stroke has got to, then each place and its pen. */
private fun ScenePaintLayers.paintPathValues(request: PaintDragStepRequest): FloatArray {
    val start = request.start
    val hit = start.hit ?: Vec3.ZERO
    val lastDab = start.lastDab ?: Vec3.ZERO
    val samples = request.samples
    val out = FloatArray(PATH_HEADER_FLOATS + samples.size * PATH_SAMPLE_FLOATS)
    var at = 0
    with(start.ray) {
        out[at++] = ox
        out[at++] = oy
        out[at++] = oz
        out[at++] = dx
        out[at++] = dy
        out[at++] = dz
    }
    out[at++] = if (start.hit == null) 0f else 1f
    out[at++] = hit.x
    out[at++] = hit.y
    out[at++] = hit.z
    out[at++] = start.sinceDab
    out[at++] = lastDab.x
    out[at++] = lastDab.y
    out[at++] = lastDab.z
    val hitList = listOf(hit)
    for (sample in samples) {
        val dab = ribbonSpec(request.set, hitList, 0, -1, recordUndo = false, input = sample.pen).baseDab
        with(sample.ray) {
            out[at++] = ox
            out[at++] = oy
            out[at++] = oz
            out[at++] = dx
            out[at++] = dy
            out[at++] = dz
        }
        out[at++] = dab.radius
        out[at++] = dab.strength
        out[at++] = dab.a
        out[at++] = if (dab.eraser) 1f else 0f
        out[at++] = sample.spacing
    }
    return out
}

private const val PATH_HEADER_FLOATS = 14
private const val PATH_SAMPLE_FLOATS = 11

/** How the dabs of a stroke turn the tip, as the worker's drag steps take it. */
private fun tipTurns(brush: PaintBrushState): List<Number> =
    listOf(brush.angleRad, (brush.angleJitter * kotlin.math.PI / DEG_HALF_TURN).toFloat(), if (brush.followsPath) 1 else 0)

private suspend fun dispatchDabs(
    actor: WasmSceneActor,
    spec: PaintRibbonSpec,
    brush: PaintBrushState,
    hasTip: Boolean,
    maps: JsArray<JsAny?>?,
) {
    val id = spec.set
    val sym = spec.sym
    layDabs(actor, spec, brush, hasTip) { laid ->
        with(laid.dab) {
            actor.paintCommand(
                id, "ribbon", layerId, channelMask, r, g, b, a, metallic, roughness, height, radius,
                strength, falloff.code, symmetryMask, sym.origin.x, sym.origin.y, sym.origin.z,
                sym.effectiveRadialCount, sym.radialAxis, if (eraser) 1 else 0, brush.materialTiling,
                if (maps == null) 0 else ScenePaintLayers.MAT_MAP_SIZE,
                ScenePaintLayers.DEFAULT_GREY_ARGB, ScenePaintLayers.DEFAULT_AORM_ARGB, ScenePaintLayers.OPAQUE_ALPHA,
                maps = pointMaps(laid.points, maps),
            )
        }
    }
}

/** Has [lay] lay the dabs of [spec] with the tip turned as each wants it. */
private suspend fun layDabs(
    actor: WasmSceneActor,
    spec: PaintRibbonSpec,
    brush: PaintBrushState,
    hasTip: Boolean,
    lay: suspend (BrushDabs) -> Unit,
) {
    val dabs = brush.dabs(spec, hasTip)
    for (laid in dabs) {
        val at = laid.points.first()
        val turn = laid.turn
        val ahead = laid.ahead
        if (turn != null && ahead != null) {
            actor.paintCommand(spec.set, "turnTip", turn, at.x, at.y, at.z, ahead.x, ahead.y, ahead.z, spec.baseDab.radius)
        } else if (turn != null) {
            actor.paintCommand(spec.set, "turnTip", turn)
        }
        lay(laid)
    }
    if (dabs.any { it.turn != null }) actor.paintCommand(spec.set, "turnTip", brush.angleRad)
}

private suspend fun dispatchStencil(actor: WasmSceneActor, spec: PaintRibbonSpec, brush: PaintBrushState, eye: Vec3) {
    val d = spec.baseDab
    val (right, up) = stencilCameraAxes(eye)
    val angleRad = (brush.angleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
    actor.paintCommand(
        spec.set, "stencil", d.layerId, right.x, right.y, right.z, up.x, up.y, up.z,
        brush.stencilScale, angleRad, brush.stencilPattern.code, d.channelMask, d.r, d.g, d.b,
        d.metallic, d.roughness, d.height, d.radius, d.strength, d.falloff.code, spec.sym.axisMask,
        maps = pointMaps(spec.points),
    )
}

private suspend fun bakeHighPolyMaps(actor: WasmSceneActor, set: PaintSet, edit: LayerEdit.Bake) {
    val highIds = when {
        edit.highPolyMeshIds.isNotEmpty() -> edit.highPolyMeshIds
        edit.highPolyMeshId != 0L -> listOf(edit.highPolyMeshId)
        else -> emptyList()
    }
    val occIds = edit.occluderMeshIds
    val args = buildList<Number> {
        add(if (edit.force) 1 else 0)
        add(edit.highPolyMeshId.toDouble())
        add(edit.cageExtrusion)
        add(edit.aoRays)
        add(edit.seamDilationPx)
        add(edit.mapMask)
        add(edit.matchMode.code)
        add(edit.aoOcclusion.code)
        add(edit.cageMeshId.toDouble())
        add(highIds.size)
        add(occIds.size)
        highIds.forEach { add(it.toDouble()) }
        occIds.forEach { add(it.toDouble()) }
    }
    actor.paintCommandRaw(set, "bakeFromHighPoly", args)
}

private suspend fun configureFillLayer(
    actor: WasmSceneActor,
    set: PaintSet,
    edit: LayerEdit.ConfigureFill,
    resolveMaps: suspend (MaterialLink?) -> JsArray<JsAny?>?,
) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) actor.paintCommand(set, "ensureBaked")
        actor.paintCommand(
            set,
            "projection",
            edit.layerId,
            projection.code,
            tiling,
            offsetU,
            offsetV,
            edit.angleRad,
            triplanarHardness,
            tileEdgeBlend,
        )
        val link = materialLink
        val maps = if (edit.changeMaps) resolveMaps(link) else null
        if (edit.changeMaps && (link == null || maps != null)) applyMaterialMaps(actor, set, edit.layerId, maps)
        actor.paintCommand(
            set,
            "fillValues",
            edit.layerId,
            baseR,
            baseG,
            baseB,
            opacity,
            metallic,
            roughness,
            edit.normalizedHeight,
            edit.emissiveR,
            edit.emissiveG,
            edit.emissiveB,
        )
        customValues.forEach { (name, value) ->
            val v = value.coerceIn(0f, 1f)
            actor.paintCommand(set, "fillCustom", edit.layerId, v, v, v, 1f, maps = textArgument(name))
        }
    }
}

private fun layerItems(layers: JsArray<StackLayer>): List<MaterialLayerItem> = List(layers.length) { index ->
    val layer = checkNotNull(layers[index])
    MaterialLayerItem(
        id = layer.id,
        name = layer.name,
        kind = ScenePaintLayers.kindLabel(layer.kind),
        visible = layer.visible,
        opacity = layer.opacity,
        blendMode = layer.blend,
        channelMask = layer.channels,
        hasMask = layer.mask,
        depth = layer.depth,
        parentGroupId = layer.parentId,
        anchorName = layer.anchorName.takeIf { it.isNotEmpty() },
        maskEffects = MaskEffectBytes.decode(layer.maskEffects.toBytes()),
        filters = LayerFilterBytes.decode(layer.filters.toBytes()),
    )
}

private fun textureSetFromMaps(maps: JsArray<JsAny?>, width: Int, height: Int, columns: Int, rows: Int): PbrTextureSet {
    fun texture(slot: Int): Texture2D = paintTexture(width, height, checkNotNull(maps[slot]))
    val openPbr = if (maps.length > OPENPBR_SLOT) {
        maps[OPENPBR_SLOT]?.let { paintTexture(width, height, it) }
    } else {
        null
    }
    return PbrTextureSet(
        baseColor = texture(0),
        aorm = texture(1),
        normal = texture(2),
        emissive = texture(EMISSIVE_SLOT),
        openPbr = openPbr,
        udimCols = columns,
        udimRows = rows,
        hasGlowStrength = true,
    )
}

private suspend fun readFillDetail(actor: WasmSceneActor, place: FillMapPlace): FillMapDetail {
    val effect = place.maskEffect
    val detail = asNumbers(
        if (effect == null) {
            actor.paintCommand(place.set, "fillDetail", place.layerId)
        } else {
            actor.paintCommand(place.set, "maskDetail", place.layerId, effect)
        },
    )
    return FillMapDetail(checkNotNull(detail[0]).toInt(), checkNotNull(detail[1]).toInt())
}

private suspend fun applyDetailMaps(actor: WasmSceneActor, place: FillMapPlace, maps: JsArray<JsAny?>, edge: Int) {
    val effect = place.maskEffect
    if (effect == null) {
        applyMaterialMaps(actor, place.set, place.layerId, maps, edge)
    } else {
        applyMaskMaterial(actor, place.set, place.layerId, effect, maps, edge)
    }
}

private suspend fun writeFilters(actor: WasmSceneActor, set: PaintSet, edit: LayerEdit.Filters) {
    val filters = JsArray<JsAny?>().also { it[0] = LayerFilterBytes.encode(edit.filters).toJsBytes() }
    actor.paintCommand(set, "setFilters", edit.layerId, edit.filters.size, maps = filters)
}

private suspend fun writeMaskEffects(
    actor: WasmSceneActor,
    set: PaintSet,
    edit: LayerEdit.MaskEffects,
    resolveMaps: suspend (MaterialLink) -> JsArray<JsAny?>?,
) {
    if (edit.usesBakedMaps) actor.paintCommand(set, "ensureBaked")
    val effects = JsArray<JsAny?>().also { it[0] = MaskEffectBytes.encode(edit.effects).toJsBytes() }
    actor.paintCommand(set, "setMaskEffects", edit.layerId, edit.effects.size, maps = effects)
    val layer = edit.layerId
    edit.giveMissingMaps(
        edge = { checkNotNull(asNumbers(actor.paintCommand(set, "maskDetail", layer, it))[0]).toInt() },
        setMaterial = { effect, link -> resolveMaps(link)?.let { applyMaskMaterial(actor, set, layer, effect, it) } },
        setPicture = { effect, pixels ->
            actor.paintCommand(set, "maskPicture", layer, effect, pixels.width, pixels.height, maps = pixels.toJsMaps())
        },
    )
}

/** Gives the material that a mask reads its square maps. */
private suspend fun applyMaskMaterial(
    actor: WasmSceneActor,
    set: PaintSet,
    layerId: Int,
    effect: Int,
    maps: JsArray<JsAny?>,
    size: Int = ScenePaintLayers.MAT_MAP_SIZE,
) {
    actor.paintCommand(
        set,
        "maskMaps",
        layerId,
        effect,
        size,
        ScenePaintLayers.DEFAULT_GREY_ARGB,
        ScenePaintLayers.DEFAULT_AORM_ARGB,
        ScenePaintLayers.OPAQUE_ALPHA,
        maps = maps,
    )
}

private suspend fun paintDabs2dLayer(actor: WasmSceneActor, set: PaintSet, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layer = edit.selected ?: -1
        val points = FloatArray(edit.points.size * 2) { i -> if (i % 2 == 0) edit.points[i / 2].first else edit.points[i / 2].second }
        actor.paintCommand(
            set, "dabs2d", layer, if (edit.mask) 1 else 0, emissiveR * edit.emissive,
            emissiveG * edit.emissive, emissiveB * edit.emissive, falloffHardness, channelMask, baseR, baseG, baseB, metallic, roughness,
            edit.height, edit.radius, edit.strength, edit.falloff.ordinal, if (edit.eraser) 1 else 0,
            if (edit.mask) 1 else 0, if (maskPaintWhite) 1 else 0, maps = JsArray<JsAny?>().also { it[0] = points.toJsFloats() },
        )
    }
}

private suspend fun addFillLayer(
    actor: WasmSceneActor,
    set: PaintSet,
    fill: FillLayerConfig,
    resolveMaps: suspend (MaterialLink?) -> JsArray<JsAny?>?,
): Int {
    val ht = (fill.height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
    val id = asInt(actor.paintCommand(set, "fill", fill.baseR, fill.baseG, fill.baseB, 1, fill.metallic, fill.roughness, ht))
    fill.materialLink?.let { resolveMaps(it) }?.let { applyMaterialMaps(actor, set, id, it) }
    fill.customValues.forEach { (name, value) ->
        val v = value.coerceIn(0f, 1f)
        actor.paintCommand(set, "fillCustom", id, v, v, v, 1f, maps = textArgument(name))
    }
    return id
}

private suspend fun applyMaterialMaps(
    actor: WasmSceneActor,
    set: PaintSet,
    layerId: Int,
    maps: JsArray<JsAny?>?,
    size: Int = ScenePaintLayers.MAT_MAP_SIZE,
) {
    if (maps == null) {
        actor.paintCommand(set, "clearMaps", layerId)
    } else {
        actor.paintCommand(
            set,
            "fillMaps",
            layerId,
            size,
            ScenePaintLayers.DEFAULT_GREY_ARGB,
            ScenePaintLayers.DEFAULT_AORM_ARGB,
            ScenePaintLayers.OPAQUE_ALPHA,
            maps = maps,
        )
    }
}

private fun dragToolCode(tool: PaintToolKind): Int = when (tool) {
    PaintToolKind.Brush, PaintToolKind.Eraser -> TOOL_BRUSH
    PaintToolKind.MaskPaint -> TOOL_MASK
    PaintToolKind.Smudge -> TOOL_SMUDGE
    PaintToolKind.Clone -> TOOL_CLONE
    PaintToolKind.Stencil -> TOOL_STENCIL
    PaintToolKind.PolygonFill -> TOOL_POLYGON
    PaintToolKind.Eyedropper -> TOOL_PICK
}

/** Materials are evaluated on one core here, so more detail than this would take too long to appear. */
private const val WEB_FILL_MAP_EDGE = 1024

private const val TOOL_BRUSH = 0
private const val TOOL_MASK = 1
private const val TOOL_SMUDGE = 2
private const val TOOL_CLONE = 3
private const val TOOL_STENCIL = 4
private const val TOOL_POLYGON = 5
private const val TOOL_PICK = 6
private const val STAMP_MAPS = 3
private const val TEXTURE_2D_DRAG_REFRESH_MS = 150L

private const val MIN_PICK_ROUGHNESS = 0.02f
private const val HALF_HEIGHT = 0.5f
private const val HEIGHT_UNPACK_SCALE = 2f
private const val SAMPLE_HEIGHT_IDX = 5
private const val PARTICLES = 12
private const val PARTICLE_STEPS = 14
private const val GRAVITY = -0.35f
private const val EMISSIVE_SLOT = 3
private const val OPENPBR_SLOT = 4
private const val XYZ_COMPONENTS = 3
private const val DEG_HALF_TURN = 180.0

private external interface TextureStreamResult : JsAny {
    val maps: JsArray<JsAny?>
    val width: Int
    val height: Int
    val columns: Int
    val rows: Int
}

private external interface StackSnapshot : TextureStreamResult {
    val layers: JsArray<StackLayer>
}

private external interface PaintDragStepResult : TextureStreamResult {
    /** Empty where the pointer is off the mesh, as [normal] is. */
    val hit: JsArray<JsNumber>
    val normal: JsArray<JsNumber>
    val sinceDab: Float
    val lastDab: JsArray<JsNumber>

    /** Whether any dab was laid. The textures are absent if not. */
    val painted: Boolean
    val layerId: Int
}

private external interface StackLayer : JsAny {
    val id: Int
    val name: String
    val kind: Int
    val visible: Boolean
    val opacity: Float
    val blend: Int
    val channels: Int
    val mask: Boolean
    val depth: Int
    val parentId: Int
    val anchorName: String
    val maskEffects: JsAny
    val filters: JsAny
}

@JsFun("(maps) => maps.slice(0, 3).map(map => map && map.slice())")
private external fun copyStampMaps(maps: JsArray<JsAny?>): JsArray<JsAny?>

@JsFun("(value) => value")
internal external fun asInt(value: JsAny): Int

@JsFun("(value) => value")
private external fun asFloat(value: JsAny): Float

@JsFun("(value) => value")
internal external fun asNumbers(value: JsAny): JsArray<JsNumber>

@JsFun("(value) => value")
private external fun asSnapshot(value: JsAny): StackSnapshot

@JsFun("(value) => value")
private external fun asTextureStream(value: JsAny): TextureStreamResult

@JsFun("(value) => value")
private external fun asDragStepResult(value: JsAny): PaintDragStepResult

@JsFun("(value) => value")
private external fun asLayers(value: JsAny): JsArray<StackLayer>

private fun vectorOf(values: JsArray<JsNumber>): Vec3? {
    if (values.length == 0) return null
    fun at(i: Int) = checkNotNull(values[i]).toDouble().toFloat()
    return Vec3(at(0), at(1), at(2))
}

internal fun textArgument(text: String): JsArray<JsAny?> = JsArray<JsAny?>().also { it[0] = text.encodeToByteArray().toJsBytes() }

@JsFun("(sample) => sample.length === 6")
private external fun hasSample(sample: JsAny): Boolean

@JsFun("(sample, i) => sample[i]")
private external fun sampleChannel(sample: JsAny, i: Int): Float

private fun pointMaps(points: List<Vec3>, material: JsArray<JsAny?>? = null): JsArray<JsAny?> {
    val xyz = FloatArray(points.size * XYZ_COMPONENTS)
    points.forEachIndexed { index, point ->
        xyz[index * XYZ_COMPONENTS] = point.x
        xyz[index * XYZ_COMPONENTS + 1] = point.y
        xyz[index * XYZ_COMPONENTS + 2] = point.z
    }
    return JsArray<JsAny?>().also { maps ->
        maps[0] = xyz.toJsFloats()
        if (material != null) for (i in 0 until 3) maps[i + 1] = material[i]
    }
}
