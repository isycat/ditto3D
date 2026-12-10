package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.projectToPixel
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.launch
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

internal data class BoxSelectRect(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
)

private data class SubPickSpec(val meshId: Long, val domain: SelectionDomain, val label: String, val additive: Boolean)

private data class PendingStrokeStep(
    val normX: Float,
    val normY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
    val paintMode: Boolean,
    val pressure: Float = 1f,
    val isStylus: Boolean = false,
    val isEraser: Boolean = false,
)

/**
 * Coordinates 3D viewport interactions: coalesced sculpt strokes (with Grab/Elastic off-mesh
 * camera-plane drag), real 3D Substance layer painting, void deselect, Shift-toggle multi-select,
 * and 16-core marquee box selection (`dm_select_box_ndc`), delegating camera & gizmos cleanly.
 */
internal class Ditto3dInteractionController(internal val doc: Ditto3dDocument) {
    val camera: Ditto3dCameraController = Ditto3dCameraController(doc)
    val gizmo: Ditto3dGizmoController = Ditto3dGizmoController(doc)

    private var sculptMeshId: Long? = null
    private var strokeNormal: Vec3 = Vec3.UNIT_Y
    private var strokeStartPos: Vec3 = Vec3.ZERO
    private var lastDabPos: Vec3 = Vec3.ZERO
    private var lastDyntopoPos: Vec3 = Vec3.ZERO
    private var strokeIsPaint: Boolean = false
    private val strokeInFlight = AtomicBoolean(false)
    private var pendingStroke: PendingStrokeStep? = null

    fun isPrimaryToolDragActive(): Boolean = sculptMeshId != null || gizmo.isActive

    fun onHover(normX: Float, normY: Float) {
        if (doc.state.macroMode != MacroMode.Model) return
        val toolMode = doc.state.toolMode
        val showRing = toolMode == ModelToolMode.Sculpt || toolMode == ModelToolMode.Paint
        val radius = if (toolMode == ModelToolMode.Paint) doc.state.paintBrush.radius else doc.state.brushPrefs.radius
        if (!showRing) {
            if (doc.sculptCursor != null) {
                doc.sculptCursor = null
                doc.requestFastRender()
            }
            gizmo.updateHover(normX, normY)
            return
        }
        doc.gizmoLitPart = null
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val ticket = doc.hoverTicket.incrementAndGet()
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (doc.hoverTicket.get() != ticket) return@launch
            camera.lastHoverHit = hit?.let { Vec3(it.hit.posX, it.hit.posY, it.hit.posZ) }
            doc.sculptCursor = hit?.let {
                SculptCursorState(
                    center = Vec3(it.hit.posX, it.hit.posY, it.hit.posZ),
                    normal = Vec3(it.hit.normX, it.hit.normY, it.hit.normZ),
                    radius = radius,
                    stroking = false,
                )
            }
            doc.requestFastRender()
        }
    }

    fun onHoverExit() {
        doc.gizmoLitPart = null
        camera.lastHoverHit = null
        if (doc.sculptCursor != null && sculptMeshId == null) {
            doc.sculptCursor = null
            doc.requestRender()
        }
    }

    fun onPrimaryPress(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, alt: Boolean) {
        if (alt || doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> beginBrushStroke(normX, normY, shift, ctrl, paintMode = false)
            ModelToolMode.Paint -> beginBrushStroke(normX, normY, shift, ctrl, paintMode = true)
            ModelToolMode.MeshEdit -> if (doc.state.gizmoMode != GizmoMode.Select) gizmo.beginDrag(normX, normY)
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> queueBrushDrag(event, paintMode = false)
            ModelToolMode.Paint -> queueBrushDrag(event, paintMode = true)
            ModelToolMode.MeshEdit -> if (gizmo.isActive) gizmo.continueDrag(event)
        }
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        if (sculptMeshId != null) finishBrushStroke()
        if (gizmo.isActive) gizmo.finishDrag(commit = wasDrag)
    }

    fun cancelActiveDrag(): Boolean = when {
        gizmo.isActive -> true.also { gizmo.finishDrag(commit = false) }
        sculptMeshId != null -> true.also {
            finishBrushStroke()
            doc.undo.undo()
        }
        else -> false
    }

    fun onSecondaryClick(pxX: Float, pxY: Float) {
        if (doc.state.macroMode != MacroMode.Model) return
        val nx = pxX / doc.viewportWidthPx().coerceAtLeast(1)
        val ny = pxY / doc.viewportHeightPx().coerceAtLeast(1)
        val ray = doc.state.camera.screenRay(nx, ny, doc.viewportAspect())
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (hit == null && doc.state.editContext in setOf(EditContext.Scene, EditContext.Object)) {
                doc.state = doc.state.withSelection(emptySet())
                doc.requestRender()
            }
        }
    }

    fun onPrimaryClick(normX: Float, normY: Float, additive: Boolean) {
        if (doc.state.macroMode != MacroMode.Model) return
        if (doc.state.toolMode == ModelToolMode.Paint && doc.state.paintBrush.tool == PaintToolKind.PolygonFill) return
        val editCtx = doc.state.editContext
        val activeId = doc.state.activeObjectId
        if (doc.state.toolMode == ModelToolMode.MeshEdit && activeId != null && isSubElementCtx(editCtx)) {
            pickSubElement(doc, SubPickRequest(activeId, editCtx, normX, normY, additive))
            return
        }
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (hit != null && hit.meshId in doc.state.objectsById) {
                if (additive && hit.meshId in doc.state.selectedIds) {
                    doc.state = doc.state.withSelection(doc.state.selectedIds - hit.meshId)
                    doc.requestRender()
                } else {
                    doc.actions.selectObject(hit.meshId, additive = additive)
                }
            } else if (!additive) {
                doc.state = doc.state.withSelection(emptySet())
                doc.requestRender()
            }
        }
    }

    fun boxSelect(rect: BoxSelectRect) = performBoxSelect(doc, rect)

    private fun beginBrushStroke(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, paintMode: Boolean) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = if (shift && !paintMode) BrushKind.Smooth else doc.activeBrush
        strokeInFlight.set(true)
        pendingStroke = null
        doc.context.scope.launch {
            try {
                val hit = doc.actor.runOnKernel { scene ->
                    scene.views.raycastScene(
                        RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                    )
                } ?: return@launch
                val targetId = hit.meshId
                sculptMeshId = targetId
                strokeIsPaint = paintMode
                val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
                val hitNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
                strokeNormal = if (hitNorm.length() > NORM_EPS) hitNorm else Vec3.UNIT_Y
                strokeStartPos = hitPos
                lastDabPos = hitPos
                lastDyntopoPos = hitPos
                if (paintMode) {
                    doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, doc.state.paintBrush.radius, stroking = true)
                    val tex = doc.actor.runOnKernel { scene ->
                        doc.paint.paintAtSync(scene, targetId, hitPos, hit.hit.triIndex, recordUndo = true)
                    }
                    doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
                    doc.paint.syncActiveMeshLayers()
                    doc.requestRender()
                    return@launch
                }
                val params = buildSculptParams(brush, prefs, ctrl)
                doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, prefs.radius, stroking = true, inverted = ctrl)
                doc.actor.runOnKernel { scene ->
                    scene.setMode(targetId, MeshMode.Sculpt)
                    val dabPt = DabPoint(hitPos.x, hitPos.y, hitPos.z, strokeNormal.x, strokeNormal.y, strokeNormal.z)
                    scene.sculpt.beginStroke(targetId, brush, hitPos.x, hitPos.y, hitPos.z)
                    if (prefs.dyntopoEnabled && !isGrabLikeBrush(brush)) {
                        refineSculptRegion(scene, targetId, dabPt, prefs.radius, prefs.dyntopoDetailSize)
                    }
                    scene.sculpt.dab(targetId, dabPt, params)
                }
                doc.requestRender()
            } finally {
                strokeInFlight.set(false)
                drainPendingStroke()
            }
        }
    }

    private fun queueBrushDrag(event: ViewportDragEvent, paintMode: Boolean) {
        if (sculptMeshId == null) return
        pendingStroke = PendingStrokeStep(
            normX = event.normX,
            normY = event.normY,
            shift = event.shift,
            ctrl = event.ctrl,
            paintMode = paintMode,
            pressure = event.pressure,
            isStylus = event.isStylus,
            isEraser = event.isEraser,
        )
        drainPendingStroke()
    }

    private fun drainPendingStroke() {
        val next = pendingStroke ?: return
        if (!strokeInFlight.compareAndSet(false, true)) return
        pendingStroke = null
        val activeId = sculptMeshId ?: run {
            strokeInFlight.set(false)
            return
        }
        val ray = doc.state.camera.screenRay(next.normX, next.normY, doc.viewportAspect())
        doc.context.scope.launch {
            try {
                if (next.paintMode) stepPaintDrag(activeId, ray, next) else stepSculptDrag(activeId, ray, next)
            } finally {
                strokeInFlight.set(false)
                if (pendingStroke != null && sculptMeshId != null) drainPendingStroke()
            }
        }
    }

    private suspend fun stepPaintDrag(activeId: Long, ray: Ray3, step: PendingStrokeStep) {
        val hit = doc.actor.runOnKernel { scene ->
            scene.views.raycastScene(
                RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
            )
        } ?: return
        if (hit.meshId != activeId) return
        val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
        val pen = Ditto3dPreferencesPages.penPrefs
        val effectiveRadius = doc.state.paintBrush.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        if ((hitPos - lastDabPos).length() < max(effectiveRadius * pen.strokeSpacing, MIN_STEP_DIST)) return
        lastDabPos = hitPos
        val rawNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
        if (rawNorm.length() > NORM_EPS) strokeNormal = rawNorm
        doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, effectiveRadius, stroking = true)
        val tex = doc.actor.runOnKernel { scene ->
            doc.paint.paintAtSync(
                scene = scene,
                meshId = activeId,
                hitPos = hitPos,
                triIndex = hit.hit.triIndex,
                recordUndo = false,
                pressure = step.pressure,
                isStylus = step.isStylus,
                isEraser = step.isEraser,
            )
        }
        doc.texturesByMesh = doc.texturesByMesh + (activeId to listOf(tex))
        doc.requestRender()
    }

    private suspend fun stepSculptDrag(activeId: Long, ray: Ray3, step: PendingStrokeStep) {
        val prefs = doc.state.brushPrefs
        val pen = Ditto3dPreferencesPages.penPrefs
        val brush = when {
            step.shift -> BrushKind.Smooth
            step.isEraser && pen.autoSwitchEraser -> BrushKind.Smooth
            else -> doc.activeBrush
        }
        val grabLike = isGrabLikeBrush(brush)
        val targetPos = resolveSculptTarget(activeId, ray, grabLike) ?: return
        val effectiveRadius = prefs.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        val effectiveStrength = (prefs.strength * pen.strengthMultiplier(step.pressure, step.isStylus)).coerceIn(MIN_BRUSH_STRENGTH, 1f)
        val minStep = if (grabLike) GRAB_MIN_STEP else max(effectiveRadius * pen.strokeSpacing, MIN_STEP_DIST)
        if ((targetPos - lastDabPos).length() < minStep) return
        lastDabPos = targetPos
        val params = buildSculptParams(brush, prefs, step.ctrl, effectiveRadius, effectiveStrength)
        doc.sculptCursor = SculptCursorState(targetPos, strokeNormal, effectiveRadius, stroking = true, inverted = step.ctrl)
        doc.actor.runOnKernel { scene ->
            val dabPt = DabPoint(targetPos.x, targetPos.y, targetPos.z, strokeNormal.x, strokeNormal.y, strokeNormal.z)
            if (prefs.dyntopoEnabled && !grabLike) {
                val dynStep = max(effectiveRadius * DYNTOPO_STEP_RATIO, prefs.dyntopoDetailSize)
                if ((targetPos - lastDyntopoPos).length() >= dynStep) {
                    lastDyntopoPos = targetPos
                    refineSculptRegion(scene, activeId, dabPt, effectiveRadius, prefs.dyntopoDetailSize)
                }
            }
            scene.sculpt.strokeTo(activeId, dabPt, params, spacingRatio = prefs.strokeSpacing)
        }
        doc.requestRender()
    }

    private suspend fun resolveSculptTarget(activeId: Long, ray: Ray3, grabLike: Boolean): Vec3? {
        if (grabLike) {
            return ViewportHandles.intersectPlane(ray.origin, ray.direction, strokeStartPos, doc.state.camera.facing())
        }
        val hit = doc.actor.runOnKernel { scene ->
            scene.views.raycastScene(
                RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
            )
        }
        if (hit == null || hit.meshId != activeId) return null
        val rawNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
        if (rawNorm.length() > NORM_EPS) {
            strokeNormal = (strokeNormal * NORM_SMOOTH_OLD + rawNorm * NORM_SMOOTH_NEW).normalized()
        }
        return Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
    }

    private fun finishBrushStroke() {
        val targetId = sculptMeshId ?: return
        val wasPaint = strokeIsPaint
        val label = if (wasPaint) "Paint Stroke" else "Sculpt ${doc.activeBrush.name}"
        sculptMeshId = null
        pendingStroke = null
        doc.sculptCursor = doc.sculptCursor?.copy(stroking = false, inverted = false)
        if (wasPaint) {
            doc.studio.refreshUvPreview()
            return
        }
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                scene.sculpt.endStroke(targetId)
                doc.actor.summarizeSync(scene, targetId)
            }
            doc.state = doc.state.withUpdatedObject(targetId) {
                it.copy(
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            doc.undo.record(createMeshUndoEdit(doc, label, targetId))
            doc.requestRender()
        }
    }

    private companion object {
        const val NORM_EPS = 1e-5f
        const val NORM_SMOOTH_OLD = 0.6f
        const val NORM_SMOOTH_NEW = 0.4f
        const val MIN_STEP_DIST = 0.008f
        const val GRAB_MIN_STEP = 0.004f
        const val PAINT_SPACING_RATIO = 0.12f
        const val DYNTOPO_STEP_RATIO = 0.25f
    }
}

private const val PICK_NDC_DIST = 0.08f
private const val MIN_DYNTOPO_DETAIL = 0.015f
private const val MAX_DYNTOPO_DETAIL = 0.60f
private const val LONG_BYTES = 8L
private const val WORD_SHIFT = 6
private const val WORD_MASK = 63

private fun isSubElementCtx(ctx: EditContext): Boolean = ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)

private fun domainForEditCtx(ctx: EditContext): SelectionDomain = when (ctx) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}

private fun isGrabLikeBrush(brush: BrushKind): Boolean = brush in setOf(
    BrushKind.Grab,
    BrushKind.Elastic,
    BrushKind.SnakeHook,
    BrushKind.Thumb,
    BrushKind.Nudge,
    BrushKind.Pose,
)

private fun buildSculptParams(
    brush: BrushKind,
    prefs: BrushPreferencesState,
    ctrl: Boolean,
    radius: Float = prefs.radius,
    strength: Float = prefs.strength,
): BrushDabParams = BrushDabParams(
    kind = brush,
    falloff = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
    radius = radius,
    strength = strength.coerceIn(MIN_BRUSH_STRENGTH, 1.0f),
    invert = ctrl,
    symmetryMask = prefs.symmetryMask,
)

private fun refineSculptRegion(scene: DittoScene, meshId: Long, dabPt: DabPoint, radius: Float, detailSize: Float) {
    scene.sculpt.dyntopoRefine(meshId, dabPt, radius, detailSize.coerceIn(MIN_DYNTOPO_DETAIL, MAX_DYNTOPO_DETAIL))
}

private fun isSelectionBitSet(words: MemorySegment, wordCount: Int, idx: Int): Boolean {
    val wIdx = idx ushr WORD_SHIFT
    if (wIdx !in 0 until wordCount) return false
    val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
    return (word and (1L shl (idx and WORD_MASK))) != 0L
}

private fun toggleSubPick(scene: DittoScene, spec: SubPickSpec, find: () -> Pair<Int, Boolean>): String? {
    val (idx, wasSelected) = find()
    if (!spec.additive) scene.edit.clearSelection(spec.meshId, spec.domain)
    if (idx < 0) return null
    val selectNow = if (spec.additive) !wasSelected else true
    scene.edit.setSelected(spec.meshId, spec.domain, idx, selectNow)
    return if (selectNow) "${spec.label} #$idx" else "Deselected ${spec.label} #$idx"
}

private data class SubPickRequest(val meshId: Long, val ctx: EditContext, val normX: Float, val normY: Float, val additive: Boolean)

private fun pickSubElement(doc: Ditto3dDocument, req: SubPickRequest) {
    val cam = doc.state.camera
    val aspect = doc.viewportAspect()
    val ndcX = req.normX * 2f - 1f
    val ndcY = 1f - req.normY * 2f
    val vp = cam.viewProjectionMatrix(aspect)
    val ray = cam.screenRay(req.normX, req.normY, aspect)
    doc.context.scope.launch {
        val pickedLabel = doc.actor.runOnKernel { scene ->
            scene.setMode(req.meshId, MeshMode.Edit)
            val ov = scene.views.syncEditOverlay(req.meshId)
            when (req.ctx) {
                EditContext.Vertex -> toggleSubPick(scene, SubPickSpec(req.meshId, SelectionDomain.Vertex, "Vertex", req.additive)) {
                    val idx = scene.surface.pickElementNdc(req.meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = false)
                    idx to (idx >= 0 && isSelectionBitSet(ov.selection.vertSelectWords, ov.selection.vertSelectWordCount, idx))
                }
                EditContext.Edge -> toggleSubPick(scene, SubPickSpec(req.meshId, SelectionDomain.Edge, "Edge", req.additive)) {
                    val idx = scene.surface.pickElementNdc(req.meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = true)
                    val already = idx in 0 until ov.edges.edgeCount &&
                        (ov.edges.edgeFlags.get(ValueLayout.JAVA_BYTE, idx.toLong()).toInt() and 1) != 0
                    idx to already
                }
                EditContext.Face -> toggleSubPick(scene, SubPickSpec(req.meshId, SelectionDomain.Face, "Face", req.additive)) {
                    val hit = scene.views.raycastScene(
                        RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                    )
                    val idx = if (hit != null && hit.meshId == req.meshId) hit.hit.faceIndex else -1
                    idx to (idx >= 0 && isSelectionBitSet(ov.selection.faceSelectWords, ov.selection.faceSelectWordCount, idx))
                }
                else -> null
            }
        }
        if (pickedLabel != null) doc.announce(pickedLabel)
        doc.requestRender()
    }
}

private const val MIN_BRUSH_STRENGTH = 0.05f

private fun performBoxSelect(doc: Ditto3dDocument, rect: BoxSelectRect) {
    if (doc.state.macroMode != MacroMode.Model) return
    val minNx = min(rect.startX, rect.endX)
    val maxNx = max(rect.startX, rect.endX)
    val minNy = min(rect.startY, rect.endY)
    val maxNy = max(rect.startY, rect.endY)
    val op = when {
        rect.ctrl -> SelectionOp.Subtract
        rect.shift -> SelectionOp.Add
        else -> SelectionOp.Replace
    }
    val editCtx = doc.state.editContext
    val activeId = doc.state.activeObjectId
    if (activeId != null && isSubElementCtx(editCtx)) {
        val domain = domainForEditCtx(editCtx)
        val vp = doc.state.camera.viewProjectionMatrix(doc.viewportAspect())
        val xray = doc.state.viewportPrefs.xraySelection || doc.state.viewportPrefs.shading == ShadingMode.XRay
        val query = BoxSelectQuery(vp, domain, minNx * 2f - 1f, 1f - maxNy * 2f, maxNx * 2f - 1f, 1f - minNy * 2f, op, xray)
        doc.context.scope.launch {
            val count = doc.actor.runOnKernel { scene ->
                scene.setMode(activeId, MeshMode.Edit)
                scene.edit.selectBoxNdc(activeId, query)
            }
            doc.announce("Selected $count ${domain.name.lowercase()}s")
            doc.requestRender()
        }
        return
    }
    val cam = doc.state.camera
    val w = doc.viewportWidthPx()
    val h = doc.viewportHeightPx()
    val hitIds = doc.state.order.filter { id ->
        val obj = doc.state.objectById(id) ?: return@filter false
        if (!obj.visible) return@filter false
        val px = cam.projectToPixel(obj.bounds.center, w, h) ?: return@filter false
        (px.first / w.toFloat()) in minNx..maxNx && (px.second / h.toFloat()) in minNy..maxNy
    }.toSet()
    val next = when (op) {
        SelectionOp.Replace -> hitIds
        SelectionOp.Add -> doc.state.selectedIds + hitIds
        SelectionOp.Subtract -> doc.state.selectedIds - hitIds
    }
    doc.state = doc.state.withSelection(next)
    doc.requestRender()
}
