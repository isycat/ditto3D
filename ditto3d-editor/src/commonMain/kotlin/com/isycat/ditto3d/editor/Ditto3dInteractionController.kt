package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.projectToPixel
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.TopologyRakeParams
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

internal data class BoxSelectRect(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
)

internal data class CircleSelectSpec(val normX: Float, val normY: Float, val radiusNdc: Float, val shift: Boolean, val ctrl: Boolean)

private fun Ray3.query() = RayQuery(origin.x, origin.y, origin.z, direction.x, direction.y, direction.z)

private data class SubPickSpec(val meshId: Long, val domain: SelectionDomain, val shift: Boolean, val ctrl: Boolean)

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

private class HoverRaySpec(
    val gen: Long,
    val singleId: Long?,
    val allowedIds: Set<Long>,
    val radius: Float,
    val innerRatio: Float,
    val query: RayQuery,
)

private class SculptStepParams(
    val grabLike: Boolean,
    val grabTarget: Vec3?,
    val effectiveRadius: Float,
    val minStep: Float,
    val sym: SymmetrySettings,
    val params: BrushDabParams,
)

private class SculptSpec(
    val activeId: Long,
    val ray: Ray3,
    val step: PendingStrokeStep,
    val prefs: BrushPreferencesState,
    val brush: SculptStepParams,
)

private class BonePoseDragState(
    val skelId: Long,
    val boneId: Int,
    val boneName: String,
    val startAngles: Vec3,
    var accumAngles: Vec3 = startAngles,
    var appliedAngles: Vec3 = startAngles,
    var didDrag: Boolean = false,
)

/**
 * Coordinates 3D viewport interactions: coalesced sculpt strokes (with Grab/Elastic off-mesh
 * camera-plane drag), real 3D Substance layer painting, void deselect, Shift-toggle multi-select,
 * and marquee box selection (`dm_select_box_ndc`), delegating camera & gizmos cleanly.
 */
internal class Ditto3dInteractionController(internal val doc: Ditto3dDocument) {
    val input = createSceneInput(doc)
    val camera: Ditto3dCameraController = doc.cameraController
    val gizmo: Ditto3dGizmoController = Ditto3dGizmoController(doc)

    private var sculptMeshId: Long? = null

    private var strokeClaimed: Boolean = false

    private var strokeNormal: Vec3 = Vec3.UNIT_Y

    private var strokeStartPos: Vec3 = Vec3.ZERO

    private var lastDabPos: Vec3 = Vec3.ZERO

    private var lastDyntopoPos: Vec3 = Vec3.ZERO
    private var sculptDabIndex: Long = 0L
    private var smoothedNormX: Float = 0f
    private var smoothedNormY: Float = 0f
    private var hasSmoothedNorm: Boolean = false
    private var strokeIsPaint: Boolean = false

    // Only the document scope changes these slots. The worker receives immutable queries.
    private var strokeInFlight = false
    private var strokeGen = 0L
    private var pendingStroke: PendingStrokeStep? = null
    private var hoverInFlight = false
    private var hoverGen = 0L
    private var pendingHover: Pair<Float, Float>? = null
    private var releasePending = false
    private var cancelPending = false
    private var bonePoseDrag: BonePoseDragState? = null

    internal val isInteractiveDragActive: Boolean
        get() = isStrokeOrPoseActive() || strokeInFlight

    internal var lastSubPickAnchor: SubPickAnchor?
        get() = doc.lastSubPickAnchor
        set(value) {
            doc.lastSubPickAnchor = value
        }

    fun clearHoverCursor() {
        hoverGen++
        pendingHover = null
        doc.sculptCursor = null
        doc.gizmoLitPart = null
    }

    fun isPrimaryToolDragActive(): Boolean = strokeClaimed || sculptMeshId != null || gizmo.isActive || bonePoseDrag != null

    fun onHover(normX: Float, normY: Float) {
        if (sculptMeshId != null || strokeClaimed || bonePoseDrag != null) return
        when (doc.state.macroMode) {
            MacroMode.Rig -> handleRigHover(normX, normY)
            MacroMode.Model -> handleModelHover(normX, normY)
            else -> Unit
        }
    }

    private fun handleModelHover(normX: Float, normY: Float) {
        val toolMode = doc.state.toolMode
        val showRing = toolMode == ModelToolMode.Sculpt || toolMode == ModelToolMode.Paint
        if (!showRing) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            gizmo.updateHover(normX, normY)
            return
        }
        if (singleEditableBrushMeshId(doc) == NO_EDITABLE_MESH) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            return
        }
        if (doc.gizmoLitPart != null) doc.gizmoLitPart = null
        pendingHover = normX to normY
        drainHoverRaycast()
    }

    private fun handleRigHover(normX: Float, normY: Float) {
        if (doc.rigSubMode != RigSubMode.WeightPaint) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            return
        }
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        if (Ditto3dHierarchyOps.boundMeshIds(doc, skelId).isEmpty()) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            return
        }
        if (doc.gizmoLitPart != null) doc.gizmoLitPart = null
        pendingHover = normX to normY
        drainHoverRaycast()
    }

    private fun drainHoverRaycast() {
        if (hoverInFlight) return
        val next = pendingHover ?: return
        pendingHover = null
        hoverInFlight = true
        val (normX, normY) = next
        val gen = hoverGen
        val isWeightPaint = doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint
        val toolMode = doc.state.toolMode
        val radius = when {
            isWeightPaint -> doc.weightBrush.radius
            toolMode == ModelToolMode.Paint -> doc.state.paintBrush.radius
            else -> doc.state.brushPrefs.radius
        }
        val innerRatio = when {
            isWeightPaint -> 0f
            toolMode == ModelToolMode.Paint -> doc.state.paintBrush.falloffHardness
            else -> doc.state.brushPrefs.falloffHardness
        }
        val allowedIds = if (isWeightPaint) {
            Ditto3dHierarchyOps.boundMeshIds(doc, Ditto3dHierarchyOps.activeSkeletonId(doc)).toSet()
        } else {
            editableBrushMeshIds(doc)
        }
        val singleId = allowedIds.singleOrNull()
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = ray.query()
        doc.context.scope.launch {
            try {
                if (canUpdateHover(gen)) {
                    applyHoverRaycast(HoverRaySpec(gen, singleId, allowedIds, radius, innerRatio, query))
                }
            } finally {
                hoverInFlight = false
                if (pendingHover != null) drainHoverRaycast()
            }
        }
    }

    private fun isStrokeOrPoseActive(): Boolean = sculptMeshId != null || strokeClaimed || bonePoseDrag != null

    private fun canUpdateHover(gen: Long): Boolean = !isStrokeOrPoseActive() && gen == hoverGen

    private suspend fun applyHoverRaycast(spec: HoverRaySpec) {
        val hit = if (spec.singleId != null) {
            doc.input.raycastMesh(spec.singleId, spec.query)
        } else {
            doc.raycaster.raycastScene(spec.query)?.takeIf { it.meshId in spec.allowedIds }?.hit
        }
        if (!canUpdateHover(spec.gen)) return
        val snap = doc.state
        val validModelBrush = snap.macroMode == MacroMode.Model &&
            (snap.toolMode == ModelToolMode.Sculpt || snap.toolMode == ModelToolMode.Paint)
        val validWeightBrush = snap.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint
        if (!validModelBrush && !validWeightBrush) {
            doc.sculptCursor = null
            return
        }
        camera.lastHoverHit = hit?.let { Vec3(it.posX, it.posY, it.posZ) }
        doc.sculptCursor = hit?.let {
            SculptCursorState(
                center = Vec3(it.posX, it.posY, it.posZ),
                normal = Vec3(it.normX, it.normY, it.normZ),
                radius = spec.radius,
                stroking = false,
                innerRatio = spec.innerRatio,
            )
        }
    }

    fun onHoverExit() {
        hoverGen++
        pendingHover = null
        doc.gizmoLitPart = null
        camera.lastHoverHit = null
        if (doc.sculptCursor != null && sculptMeshId == null) {
            doc.sculptCursor = null
        }
    }

    fun onPrimaryPress(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, alt: Boolean) {
        if (alt) return
        if (doc.state.macroMode == MacroMode.Rig) {
            handleRigPrimaryPress(normX, normY, shift, ctrl)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> if (!Ditto3dSculptToolkit.handleBrushDab(doc, normX, normY, ctrl)) {
                beginBrushStroke(normX, normY, shift, ctrl, paintMode = false)
            }
            ModelToolMode.Paint -> beginBrushStroke(normX, normY, shift, ctrl, paintMode = true)
            ModelToolMode.MeshEdit -> if (doc.state.gizmoMode != GizmoMode.Select) gizmo.beginDrag(normX, normY)
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.state.macroMode == MacroMode.Rig) {
            handleRigPrimaryDrag(event)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> if (!Ditto3dSculptToolkit.handleBrushDab(doc, event.normX, event.normY, event.ctrl)) {
                queueBrushDrag(event, paintMode = false)
            }
            ModelToolMode.Paint -> queueBrushDrag(event, paintMode = true)
            ModelToolMode.MeshEdit -> if (gizmo.isActive) gizmo.continueDrag(event)
        }
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        strokeClaimed = false
        if (bonePoseDrag != null) {
            finishBonePoseDrag(commit = true, wasDrag = wasDrag)
            return
        }
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            Ditto3dRigWeightOps.endWeightStroke()
            doc.sculptCursor = doc.sculptCursor?.copy(stroking = false)
            doc.requestRender()
            return
        }
        if (strokeInFlight) {
            releasePending = true
        } else if (sculptMeshId != null) {
            finishBrushStroke()
        }
        if (gizmo.isActive) gizmo.finishDrag(commit = wasDrag)
    }

    fun cancelActiveDrag(): Boolean = when {
        bonePoseDrag != null -> true.also { finishBonePoseDrag(commit = false, wasDrag = true) }
        gizmo.isActive -> true.also { gizmo.finishDrag(commit = false, cancelled = true) }
        sculptMeshId != null || strokeClaimed -> true.also {
            strokeClaimed = false
            pendingStroke = null
            cancelPending = true
            Ditto3dRigWeightOps.endWeightStroke()
            if (strokeInFlight) releasePending = true else finishBrushStroke()
        }
        else -> false
    }

    fun onSecondaryClick(pxX: Float, pxY: Float) {
        if (pxX.isNaN() || pxY.isNaN()) return
        // Secondary click opens the viewport context menu without altering the current selection.
    }

    fun onPrimaryClick(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        if (doc.measureSession.active) {
            Ditto3dMeasureTool.pickAt(doc, normX, normY)
            return
        }
        if (doc.state.macroMode == MacroMode.Uv) {
            handleUvPrimaryClick(normX, normY, shift, ctrl)
            return
        }
        if (doc.state.macroMode == MacroMode.Rig) {
            if (doc.rigSubMode == RigSubMode.Skeleton || shift) {
                Ditto3dRigWeightOps.pickBoneAtRay(doc, normX, normY)
            }
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        if (doc.state.toolMode == ModelToolMode.Paint || doc.state.toolMode == ModelToolMode.Sculpt) {
            if (doc.state.toolMode == ModelToolMode.Sculpt && Ditto3dSculptToolkit.handleViewportClick(doc, normX, normY)) {
                return
            }
            if (editableBrushMeshIds(doc).isEmpty()) {
                doc.pickObjectByRay(normX, normY, shift = false, ctrl = false)
            }
            return
        }
        if (doc.state.toolMode == ModelToolMode.MeshEdit) {
            handleMeshEditClick(normX, normY, shift, ctrl)
            return
        }
        doc.pickObjectByRay(normX, normY, shift, ctrl)
    }

    private fun handleRigPrimaryPress(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        if (doc.rigSubMode == RigSubMode.WeightPaint) {
            if (!shift || !Ditto3dRigWeightOps.pickBoneAtRay(doc, normX, normY)) {
                strokeClaimed = true
                Ditto3dRigWeightOps.paintWeightAtScreen(doc, normX, normY, invert = ctrl)
            }
            return
        }
        val hitIdx = Ditto3dRigWeightOps.findBoneAtRay(doc, normX, normY)
        if (hitIdx < 0) return
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc) ?: return
        val bone = doc.skeletonBones.getOrNull(hitIdx) ?: return
        Ditto3dRigWeightOps.selectBone(doc, hitIdx)
        val pose = Ditto3dRigBoneOps.boneState(skelId, bone.id)
        val start = Vec3(pose.pitchDeg, pose.yawDeg, pose.rollDeg)
        bonePoseDrag = BonePoseDragState(skelId = skelId, boneId = bone.id, boneName = bone.name, startAngles = start)
    }

    private fun handleRigPrimaryDrag(event: ViewportDragEvent) {
        if (doc.rigSubMode == RigSubMode.WeightPaint) {
            Ditto3dRigWeightOps.paintWeightAtScreen(doc, event.normX, event.normY, invert = event.ctrl)
            return
        }
        val drag = bonePoseDrag ?: return
        val scale = BONE_POSE_DEG_PER_PX * if (event.shift) BONE_POSE_FINE_SCALE else 1f
        val dxDeg = event.dxPx * scale
        val dyDeg = event.dyPx * scale
        val viewDir = doc.camera.facing()
        val viewRight = Vec3.UNIT_Y.cross(viewDir).normalized().takeIf { it.length() > NORM_EPS } ?: Vec3.UNIT_X
        val rotDelta = viewDir * (-dxDeg) + viewRight * dyDeg
        val raw = Vec3(
            clampPoseDeg(drag.accumAngles.x + rotDelta.x),
            clampPoseDeg(drag.accumAngles.y + rotDelta.y),
            clampPoseDeg(drag.accumAngles.z + rotDelta.z),
        )
        drag.accumAngles = raw
        val next = if (event.ctrl) {
            Vec3(snapPoseDeg(raw.x), snapPoseDeg(raw.y), snapPoseDeg(raw.z))
        } else {
            raw
        }
        drag.appliedAngles = next
        drag.didDrag = true
        doc.liveHeadsUp = formatBonePoseHud(drag.boneName, next)
        doc.liveHeadsUpNote = BONE_POSE_HUD_NOTE
        doc.poseBoneCoalesced(drag.skelId, drag.boneId, next, fastRender = true)
    }

    private fun finishBonePoseDrag(commit: Boolean, wasDrag: Boolean) {
        val drag = bonePoseDrag ?: return
        bonePoseDrag = null
        doc.liveHeadsUp = ""
        doc.liveHeadsUpNote = null
        if (!commit) {
            doc.poseBoneCoalesced(drag.skelId, drag.boneId, drag.startAngles, fastRender = false)
            doc.announce("Cancelled Pose (${drag.boneName})")
            return
        }
        if (wasDrag && drag.didDrag) {
            doc.poseBoneCoalesced(drag.skelId, drag.boneId, drag.appliedAngles, fastRender = false)
            doc.announce("Posed ${drag.boneName}")
        } else {
            doc.announce("Selected ${drag.boneName}")
        }
    }

    private fun handleUvPrimaryClick(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        val activeId = primarySelectedMeshId(doc) ?: return
        val seamAction = when (doc.state.uvPrefs.activeTool) {
            com.isycat.ditto3d.core.UvToolKind.CutSeam -> true
            com.isycat.ditto3d.core.UvToolKind.WeldSeam -> false
            else -> null
        }
        if (seamAction != null && doc.state.editContext != EditContext.Edge) {
            doc.view.setEditContext(EditContext.Edge)
        }
        val domain = doc.state.activeFeatureDomain ?: return
        pickSubElement(this, SubPickRequest(activeId, domain, normX, normY, shift, ctrl, uvSeamAction = seamAction))
    }

    private fun handleMeshEditClick(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        if (doc.modelingSession.isActive && Ditto3dModelingTool.handleViewportClick(doc, normX, normY)) {
            return
        }
        if (doc.retopoSession.active) {
            Ditto3dRetopoTool.handleViewportClick(doc, normX, normY, shift)
            return
        }
        val domain = doc.state.activeFeatureDomain
        val activeId = primarySelectedMeshId(doc)
        if (activeId != null && domain != null) {
            pickSubElement(this, SubPickRequest(activeId, domain, normX, normY, shift, ctrl))
        } else {
            doc.pickObjectByRay(normX, normY, shift, ctrl)
        }
    }

    private fun beginBrushStroke(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, paintMode: Boolean) {
        if (sculptMeshId != null) finishBrushStroke()
        val allowedIds = editableBrushMeshIds(doc)
        if (allowedIds.isEmpty()) {
            strokeClaimed = false
            return
        }
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = if (shift && !paintMode) BrushKind.Smooth else doc.activeBrush
        // Synchronously claim the press when hovering over the selected mesh so rapid drags never race classifyDrag into Orbit.
        strokeClaimed = doc.sculptCursor != null
        strokeInFlight = true
        releasePending = false
        cancelPending = false
        val gen = ++strokeGen
        pendingStroke = null
        smoothedNormX = normX
        smoothedNormY = normY
        hasSmoothedNorm = true
        doc.context.scope.launch {
            try {
                val hit = doc.raycaster.raycastScene(ray.query())?.takeIf { it.meshId in allowedIds }
                if (hit == null || strokeGen != gen || cancelPending) {
                    if (strokeGen == gen) strokeClaimed = false
                    return@launch
                }
                val targetId = hit.meshId
                sculptMeshId = targetId
                strokeClaimed = true
                strokeIsPaint = paintMode
                val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
                val hitNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
                strokeNormal = if (hitNorm.length() > NORM_EPS) hitNorm else Vec3.UNIT_Y
                strokeStartPos = hitPos
                lastDabPos = hitPos
                lastDyntopoPos = hitPos
                sculptDabIndex = 0L
                if (paintMode) {
                    applyInitialPaintDab(doc, targetId, hitPos, strokeNormal, hit.hit.triIndex)
                    return@launch
                }
                val initialDabIndex = sculptDabIndex++
                applyInitialSculptDab(doc, InitialSculptDabSpec(targetId, brush, prefs, ctrl, hitPos, strokeNormal, initialDabIndex))
            } finally {
                if (strokeGen == gen) finishInFlightStrokeStep()
            }
        }
    }

    private fun queueBrushDrag(event: ViewportDragEvent, paintMode: Boolean) {
        if (cancelPending || (sculptMeshId == null && !strokeClaimed)) return
        val lazySmooth = when {
            paintMode && doc.state.paintBrush.lazyMouse -> doc.state.paintBrush.lazySmoothing
            !paintMode && doc.state.brushPrefs.lazyMouse -> doc.state.brushPrefs.lazyMouseSmoothing
            else -> 0f
        }
        val smooth = max(Ditto3dPreferencesPages.penPrefs.strokeSmoothing, lazySmooth).coerceIn(0f, MAX_STROKE_SMOOTH)
        val nx: Float
        val ny: Float
        if (hasSmoothedNorm && smooth > MIN_SMOOTH_THRESHOLD) {
            val alpha = 1f - smooth
            smoothedNormX += (event.normX - smoothedNormX) * alpha
            smoothedNormY += (event.normY - smoothedNormY) * alpha
            nx = smoothedNormX
            ny = smoothedNormY
        } else {
            smoothedNormX = event.normX
            smoothedNormY = event.normY
            hasSmoothedNorm = true
            nx = event.normX
            ny = event.normY
        }
        pendingStroke = PendingStrokeStep(
            normX = nx,
            normY = ny,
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
        if (strokeInFlight) return
        val next = pendingStroke ?: return
        pendingStroke = null
        strokeInFlight = true
        val activeId = sculptMeshId
        if (activeId == null) {
            strokeInFlight = false
            return
        }
        val ray = doc.camera.screenRay(next.normX, next.normY, doc.viewportAspect())
        if (next.paintMode) dispatchPaint(activeId, ray, next) else dispatchSculpt(activeId, ray, next)
    }

    private fun finishInFlightStrokeStep() {
        strokeInFlight = false
        if (pendingStroke != null && sculptMeshId != null) {
            drainPendingStroke()
        } else if (releasePending) {
            releasePending = false
            strokeClaimed = false
            finishBrushStroke()
        }
    }

    private fun dispatchPaint(activeId: Long, ray: Ray3, next: PendingStrokeStep) {
        doc.context.scope.launch {
            try {
                stepPaintDrag(activeId, ray, next)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun dispatchSculpt(activeId: Long, ray: Ray3, next: PendingStrokeStep) {
        val spec = buildSculptSpec(activeId, ray, next)
        if (spec == null) {
            finishInFlightStrokeStep()
            return
        }
        doc.context.scope.launch {
            try {
                if (sculptMeshId == activeId) stepSculptDrag(spec)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun buildSculptSpec(activeId: Long, ray: Ray3, step: PendingStrokeStep): SculptSpec? {
        val prefs = doc.state.brushPrefs
        val pen = Ditto3dPreferencesPages.penPrefs
        val brush = resolveEffectiveSculptBrush(step, pen)
        val grabLike = isGrabLikeBrush(brush)
        val grabTarget = if (grabLike) {
            ViewportHandles.intersectPlane(ray.origin, ray.direction, strokeStartPos, doc.camera.facing()) ?: return null
        } else {
            null
        }
        val effectiveRadius = prefs.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        val effectiveStrength = (prefs.strength * pen.strengthMultiplier(step.pressure, step.isStylus)).coerceIn(MIN_BRUSH_STRENGTH, 1f)
        val floorStep = min(effectiveRadius * STEP_FLOOR_RATIO, MIN_STEP_DIST).coerceAtLeast(MIN_MICRO_STEP)
        val minStep = if (grabLike) {
            min(effectiveRadius * STEP_FLOOR_RATIO, GRAB_MIN_STEP).coerceAtLeast(MIN_MICRO_STEP)
        } else {
            max(effectiveRadius * prefs.strokeSpacing, floorStep)
        }
        val sym = prefs.effectiveSymmetry(doc.state.sceneSymmetry)
        val params = buildSculptParams(brush, prefs, step.ctrl, effectiveRadius, effectiveStrength, sym)
        return SculptSpec(
            activeId = activeId,
            ray = ray,
            step = step,
            prefs = prefs,
            brush = SculptStepParams(grabLike, grabTarget, effectiveRadius, minStep, sym, params),
        )
    }

    private suspend fun stepPaintDrag(activeId: Long, ray: Ray3, step: PendingStrokeStep) {
        val pen = Ditto3dPreferencesPages.penPrefs
        val brush = doc.state.paintBrush
        val effectiveRadius = brush.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        val floorDist = min(effectiveRadius * STEP_FLOOR_RATIO, MIN_STEP_DIST).coerceAtLeast(MIN_MICRO_STEP)
        val minDist = max(effectiveRadius * brush.spacing, floorDist)
        val request = PaintDragStepRequest(
            meshId = activeId,
            ray = ray.query(),
            prevDab = lastDabPos,
            minDist = minDist,
            pressure = step.pressure,
            isStylus = step.isStylus,
            isEraser = step.isEraser,
        )
        val outcome = doc.paint.stepPaintDragAndRender(request) { prev, hit, dist ->
            buildPaintRibbonPoints(brush.tool, prev, hit, dist, minDist)
        } ?: return
        val rawNorm = outcome.hitNormal.normalized()
        lastDabPos = outcome.hitPos
        if (rawNorm.length() > NORM_EPS) strokeNormal = rawNorm
        doc.sculptCursor = SculptCursorState(
            outcome.hitPos,
            strokeNormal,
            effectiveRadius,
            stroking = true,
            innerRatio = brush.falloffHardness,
        )
        doc.paint.attachTextureAfterDrag(activeId, outcome.textures, outcome.rendered)
    }

    private fun resolveEffectiveSculptBrush(step: PendingStrokeStep, pen: PenTabletPreferences): BrushKind = when {
        step.shift -> BrushKind.Smooth
        step.isEraser && pen.autoSwitchEraser -> BrushKind.Smooth
        else -> doc.activeBrush
    }

    private suspend fun stepSculptDrag(spec: SculptSpec) {
        val b = spec.brush
        val request = SculptDragRequest(
            meshId = spec.activeId,
            motion = SculptDragMotion(
                ray = spec.ray.query(),
                grabTarget = b.grabTarget,
                prevDab = lastDabPos,
                prevNorm = strokeNormal,
                prevDyntopo = lastDyntopoPos,
                minStep = b.minStep,
            ),
            brush = SculptDragBrush(
                dabIndex = sculptDabIndex,
                effectiveRadius = b.effectiveRadius,
                grabLike = b.grabLike,
                prefs = spec.prefs,
                sym = b.sym,
                params = b.params,
            ),
        )
        val outcome = doc.input.sculptDragStep(request) ?: return
        sculptDabIndex++
        lastDabPos = outcome.targetPos
        lastDyntopoPos = outcome.nextDyntopo
        strokeNormal = outcome.nextNorm
        doc.sculptCursor = SculptCursorState(
            outcome.targetPos,
            outcome.nextNorm,
            b.effectiveRadius,
            stroking = true,
            inverted = spec.step.ctrl,
            innerRatio = spec.prefs.falloffHardness,
        )
    }

    private fun finishBrushStroke() {
        strokeGen++
        val targetId = sculptMeshId ?: return
        val wasPaint = strokeIsPaint
        val label = if (wasPaint) Labels.inputPaint() else Labels.inputSculpt(brushDisplayName(doc.activeBrush))
        sculptMeshId = null
        pendingStroke = null
        doc.sculptCursor = doc.sculptCursor?.copy(stroking = false, inverted = false)
        if (wasPaint) {
            finishPaintBrushStroke(doc, targetId, label, cancelPending)
            return
        }
        finishSculptBrushStroke(doc, targetId, label, cancelPending)
    }

    internal companion object {
        const val NORM_EPS = 1e-5f
        const val NORM_SMOOTH_OLD = 0.6f
        const val NORM_SMOOTH_NEW = 0.4f
        const val MIN_STEP_DIST = 0.0005f
        const val MIN_MICRO_STEP = 1e-4f
        const val STEP_FLOOR_RATIO = 0.08f
        const val GRAB_MIN_STEP = 0.004f
        const val DYNTOPO_STEP_RATIO = 0.25f
        const val MAX_STROKE_SMOOTH = 0.85f
        const val MIN_SMOOTH_THRESHOLD = 0.01f
        const val BONE_POSE_DEG_PER_PX = 0.45f
        const val BONE_POSE_FINE_SCALE = 0.25f
        const val BONE_POSE_SNAP_DEG = 15f
        const val BONE_POSE_MAX_DEG = 180f
        const val BONE_POSE_HUD_NOTE = "Ctrl: 15° snap · Shift: fine · Esc: cancel"
    }
}

private fun clampPoseDeg(deg: Float): Float = deg.coerceIn(
    -Ditto3dInteractionController.BONE_POSE_MAX_DEG,
    Ditto3dInteractionController.BONE_POSE_MAX_DEG,
)

private fun snapPoseDeg(deg: Float): Float {
    val step = Ditto3dInteractionController.BONE_POSE_SNAP_DEG
    return clampPoseDeg(round(deg / step) * step)
}

private fun formatBonePoseHud(boneName: String, angles: Vec3): String =
    "Pose $boneName  P ${round(angles.x).toInt()}°  Y ${round(angles.y).toInt()}°  R ${round(angles.z).toInt()}°"

private data class InitialSculptDabSpec(
    val targetId: Long,
    val brush: BrushKind,
    val prefs: BrushPreferencesState,
    val ctrl: Boolean,
    val hitPos: Vec3,
    val strokeNormal: Vec3,
    val dabIndex: Long = 0L,
)

private suspend fun applyInitialPaintDab(doc: Ditto3dDocument, targetId: Long, hitPos: Vec3, strokeNormal: Vec3, triIndex: Int) {
    val tool = doc.state.paintBrush.tool
    if (tool == PaintToolKind.Clone && doc.state.paintBrush.cloneSource == null) {
        doc.paint.updateBrush { it.copy(cloneSource = hitPos) }
        doc.announce(Ditto3dStrings.paintClonePicked())
        return
    }
    val isPick = tool == PaintToolKind.Eyedropper
    val isMask = tool == PaintToolKind.MaskPaint
    doc.sculptCursor = SculptCursorState(
        hitPos,
        strokeNormal,
        doc.state.paintBrush.radius,
        stroking = true,
        innerRatio = doc.state.paintBrush.falloffHardness,
    )
    if (!isPick) doc.paint.beginPaintStroke(targetId)
    val tex = doc.paint.paintRibbon(targetId, listOf(hitPos), triIndex, recordUndo = false)
    val updatedLayers = if (isMask) doc.paint.readLayers(targetId) else null
    doc.paint.attachTexture(targetId, tex)
    if (updatedLayers != null && doc.state.activeObjectId == targetId) {
        doc.materialLayers = updatedLayers
    } else if (doc.materialLayers.isEmpty()) {
        doc.paint.syncActiveMeshLayers()
    }
}

private suspend fun applyInitialSculptDab(doc: Ditto3dDocument, spec: InitialSculptDabSpec) {
    if (spec.brush == BrushKind.Mask && !spec.prefs.maskEnabled) {
        doc.updateBrushPrefs { it.copy(maskEnabled = true) }
    }
    val sym = spec.prefs.effectiveSymmetry(doc.state.sceneSymmetry)
    val dyn = applySculptBrushDynamics(
        SculptDabInput(spec.hitPos, spec.strokeNormal, spec.prefs.radius, spec.prefs.strength, spec.dabIndex),
        spec.prefs,
    )
    val params = buildSculptParams(spec.brush, spec.prefs, spec.ctrl, radius = dyn.radius, strength = dyn.strength, sym = sym)
    doc.sculptCursor = SculptCursorState(
        spec.hitPos,
        spec.strokeNormal,
        spec.prefs.radius,
        stroking = true,
        inverted = spec.ctrl,
        innerRatio = spec.prefs.falloffHardness,
    )
    val point = DabPoint(dyn.pos.x, dyn.pos.y, dyn.pos.z, spec.strokeNormal.x, spec.strokeNormal.y, spec.strokeNormal.z)
    val refine = spec.prefs.dyntopoEnabled && allowsDynamicDetail(spec.brush)
    val detail = if (refine) DyntopoRefineSpec(point, dyn.radius, spec.prefs.dyntopoDetailSize, sym) else null
    doc.input.sculpt(
        spec.targetId,
        SculptStep(point, params, sym.origin, spec.prefs.falloffHardness, spec.prefs.strokeSpacing, detail?.refinements().orEmpty(), null),
    )
}

private fun finishPaintBrushStroke(doc: Ditto3dDocument, targetId: Long, label: String, cancelled: Boolean) {
    if (doc.state.paintBrush.tool == PaintToolKind.Eyedropper) return
    doc.context.scope.launch {
        val (recorded, strokes) = doc.paint.endPaintStroke(targetId)
        if (recorded && cancelled) {
            doc.paint.editLayer(targetId, LayerEdit.Undo)
            return@launch
        }
        if (recorded) {
            doc.textureRevision++
            doc.paint.recordPaintEdit(targetId, label)
        }
        if (strokes != null && doc.paintStrokeCount != strokes) {
            doc.paintStrokeCount = strokes
        }
        doc.studio.refreshUvPreview()
    }
}

private fun finishSculptBrushStroke(doc: Ditto3dDocument, targetId: Long, label: String, cancelled: Boolean) {
    doc.context.scope.launch {
        doc.input.endStroke(targetId)
        if (cancelled) doc.primitives.stepHistory(targetId, forward = false)
        doc.refreshGeometryAfterEdit(targetId)
        if (!cancelled) doc.recordGeometryEdit(targetId, label)
    }
}

private const val MAX_PAINT_RIBBON_STEPS = 128
private const val PICK_NDC_DIST = 0.08f

private fun buildPaintRibbonPoints(tool: PaintToolKind, prevDab: Vec3, hitPos: Vec3, dist: Float, minDist: Float): List<Vec3> {
    val ribbonTools = setOf(
        PaintToolKind.Brush,
        PaintToolKind.Eraser,
        PaintToolKind.MaskPaint,
        PaintToolKind.Smudge,
        PaintToolKind.Clone,
        PaintToolKind.Stencil,
    )
    val ribbonSteps = if (tool in ribbonTools) {
        (dist / minDist).toInt().coerceIn(1, MAX_PAINT_RIBBON_STEPS)
    } else {
        1
    }
    val pts = ArrayList<Vec3>(ribbonSteps)
    for (s in 1..ribbonSteps) {
        val t = s.toFloat() / ribbonSteps.toFloat()
        pts.add(
            Vec3(
                prevDab.x + (hitPos.x - prevDab.x) * t,
                prevDab.y + (hitPos.y - prevDab.y) * t,
                prevDab.z + (hitPos.z - prevDab.z) * t,
            ),
        )
    }
    return pts
}
private const val MIN_DYNTOPO_DETAIL = 0.015f
private const val MAX_DYNTOPO_DETAIL = 0.60f

private fun primarySelectedMeshId(doc: Ditto3dDocument): Long? =
    doc.state.activeObjectId?.takeIf { it in doc.state.selectedIds && doc.state.objectById(it)?.isMesh == true }
        ?: doc.state.selectedMeshIds.firstOrNull()

internal fun smoothSculptNormal(prevNorm: Vec3, rawHitNormal: Vec3): Vec3 {
    val rawNorm = rawHitNormal.normalized()
    return if (rawNorm.length() > Ditto3dInteractionController.NORM_EPS) {
        (prevNorm * Ditto3dInteractionController.NORM_SMOOTH_OLD + rawNorm * Ditto3dInteractionController.NORM_SMOOTH_NEW).normalized()
    } else {
        prevNorm
    }
}

internal fun buildFusedSculptStep(request: SculptDragRequest, targetPos: Vec3, nextNorm: Vec3): Pair<SculptStep, Vec3> {
    val motion = request.motion
    val b = request.brush
    val dyn = applySculptBrushDynamics(
        SculptDabInput(targetPos, nextNorm, b.effectiveRadius, b.params.strength, b.dabIndex),
        b.prefs,
    )
    val dabPt = DabPoint(dyn.pos.x, dyn.pos.y, dyn.pos.z, nextNorm.x, nextNorm.y, nextNorm.z)
    val dabParams = b.params.copy(radius = dyn.radius, strength = dyn.strength)
    val allowDyntopo = b.prefs.dyntopoEnabled && allowsDynamicDetail(dabParams.kind)
    val dynStep = max(b.effectiveRadius * Ditto3dInteractionController.DYNTOPO_STEP_RATIO, b.prefs.dyntopoDetailSize)
    val refine = allowDyntopo && (targetPos - motion.prevDyntopo).length() >= dynStep
    val nextDyn = if (refine) targetPos else motion.prevDyntopo
    val detail = if (refine) DyntopoRefineSpec(dabPt, dyn.radius, b.prefs.dyntopoDetailSize, b.sym) else null
    val rake = if (b.grabLike || dabParams.kind == BrushKind.Mask) {
        null
    } else {
        topologyRake(b.prefs.topologyRake, RakeStrokeSpec(motion.prevDab, targetPos, b.effectiveRadius))
    }
    val step = SculptStep(dabPt, dabParams, b.sym.origin, null, b.prefs.strokeSpacing, detail?.refinements().orEmpty(), rake)
    return step to nextDyn
}

private fun allowsDynamicDetail(brush: BrushKind): Boolean =
    supportsDynamicDetail(brush) && brush != BrushKind.Simplify && brush != BrushKind.Mask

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
    sym: SymmetrySettings = SymmetrySettings(),
): BrushDabParams = BrushDabParams(
    kind = brush,
    falloff = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
    radius = radius,
    strength = strength.coerceIn(MIN_BRUSH_STRENGTH, 1.0f),
    invert = if (brush == BrushKind.Mask) ctrl xor prefs.maskErase else ctrl,
    symmetryMask = sym.axisMask,
    secondary = if (brush == BrushKind.Simplify) prefs.dyntopoDetailSize else 0f,
    radialX = if (sym.radialAxis == 0) sym.effectiveRadialCount else 1,
    radialY = if (sym.radialAxis == 1) sym.effectiveRadialCount else 1,
    radialZ = if (sym.radialAxis == 2) sym.effectiveRadialCount else 1,
)

private data class DyntopoRefineSpec(val dabPt: DabPoint, val radius: Float, val detailSize: Float, val sym: SymmetrySettings)

private fun DyntopoRefineSpec.refinements(): List<Refinement> = buildList {
    val spec = this@refinements
    val detail = spec.detailSize.coerceIn(MIN_DYNTOPO_DETAIL, MAX_DYNTOPO_DETAIL)
    val sym = spec.sym
    val dabPt = spec.dabPt
    val radCount = sym.effectiveRadialCount
    val signTriples = buildSymSignTriples(sym.axisMask)
    for (ri in 0 until radCount) {
        val (rx, ry, rz) = rotateAroundSymAxis(dabPt, sym, ri, radCount)
        for ((sx, sy, sz) in signTriples) {
            val pt = DabPoint(
                cx = sym.origin.x + rx * sx,
                cy = sym.origin.y + ry * sy,
                cz = sym.origin.z + rz * sz,
                nx = dabPt.nx * sx,
                ny = dabPt.ny * sy,
                nz = dabPt.nz * sz,
            )
            add(Refinement(pt, spec.radius, detail))
        }
    }
}

private fun buildSymSignTriples(axisMask: Int): List<Triple<Float, Float, Float>> {
    val sxList = if (axisMask and 1 != 0) listOf(1f, -1f) else listOf(1f)
    val syList = if (axisMask and 2 != 0) listOf(1f, -1f) else listOf(1f)
    val szList = if (axisMask and 4 != 0) listOf(1f, -1f) else listOf(1f)
    return sxList.flatMap { sx -> syList.flatMap { sy -> szList.map { sz -> Triple(sx, sy, sz) } } }
}

private fun rotateAroundSymAxis(dabPt: DabPoint, sym: SymmetrySettings, ri: Int, radCount: Int): Triple<Float, Float, Float> {
    val ang = ri * (2.0 * kotlin.math.PI / radCount.toDouble())
    val ca = kotlin.math.cos(ang).toFloat()
    val sa = kotlin.math.sin(ang).toFloat()
    val relX = dabPt.cx - sym.origin.x
    val relY = dabPt.cy - sym.origin.y
    val relZ = dabPt.cz - sym.origin.z
    return when (sym.radialAxis) {
        0 -> Triple(relX, relY * ca - relZ * sa, relY * sa + relZ * ca)
        2 -> Triple(relX * ca - relY * sa, relX * sa + relY * ca, relZ)
        else -> Triple(relX * ca + relZ * sa, relY, -relX * sa + relZ * ca)
    }
}

private suspend fun applySubPick(controller: Ditto3dInteractionController, spec: SubPickSpec, idx: Int) {
    val snap = controller.doc.state
    if (spec.meshId !in snap.selectedIds || snap.activeFeatureDomain != spec.domain) return
    val wasSelected = spec.ctrl && idx >= 0 && controller.doc.input.isSelected(spec.meshId, spec.domain, idx)
    val keepExisting = spec.ctrl || spec.shift
    for (d in SelectionDomain.entries) {
        if (!keepExisting || d != spec.domain) controller.doc.primitives.clearSelection(spec.meshId, d)
    }
    if (idx < 0) {
        if (!keepExisting) controller.lastSubPickAnchor = null
    } else {
        applySubPickSelection(controller, spec, idx, wasSelected)
    }
    controller.doc.enforceKernelSelectionInvariant()
}

private suspend fun applySubPickSelection(controller: Ditto3dInteractionController, spec: SubPickSpec, idx: Int, wasSelected: Boolean) {
    val scene = controller.doc.input
    when {
        spec.ctrl -> {
            val selectNow = !wasSelected
            scene.setSelected(spec.meshId, spec.domain, idx, selectNow)
            if (selectNow) controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        spec.shift -> {
            val anchor = controller.lastSubPickAnchor
            val chained = if (anchor != null && anchor.canChainTo(spec.meshId, spec.domain, idx)) {
                scene.selectShortestPath(spec.meshId, spec.domain, anchor.index, idx)
            } else {
                0
            }
            if (chained <= 0) scene.setSelected(spec.meshId, spec.domain, idx, true)
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        else -> {
            scene.setSelected(spec.meshId, spec.domain, idx, true)
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
    }
}

private data class SubPickRequest(
    val meshId: Long,
    val domain: SelectionDomain,
    val normX: Float,
    val normY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
    val uvSeamAction: Boolean? = null,
)

private fun pickSubElement(controller: Ditto3dInteractionController, req: SubPickRequest) {
    val doc = controller.doc
    val cam = doc.camera
    val aspect = doc.viewportAspect()
    val ndcX = req.normX * 2f - 1f
    val ndcY = 1f - req.normY * 2f
    val vp = cam.viewProjectionMatrix(aspect)
    val ray = cam.screenRay(req.normX, req.normY, aspect)
    doc.context.scope.launch {
        if (req.meshId !in doc.state.selectedIds || doc.state.activeFeatureDomain != req.domain) return@launch
        doc.primitives.setMode(req.meshId, MeshMode.Edit)
        val idx = if (req.domain == SelectionDomain.Face) {
            doc.raycaster.raycastScene(
                ray.query(),
            )?.takeIf { it.meshId == req.meshId }?.hit?.faceIndex ?: -1
        } else {
            doc.input.pickElementNdc(req.meshId, ElementPick(vp, ndcX, ndcY, PICK_NDC_DIST, edge = req.domain == SelectionDomain.Edge))
        }
        applySubPick(controller, SubPickSpec(req.meshId, req.domain, req.shift, req.ctrl), idx)
        if (idx >= 0 && req.uvSeamAction != null) {
            doc.primitives.uv.markSelectedSeams(req.meshId, seam = req.uvSeamAction)
            val syncedPaint = if (!req.uvSeamAction) doc.syncPaintAfterUvChange(req.meshId) else false
            val label = if (req.uvSeamAction) {
                com.isycat.ditto3d.i18n.Ditto3dStrings.uvMarkSeam()
            } else {
                com.isycat.ditto3d.i18n.Ditto3dStrings.uvClearSeam()
            }
            doc.recordGeometryEdit(req.meshId, label, coupledPaint = syncedPaint)
            doc.announce(label)
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
        doc.requestRender()
    }
}

private const val MIN_LASSO_FLOATS = 6
private const val MIN_POLY_VERTS = 3

internal fun Ditto3dInteractionController.clearSubPickAnchor() {
    lastSubPickAnchor = null
}

internal fun Ditto3dInteractionController.selectObjectWithModifiers(id: Long, shift: Boolean, ctrl: Boolean) =
    doc.selectObjectWithModifiers(id, shift, ctrl)

internal fun Ditto3dInteractionController.boxSelect(rect: BoxSelectRect) = performBoxSelect(doc, rect)

internal fun Ditto3dInteractionController.circleSelect(spec: CircleSelectSpec) = performCircleSelect(doc, spec)

internal fun Ditto3dInteractionController.lassoSelect(polyNormXY: FloatArray, shift: Boolean, ctrl: Boolean) =
    performLassoSelect(doc, polyNormXY, shift, ctrl)

private fun performBoxSelect(doc: Ditto3dDocument, rect: BoxSelectRect) {
    if (doc.state.macroMode != MacroMode.Model && doc.state.macroMode != MacroMode.Uv) return
    val minNx = min(rect.startX, rect.endX)
    val maxNx = max(rect.startX, rect.endX)
    val minNy = min(rect.startY, rect.endY)
    val maxNy = max(rect.startY, rect.endY)
    val op = selectionOpOf(rect.shift, rect.ctrl)
    val domain = doc.state.activeFeatureDomain
    val selectedMeshes = doc.state.selectedMeshIds
    if (selectedMeshes.isNotEmpty() && domain != null) {
        val vp = doc.camera.viewProjectionMatrix(doc.viewportAspect())
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = BoxSelectQuery(vp, domain, minNx * 2f - 1f, 1f - maxNy * 2f, maxNx * 2f - 1f, 1f - minNy * 2f, op, xray)
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain) return@launch
            with(doc.input) {
                for (id in doc.state.selectedMeshIds) {
                    doc.primitives.setMode(id, MeshMode.Edit)
                    selectBoxNdc(id, query)
                }
            }
            doc.enforceKernelSelectionInvariant()
            if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
            doc.requestRender()
        }
        return
    }
    if (doc.state.macroMode == MacroMode.Uv) return
    selectObjectsByScreenPredicate(doc, op) { nx, ny -> nx in minNx..maxNx && ny in minNy..maxNy }
}

private fun performCircleSelect(doc: Ditto3dDocument, spec: CircleSelectSpec) {
    if (doc.state.macroMode != MacroMode.Model) return
    val op = if (spec.ctrl) SelectionOp.Subtract else SelectionOp.Add
    val domain = doc.state.activeFeatureDomain
    val selectedMeshes = doc.state.selectedMeshIds
    val aspect = doc.viewportAspect()
    val cx = spec.normX * 2f - 1f
    val cy = 1f - spec.normY * 2f
    if (selectedMeshes.isNotEmpty() && domain != null) {
        val vp = doc.camera.viewProjectionMatrix(aspect)
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = CircleSelectQuery(vp, domain, cx, cy, spec.radiusNdc, aspect, op, xray)
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain) return@launch
            with(doc.input) {
                for (id in doc.state.selectedMeshIds) {
                    doc.primitives.setMode(id, MeshMode.Edit)
                    selectCircleNdc(id, query)
                }
            }
            doc.enforceKernelSelectionInvariant()
            doc.requestRender()
        }
        return
    }
    val r2 = spec.radiusNdc * spec.radiusNdc
    selectObjectsByScreenPredicate(doc, if (spec.shift || !spec.ctrl) op else SelectionOp.Subtract) { nx, ny ->
        val dx = (nx * 2f - 1f - cx) * aspect
        val dy = (1f - ny * 2f) - cy
        dx * dx + dy * dy <= r2
    }
}

private fun performLassoSelect(doc: Ditto3dDocument, polyNormXY: FloatArray, shift: Boolean, ctrl: Boolean) {
    if (doc.state.macroMode != MacroMode.Model || polyNormXY.size < MIN_LASSO_FLOATS) return
    val op = selectionOpOf(shift, ctrl)
    val polyNdc = FloatArray(polyNormXY.size)
    var i = 0
    while (i + 1 < polyNormXY.size) {
        polyNdc[i] = polyNormXY[i] * 2f - 1f
        polyNdc[i + 1] = 1f - polyNormXY[i + 1] * 2f
        i += 2
    }
    val domain = doc.state.activeFeatureDomain
    val selectedMeshes = doc.state.selectedMeshIds
    if (selectedMeshes.isNotEmpty() && domain != null) {
        val vp = doc.camera.viewProjectionMatrix(doc.viewportAspect())
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = LassoSelectQuery(vp, domain, polyNdc, op, xray)
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain) return@launch
            with(doc.input) {
                for (id in doc.state.selectedMeshIds) {
                    doc.primitives.setMode(id, MeshMode.Edit)
                    selectLassoNdc(id, query)
                }
            }
            doc.enforceKernelSelectionInvariant()
            doc.requestRender()
        }
        return
    }
    selectObjectsByScreenPredicate(doc, op) { nx, ny -> pointInPolyNorm(nx, ny, polyNormXY) }
}

private fun selectionOpOf(shift: Boolean, ctrl: Boolean): SelectionOp = when {
    ctrl -> SelectionOp.Subtract
    shift -> SelectionOp.Add
    else -> SelectionOp.Replace
}

private fun selectObjectsByScreenPredicate(doc: Ditto3dDocument, op: SelectionOp, pred: (Float, Float) -> Boolean) {
    val cam = doc.camera
    val w = doc.viewportWidthPx().coerceAtLeast(1)
    val h = doc.viewportHeightPx().coerceAtLeast(1)
    val invW = 1f / w.toFloat()
    val invH = 1f / h.toFloat()
    val hitIds = doc.state.order.filter { id ->
        val obj = doc.state.objectById(id) ?: return@filter false
        if (!obj.visible) return@filter false
        val b = obj.bounds
        val samplePts = listOf(
            b.center,
            Vec3(b.min.x, b.min.y, b.min.z),
            Vec3(b.max.x, b.min.y, b.min.z),
            Vec3(b.min.x, b.max.y, b.min.z),
            Vec3(b.max.x, b.max.y, b.min.z),
            Vec3(b.min.x, b.min.y, b.max.z),
            Vec3(b.max.x, b.min.y, b.max.z),
            Vec3(b.min.x, b.max.y, b.max.z),
            Vec3(b.max.x, b.max.y, b.max.z),
        )
        samplePts.any { pt ->
            val px = cam.projectToPixel(pt, w, h) ?: return@any false
            pred(px.first * invW, px.second * invH)
        }
    }.toSet()
    val prev = doc.state.selectedIds
    val next = when (op) {
        SelectionOp.Replace -> hitIds
        SelectionOp.Add -> prev + hitIds
        SelectionOp.Subtract -> prev - hitIds
    }
    doc.state = doc.state.withSelection(next)
    doc.navigation.recordCurrent()
    doc.requestRender()
}

private fun pointInPolyNorm(x: Float, y: Float, poly: FloatArray): Boolean {
    val n = poly.size / 2
    if (n < MIN_POLY_VERTS) return false
    var inside = false
    var j = n - 1
    for (i in 0 until n) {
        val xi = poly[i * 2]
        val yi = poly[i * 2 + 1]
        val xj = poly[j * 2]
        val yj = poly[j * 2 + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) {
            inside = !inside
        }
        j = i
    }
    return inside
}

private class RakeStrokeSpec(val prevDab: Vec3, val targetPos: Vec3, val radius: Float)

private fun topologyRake(strength: Float, rake: RakeStrokeSpec): TopologyRakeParams? {
    if (strength <= RAKE_STRENGTH_EPS) return null
    val move = rake.targetPos - rake.prevDab
    return TopologyRakeParams(rake.targetPos.x, rake.targetPos.y, rake.targetPos.z, move.x, move.y, move.z, rake.radius, strength)
}

private const val RAKE_STRENGTH_EPS = 0.001f
private const val NO_EDITABLE_MESH = -1L
private const val MULTI_EDITABLE_MESH = -2L

private fun editableBrushMeshIds(doc: Ditto3dDocument): Set<Long> = doc.state.selectedIds.filterTo(HashSet()) { id ->
    val obj = doc.state.objectById(id)
    obj?.isMesh == true && obj.visible && !obj.locked
}

private fun singleEditableBrushMeshId(doc: Ditto3dDocument): Long {
    val snap = doc.state
    var found = NO_EDITABLE_MESH
    for (id in snap.selectedIds) {
        val obj = snap.objectById(id)
        if (obj?.isMesh == true && obj.visible && !obj.locked) {
            if (found != NO_EDITABLE_MESH) return MULTI_EDITABLE_MESH
            found = id
        }
    }
    return found
}
