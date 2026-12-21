@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.paintCommandRaw
import com.isycat.ditto3d.core.toJsBytes
import com.isycat.ditto3d.core.toJsFloats
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.paintTexture
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MaterialWorker
import kotlinx.coroutines.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

internal actual class Ditto3dPaintController actual constructor(doc: Ditto3dDocument) : ScenePaintLayers(doc) {
    private var evaluator: MaterialWorker? = null
    private var materialCache: Pair<DittoMatData, JsArray<JsAny?>>? = null
    internal var sentStampPreset: Pair<Long, DittoMatData>? = null
    private var pendingDragTexture: Pair<Long, PbrTextureSet>? = null
    private var last2dRevMark: TimeSource.Monotonic.ValueTimeMark? = null
    internal val ready = mutableSetOf<Long>()
    internal val changes = Mutex()

    internal suspend fun ensureStack(meshId: Long) {
        if (meshId in ready) return
        val actor = doc.actor
        val columns = asInt(actor.paintCommand(meshId, "prepare", SMART_ANGLE_RAD, SMART_MARGIN))
        val shape = paintTileShape(columns)
        actor.paintCommand(meshId, "create", shape.tileSize, shape.columns, doc.state.paintBrush.seamBlendPx)
        try {
            initializePaintLayers(
                meshId,
                { fill ->
                    val ht = (fill.height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
                    asInt(actor.paintCommand(meshId, "fill", fill.baseR, fill.baseG, fill.baseB, 1, fill.metallic, fill.roughness, ht))
                },
                {
                    val paintLayer = asInt(actor.paintCommand(meshId, "paint"))
                    actor.paintCommand(meshId, "bakeColors", paintLayer)
                    paintLayer
                },
            )
            ready.add(meshId)
            if (sentStampPreset?.first == meshId) sentStampPreset = null
        } finally {
            if (meshId !in ready) actor.paintCommand(meshId, "release")
        }
    }

    override suspend fun readStack(meshId: Long): Pair<List<MaterialLayerItem>, PbrTextureSet> = changes.withLock {
        ensureStack(meshId)
        snapshot(meshId)
    }

    override suspend fun resizeStack(meshId: Long, resolution: Int): Pair<Int, PbrTextureSet> = changes.withLock {
        ensureStack(meshId)
        if (sentStampPreset?.first == meshId) sentStampPreset = null
        val count = asInt(doc.actor.paintCommand(meshId, "resize", resolution))
        count to snapshot(meshId).second
    }

    override suspend fun displace(meshId: Long, strength: Float, midlevel: Float): Int = changes.withLock {
        ensureStack(meshId)
        asInt(doc.actor.paintCommand(meshId, "displace", strength, midlevel))
    }

    override suspend fun setAlpha(meshId: Long, width: Int, height: Int, values: FloatArray?, angle: Float) {
        changes.withLock {
            ensureStack(meshId)
            val payload = values?.let { JsArray<JsAny?>().also { maps -> maps[0] = it.toJsFloats() } }
            doc.actor.paintCommand(meshId, "alpha", width, height, angle, maps = payload)
        }
    }

    override suspend fun reprojectAfterUvChange(meshId: Long, saveUndo: Boolean): PbrTextureSet? = changes.withLock {
        if (meshId !in ready) return@withLock null
        if (sentStampPreset?.first == meshId) sentStampPreset = null
        val actor = doc.actor
        val shape = paintTileShape(asInt(actor.paintCommand(meshId, "columns")))
        if (saveUndo) actor.paintCommand(meshId, "saveUndo")
        actor.paintCommand(meshId, "reproject", shape.tileSize, shape.columns, 1)
        snapshot(meshId).second
    }

    override suspend fun exportPaintedThreeMf(
        meshId: Long,
        modelName: String,
        maxColors: Int,
        scaleToMm: Float,
        maxSubdiv: Int,
        paintMode: Int,
    ): ByteArray = changes.withLock {
        doc.actor.exportPaintedThreeMf(meshId, modelName, maxColors, scaleToMm, maxSubdiv)
    }

    private suspend fun target(meshId: Long): Int {
        val mask = doc.state.paintBrush.tool == PaintToolKind.MaskPaint
        val id = asInt(doc.actor.paintCommand(meshId, "target", doc.activePaintLayerId ?: -1, if (mask) 1 else 0))
        if (doc.state.activeObjectId == meshId) doc.activePaintLayerId = id
        return id
    }

    override suspend fun beginPaintStroke(meshId: Long) {
        changes.withLock {
            ensureStack(meshId)
            val mask = if (doc.state.paintBrush.tool == PaintToolKind.MaskPaint) 1 else 0
            val layerId = asInt(doc.actor.paintCommand(meshId, "beginTarget", doc.activePaintLayerId ?: -1, mask))
            if (doc.state.activeObjectId == meshId) doc.activePaintLayerId = layerId
        }
    }

    override suspend fun endPaintStroke(meshId: Long): Pair<Boolean, Int?> = changes.withLock {
        val pending = pendingDragTexture
        if (pending != null && pending.first == meshId) {
            doc.texturesByMesh = doc.texturesByMesh + (meshId to listOf(pending.second))
            pendingDragTexture = null
        }
        last2dRevMark = null
        val needs2d = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2d) doc.textureRevision++
        if (meshId !in ready) return@withLock false to null
        val recorded = asInt(doc.actor.paintCommand(meshId, "end")) != 0
        recorded to asInt(doc.actor.paintCommand(meshId, "count"))
    }

    override suspend fun stepPaintDragAndRender(
        request: PaintDragStepRequest,
        buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
    ): PaintDragStepOutcome? {
        val brush = doc.state.paintBrush
        if (brush.tool == PaintToolKind.Eyedropper) return defaultStepPaintDragAndRender(request, buildPoints)
        return changes.withLock {
            ensureStack(request.meshId)
            val spec = ribbonSpec(
                meshId = request.meshId,
                points = listOf(request.prevDab),
                triIndex = 0,
                layerId = doc.activePaintLayerId ?: -1,
                recordUndo = false,
                input = PaintPen(request.pressure, request.isStylus, request.isEraser),
            )
            val isStampBrush = (brush.tool == PaintToolKind.Brush || brush.tool == PaintToolKind.Eraser) &&
                brush.emissionMode != BrushEmissionMode.Particle
            val stampMaps = if (isStampBrush) materialMapsIfChanged(request.meshId, brush.materialPresetName) else null
            val hasPreset = isStampBrush && brush.materialPresetName != null
            val args = buildDragStepArgs(request, spec, brush, hasPreset)
            val raw = doc.actor.paintCommandRaw(request.meshId, "paintDragStep", args, stampMaps)
                ?: return@withLock null
            val res = asDragStepResult(raw)
            if (doc.state.activeObjectId == request.meshId && doc.activePaintLayerId != res.layerId) {
                doc.activePaintLayerId = res.layerId
            }
            val textures = textureSetFromMaps(res.maps, res.width, res.height, res.columns, res.rows)
            doc.platform.sceneView.updateMaterialDirty(request.meshId, textures)
            PaintDragStepOutcome(
                hitPos = Vec3(res.hitX, res.hitY, res.hitZ),
                hitNormal = Vec3(res.normX, res.normY, res.normZ),
                textures = textures,
                rendered = true,
            )
        }
    }

    override suspend fun paint2dDabsFast(meshId: Long, edit: LayerEdit.Dabs2d): PbrTextureSet = changes.withLock {
        ensureStack(meshId)
        val raw = with(edit.brush) {
            val layer = edit.selected ?: -1
            val points = FloatArray(edit.points.size * 2) { i ->
                if (i % 2 == 0) edit.points[i / 2].first else edit.points[i / 2].second
            }
            val args = listOf<Number>(
                layer,
                if (edit.mask) 1 else 0,
                emissiveR * edit.emissive,
                emissiveG * edit.emissive,
                emissiveB * edit.emissive,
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
            doc.actor.paintCommandRaw(
                meshId,
                "dabs2dAndStream",
                args,
                maps = JsArray<JsAny?>().also { it[0] = points.toJsFloats() },
            )
        }
        val snap = asTextureStream(checkNotNull(raw))
        textureSetFromMaps(snap.maps, snap.width, snap.height, snap.columns, snap.rows)
    }

    private fun buildDragStepArgs(
        request: PaintDragStepRequest,
        spec: PaintRibbonSpec,
        brush: PaintBrushState,
        hasPreset: Boolean,
    ): List<Number> {
        val eye = doc.camera.facing()
        val emission = if (brush.paintEmissive) brush.emissiveStrength else 0f
        val sym = spec.sym
        val d = spec.baseDab
        val toolCode = dragToolCode(brush.tool)
        val isParticle = if (brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle) 1 else 0
        return buildList {
            with(request.ray) { addAll(listOf(ox, oy, oz, dx, dy, dz, tMax)) }
            with(request.prevDab) { addAll(listOf(x, y, z, request.minDist)) }
            addAll(listOf(toolCode, doc.activePaintLayerId ?: -1, isParticle))
            addAll(
                listOf(
                    brush.emissiveR * emission, brush.emissiveG * emission, brush.emissiveB * emission,
                    if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z, brush.falloffHardness,
                    sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis, brush.alignmentCode(),
                ),
            )
            addAll(
                listOf(
                    d.channelMask, d.r, d.g, d.b, d.a, d.metallic, d.roughness, d.height,
                    d.radius, d.strength, d.falloff.code, d.symmetryMask, if (d.eraser) 1 else 0,
                ),
            )
            appendToolExtras(this, brush, spec, eye, hasPreset)
        }
    }

    private fun appendToolExtras(out: MutableList<Number>, brush: PaintBrushState, spec: PaintRibbonSpec, eye: Vec3, hasPreset: Boolean) {
        when (brush.tool) {
            PaintToolKind.Brush, PaintToolKind.Eraser -> out.addAll(
                listOf(
                    brush.scatter,
                    brush.sizeJitter,
                    brush.flowJitter,
                    brush.materialTiling,
                    if (hasPreset) MAT_MAP_SIZE else 0,
                    brush.particleKind.code,
                ),
            )
            PaintToolKind.MaskPaint -> out.add(if (brush.maskPaintWhite && !spec.useEraser) 1 else 0)
            PaintToolKind.Clone -> {
                val src = brush.cloneSource
                if (src != null) out.addAll(listOf(1, src.x, src.y, src.z)) else out.addAll(listOf(0, 0f, 0f, 0f))
            }
            PaintToolKind.Stencil -> {
                val (right, up) = stencilCameraAxes(eye)
                val angleRad = (brush.stencilAngleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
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

    private suspend fun materialMapsIfChanged(meshId: Long, presetName: String?): JsArray<JsAny?>? {
        if (presetName == null) {
            if (sentStampPreset?.first == meshId) sentStampPreset = null
            return null
        }
        val data = DittoMatRegistry.findByName(presetName)
        return if (sentStampPreset?.first == meshId && sentStampPreset?.second == data) {
            null
        } else {
            materialMaps(presetName)?.also { sentStampPreset = meshId to data }
        }
    }

    override suspend fun paintRibbon(
        meshId: Long,
        points: List<Vec3>,
        triIndex: Int,
        recordUndo: Boolean,
        pressure: Float,
        isStylus: Boolean,
        isEraser: Boolean,
    ): PbrTextureSet = changes.withLock {
        ensureStack(meshId)
        if (points.isNotEmpty()) {
            if (doc.state.paintBrush.tool == PaintToolKind.Eyedropper) {
                pickMaterial(meshId, points.last())
            } else {
                val layerId = target(meshId)
                dispatch(ribbonSpec(meshId, points, triIndex, layerId, recordUndo, PaintPen(pressure, isStylus, isEraser)))
            }
        }
        snapshot(meshId).second
    }

    private suspend fun pickMaterial(meshId: Long, point: Vec3) {
        val sample = doc.actor.paintCommand(meshId, "sample", point.x, point.y, point.z)
        if (!hasSample(sample)) return
        val values = FloatArray(6) { sampleChannel(sample, it).coerceIn(0f, 1f) }
        doc.state = doc.state.copy(
            paintBrush = doc.state.paintBrush.copy(
                materialPresetName = null,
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
        val id = spec.meshId
        val eye = doc.camera.facing()
        val emission = if (brush.paintEmissive) brush.emissiveStrength else 0f
        actor.paintCommand(
            id, "brush", brush.emissiveR * emission, brush.emissiveG * emission, brush.emissiveB * emission,
            if (brush.frontFacesOnly) 1 else 0, eye.x, eye.y, eye.z, brush.falloffHardness,
            sym.origin.x, sym.origin.y, sym.origin.z, sym.effectiveRadialCount, sym.radialAxis, brush.alignmentCode(),
        )
        val d = spec.baseDab
        val layer = d.layerId
        when (brush.tool) {
            PaintToolKind.MaskPaint -> actor.paintCommand(
                id, "maskRibbon", layer, if (brush.maskPaintWhite && !spec.useEraser) 1 else 0,
                d.radius, d.strength, d.falloff.code, sym.axisMask, maps = pointMaps(spec.points),
            )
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
            PaintToolKind.Clone -> dispatchClone(spec, brush)
            PaintToolKind.Stencil -> dispatchStencil(spec, brush, eye)
            PaintToolKind.Brush, PaintToolKind.Eraser -> dispatchBrushOrEraser(spec, brush)
            PaintToolKind.Eyedropper -> pickMaterial(id, spec.points.last())
        }
    }

    private suspend fun dispatchClone(spec: PaintRibbonSpec, brush: PaintBrushState) {
        val d = spec.baseDab
        val src = brush.cloneSource ?: spec.points.first()
        doc.actor.paintCommand(
            spec.meshId, "clone", d.layerId, src.x, src.y, src.z,
            d.radius, d.strength, d.falloff.code, spec.sym.axisMask, maps = pointMaps(spec.points),
        )
    }

    private suspend fun dispatchStencil(spec: PaintRibbonSpec, brush: PaintBrushState, eye: Vec3) {
        val d = spec.baseDab
        val (right, up) = stencilCameraAxes(eye)
        val angleRad = (brush.stencilAngleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
        doc.actor.paintCommand(
            spec.meshId, "stencil", d.layerId, right.x, right.y, right.z, up.x, up.y, up.z,
            brush.stencilScale, angleRad, brush.stencilPattern.code, d.channelMask, d.r, d.g, d.b,
            d.metallic, d.roughness, d.height, d.radius, d.strength, d.falloff.code, spec.sym.axisMask,
            maps = pointMaps(spec.points),
        )
    }

    private suspend fun dispatchBrushOrEraser(spec: PaintRibbonSpec, brush: PaintBrushState) {
        val d = spec.baseDab
        val id = spec.meshId
        val layer = d.layerId
        val sym = spec.sym
        if (brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle) {
            for (pt in spec.points) {
                doc.actor.paintCommand(
                    id, "particle", layer, pt.x, pt.y, pt.z, brush.particleKind.code, PARTICLES, PARTICLE_STEPS, 0, GRAVITY, 0,
                    d.r, d.g, d.b, 1, d.metallic, d.roughness, d.height, d.radius, d.strength, pt.particleSeed(),
                )
            }
            return
        }
        val maps = materialMaps(brush.materialPresetName)
        val points = applyBrushScatter(spec.points, d.radius, brush.scatter)
        with(applyBrushJitter(d, brush.sizeJitter, brush.flowJitter)) {
            doc.actor.paintCommand(
                id, "ribbon", layer, channelMask, r, g, b, a, metallic, roughness, height, radius,
                strength, falloff.code, symmetryMask, sym.origin.x, sym.origin.y, sym.origin.z,
                sym.effectiveRadialCount, sym.radialAxis, if (eraser) 1 else 0, brush.materialTiling,
                if (maps == null) 0 else MAT_MAP_SIZE, DEFAULT_GREY_ARGB, DEFAULT_AORM_ARGB, OPAQUE_ALPHA,
                maps = pointMaps(points, maps),
            )
        }
    }

    override suspend fun readLayers(meshId: Long): List<MaterialLayerItem> = changes.withLock {
        ensureStack(meshId)
        layerItems(asLayers(doc.actor.paintCommand(meshId, "layers")))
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
        )
    }

    private suspend fun snapshot(meshId: Long): Pair<List<MaterialLayerItem>, PbrTextureSet> {
        val snapshot = asSnapshot(doc.actor.paintCommand(meshId, "snapshotRgba"))
        return layerItems(snapshot.layers) to
            textureSetFromMaps(snapshot.maps, snapshot.width, snapshot.height, snapshot.columns, snapshot.rows)
    }

    override suspend fun executeEdit(meshId: Long, edit: LayerEdit, saveUndo: Boolean): LayerEditResult = changes.withLock {
        ensureStack(meshId)
        if (saveUndo) doc.actor.paintCommand(meshId, "saveUndo")
        val id = changeStack(meshId, edit)
        val (layers, textures) = snapshot(meshId)
        LayerEditResult(id, layers, textures)
    }

    private suspend fun changeStack(meshId: Long, edit: LayerEdit): Int? {
        val actor = doc.actor
        when (edit) {
            is LayerEdit.Create -> return createLayer(meshId, edit)
            is LayerEdit.ChannelOverride -> actor.paintCommand(
                meshId,
                "override",
                edit.layerId,
                edit.channelId,
                if (edit.enabled) 1 else 0,
                edit.blendMode,
                edit.opacity,
            )
            is LayerEdit.MoveToGroup -> actor.paintCommand(meshId, "moveToGroup", edit.layerId, edit.groupId)
            is LayerEdit.AnchorMaskRef -> actor.paintCommand(
                meshId, "anchorRef", edit.layerId, edit.channelCode, 0f, 1f, if (edit.invert) 1 else 0, 0, 1f,
                maps = textArgument(edit.anchorName),
            )
            is LayerEdit.ColorFormat -> actor.paintCommand(
                meshId,
                "colorFormat",
                edit.colorDepth,
                edit.colorSpace,
                if (edit.hdrUnclamped) 1 else 0,
            )
            is LayerEdit.ResizeUdim -> actor.paintCommand(meshId, "reproject", edit.tileResolution, edit.cols, edit.rows)
            is LayerEdit.SeamBlend -> actor.paintCommand(meshId, "seamBlend", edit.pixels)
            is LayerEdit.ConfigureFill -> configureFillLayer(actor, meshId, edit) { preset -> materialMaps(preset) }
            is LayerEdit.ActiveFaceGroup -> actor.paintCommand(meshId, "activeFaceGroup", if (edit.id == null) 0 else 1, edit.id ?: 0)
            is LayerEdit.FaceGroupMask -> actor.paintCommand(meshId, "faceGroupMask", edit.layerId, edit.group, edit.featherPx)
            is LayerEdit.Dabs2d -> paintDabs2dLayer(actor, meshId, edit)
            is LayerEdit.Bake -> bakeHighPolyMaps(actor, meshId, edit)
            is LayerEdit.Effect -> applyMaskEffect(actor, meshId, edit)
            is LayerEdit.Filter -> actor.paintCommand(meshId, "filter", edit.layerId, edit.kind, edit.a, edit.b, edit.c)
            is LayerEdit.Name -> actor.paintCommand(
                meshId,
                if (edit.anchor) "anchor" else "name",
                edit.layerId,
                maps = textArgument(edit.text),
            )
            is LayerEdit.CustomChannel -> actor.paintCommand(meshId, "channel", maps = textArgument(edit.name))
            is LayerEdit.Props -> with(edit.layer) {
                actor.paintCommand(meshId, "properties", id, if (visible) 1 else 0, opacity, blendMode, channelMask)
            }
            is LayerEdit.Remove -> actor.paintCommand(meshId, "remove", edit.layerId)
            is LayerEdit.Move -> actor.paintCommand(meshId, "move", edit.from, edit.to)
            is LayerEdit.FillMask -> actor.paintCommand(meshId, "fillMask", edit.layerId, if (edit.white) 1 else 0)
            is LayerEdit.InvertMask -> actor.paintCommand(meshId, "invertMask", edit.layerId)
            is LayerEdit.ClearMask -> actor.paintCommand(meshId, "clearMask", edit.layerId)
            LayerEdit.Undo -> actor.paintCommand(meshId, "undo")
            LayerEdit.Redo -> actor.paintCommand(meshId, "redo")
        }
        return null
    }

    private suspend fun createLayer(meshId: Long, edit: LayerEdit.Create): Int? {
        val actor = doc.actor
        return when (edit) {
            LayerEdit.Paint -> asInt(actor.paintCommand(meshId, "paint"))
            is LayerEdit.AddGroup -> asInt(
                actor.paintCommand(meshId, "addGroup", if (edit.passThrough) 1 else 0, maps = textArgument(edit.name)),
            ).takeIf { it > 0 }
            is LayerEdit.ImportMaterialX -> asInt(
                actor.paintCommand(meshId, "importMtlx", maps = textArgument(edit.xml)),
            ).takeIf { it > 0 }
            is LayerEdit.Fill -> addFillLayer(actor, meshId, edit.config) { preset -> materialMaps(preset) }
            is LayerEdit.Smart -> applySmart(meshId, edit.preset) { changeStack(meshId, it) }
            is LayerEdit.Duplicate -> asInt(actor.paintCommand(meshId, "duplicate", edit.layerId)).takeIf { it > 0 }
        }
    }

    private suspend fun materialMaps(presetName: String?): JsArray<JsAny?>? = presetName?.let { preset ->
        val data = DittoMatRegistry.findByName(preset)
        val maps = materialCache?.takeIf { it.first == data }?.second ?: run {
            val worker = evaluator ?: MaterialWorker().also { evaluator = it }
            worker.evaluate(data.toJson(), null, MAT_MAP_SIZE).await<JsArray<JsAny?>>().also { materialCache = data to it }
        }
        // The scene worker takes ownership of all transferred buffers. Retain the evaluated preset across stroke steps.
        copyStampMaps(maps)
    }

    fun closeAll() {
        evaluator?.close()
        evaluator = null
        materialCache = null
        sentStampPreset = null
        pendingDragTexture = null
        last2dRevMark = null
        ready.clear()
    }

    override fun attachTexture(meshId: Long, textures: PbrTextureSet) {
        if (pendingDragTexture?.first == meshId) pendingDragTexture = null
        doc.texturesByMesh = doc.texturesByMesh + (meshId to listOf(textures))
        doc.textureRevision++
        doc.requestFastRender()
    }

    override fun attachTextureAfterDrag(meshId: Long, textures: PbrTextureSet, rendered: Boolean) {
        if (!rendered) {
            attachTexture(meshId, textures)
            return
        }
        pendingDragTexture = meshId to textures
        val needs2dRefresh = doc.texture2dViewMode != Texture2dViewMode.Hidden || doc.state.macroMode == MacroMode.Uv
        if (needs2dRefresh) {
            val mark = last2dRevMark
            if (mark == null || mark.elapsedNow().inWholeMilliseconds >= TEXTURE_2D_DRAG_REFRESH_MS) {
                last2dRevMark = TimeSource.Monotonic.markNow()
                doc.texturesByMesh = doc.texturesByMesh + (meshId to listOf(textures))
                doc.textureRevision++
            }
        }
    }
}

private suspend fun bakeHighPolyMaps(actor: WasmSceneActor, meshId: Long, edit: LayerEdit.Bake) {
    actor.paintCommand(
        meshId, "bakeFromHighPoly", if (edit.force) 1 else 0, edit.highPolyMeshId.toDouble(),
        edit.cageExtrusion, edit.aoRays, edit.seamDilationPx, edit.mapMask, if (edit.flipGreen) 1 else 0,
    )
}

private suspend fun configureFillLayer(
    actor: WasmSceneActor,
    meshId: Long,
    edit: LayerEdit.ConfigureFill,
    resolveMaps: suspend (String?) -> JsArray<JsAny?>?,
) {
    with(edit.config) {
        if (projection != FillProjectionKind.Uv) actor.paintCommand(meshId, "ensureBaked")
        actor.paintCommand(
            meshId,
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
        if (edit.changeMaps) applyMaterialMaps(actor, meshId, edit.layerId, resolveMaps(materialPresetName))
        actor.paintCommand(
            meshId,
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
            actor.paintCommand(meshId, "fillCustom", edit.layerId, v, v, v, 1f, maps = textArgument(name))
        }
    }
}

private suspend fun applyMaskEffect(actor: WasmSceneActor, meshId: Long, edit: LayerEdit.Effect) {
    if (edit.mask !is PaintMask.Noise) actor.paintCommand(meshId, "ensureBaked")
    when (val mask = edit.mask) {
        is PaintMask.Curvature -> actor.paintCommand(meshId, "curvature", edit.layerId, mask.balance, mask.contrast)
        is PaintMask.Occlusion -> actor.paintCommand(meshId, "occlusion", edit.layerId, mask.balance, mask.contrast)
        is PaintMask.Noise -> actor.paintCommand(meshId, "noise", edit.layerId, mask.scale, mask.balance, mask.contrast, mask.seed)
        is PaintMask.Position -> actor.paintCommand(
            meshId,
            "position",
            edit.layerId,
            mask.axis,
            mask.minVal,
            mask.maxVal,
            if (mask.invert) 1 else 0,
        )
        is PaintMask.Normal -> actor.paintCommand(
            meshId,
            "normal",
            edit.layerId,
            mask.dx,
            mask.dy,
            mask.dz,
            mask.balance,
            mask.contrast,
        )
    }
}

private suspend fun paintDabs2dLayer(actor: WasmSceneActor, meshId: Long, edit: LayerEdit.Dabs2d) {
    with(edit.brush) {
        val layer = edit.selected ?: -1
        val points = FloatArray(edit.points.size * 2) { i -> if (i % 2 == 0) edit.points[i / 2].first else edit.points[i / 2].second }
        actor.paintCommand(
            meshId, "dabs2d", layer, if (edit.mask) 1 else 0, emissiveR * edit.emissive,
            emissiveG * edit.emissive, emissiveB * edit.emissive, channelMask, baseR, baseG, baseB, metallic, roughness,
            edit.height, edit.radius, edit.strength, edit.falloff.ordinal, if (edit.eraser) 1 else 0,
            if (edit.mask) 1 else 0, if (maskPaintWhite) 1 else 0, maps = JsArray<JsAny?>().also { it[0] = points.toJsFloats() },
        )
    }
}

private suspend fun addFillLayer(
    actor: WasmSceneActor,
    meshId: Long,
    fill: FillLayerConfig,
    resolveMaps: suspend (String?) -> JsArray<JsAny?>?,
): Int {
    val ht = (fill.height * HALF_HEIGHT + HALF_HEIGHT).coerceIn(0f, 1f)
    val id = asInt(actor.paintCommand(meshId, "fill", fill.baseR, fill.baseG, fill.baseB, 1, fill.metallic, fill.roughness, ht))
    fill.materialPresetName?.let { applyMaterialMaps(actor, meshId, id, resolveMaps(it)) }
    fill.customValues.forEach { (name, value) ->
        val v = value.coerceIn(0f, 1f)
        actor.paintCommand(meshId, "fillCustom", id, v, v, v, 1f, maps = textArgument(name))
    }
    return id
}

private suspend fun applyMaterialMaps(actor: WasmSceneActor, meshId: Long, layerId: Int, maps: JsArray<JsAny?>?) {
    if (maps == null) {
        actor.paintCommand(meshId, "clearMaps", layerId)
    } else {
        actor.paintCommand(
            meshId,
            "fillMaps",
            layerId,
            ScenePaintLayers.MAT_MAP_SIZE,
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
    PaintToolKind.Eyedropper -> TOOL_BRUSH
}

private const val TOOL_BRUSH = 0
private const val TOOL_MASK = 1
private const val TOOL_SMUDGE = 2
private const val TOOL_CLONE = 3
private const val TOOL_STENCIL = 4
private const val TOOL_POLYGON = 5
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
    val hitX: Float
    val hitY: Float
    val hitZ: Float
    val normX: Float
    val normY: Float
    val normZ: Float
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
}

@JsFun("(maps) => maps.slice(0, 3).map(map => map && map.slice())")
private external fun copyStampMaps(maps: JsArray<JsAny?>): JsArray<JsAny?>

@JsFun("(value) => value")
private external fun asInt(value: JsAny): Int

@JsFun("(value) => value")
private external fun asSnapshot(value: JsAny): StackSnapshot

@JsFun("(value) => value")
private external fun asTextureStream(value: JsAny): TextureStreamResult

@JsFun("(value) => value")
private external fun asDragStepResult(value: JsAny): PaintDragStepResult

@JsFun("(value) => value")
private external fun asLayers(value: JsAny): JsArray<StackLayer>

private fun textArgument(text: String): JsArray<JsAny?> = JsArray<JsAny?>().also { it[0] = text.encodeToByteArray().toJsBytes() }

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
