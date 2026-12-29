package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.ScreenProjector
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.TopologyRakeParams
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource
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

internal fun Ray3.query() = RayQuery(origin.x, origin.y, origin.z, direction.x, direction.y, direction.z)

private data class SubPickSpec(val meshId: Long, val domain: SelectionDomain, val shift: Boolean, val ctrl: Boolean)

private data class PendingStrokeStep(
    val normX: Float,
    val normY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
    val paintMode: Boolean,
    val pen: PaintPen,
)

private fun Ditto3dDocument.paintSample(step: PendingStrokeStep): PaintSample {
    val brush = state.paintBrush
    val radius = brush.radius * Ditto3dPreferencesPages.penPrefs.radiusMultiplier(step.pen.pressure, step.pen.isStylus)
    val floorDist = min(
        radius * Ditto3dInteractionController.STEP_FLOOR_RATIO,
        Ditto3dInteractionController.MIN_STEP_DIST,
    ).coerceAtLeast(Ditto3dInteractionController.MIN_MICRO_STEP)
    return PaintSample(
        ray = camera.screenRay(step.normX, step.normY, viewportAspect()).query(),
        pen = step.pen,
        radius = radius,
        spacing = max(radius * brush.spacing, floorDist),
    )
}

private class HoverRaySpec(
    val at: PlaceInView,
    val gen: Long,
    val singleId: Long?,
    val allowedIds: Set<Long>,
    val radius: Float,
    val innerRatio: Float,
) {
    val query: RayQuery = at.query()
}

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
    internal val sculptSetup = SculptStrokeSetup(doc)
    private var sculptDabIndex: Long = 0L
    private val smoother = StrokeSmoother()
    private val clockStart = TimeSource.Monotonic.markNow()

    /** The time that paces stroke smoothing, which a test sets. */
    internal var nowNanos: () -> Long = { clockStart.elapsedNow().inWholeNanoseconds }
    private var strokePath: PaintPathEnd? = null
    private var strokeIsPaint: Boolean = false

    /** What the stroke under way paints on, while it paints. */
    private var strokeSet: PaintSet? = null

    // Only the document scope changes these slots. The worker receives immutable queries.
    private var strokeInFlight = false
    private var strokeGen = 0L

    /** Where the stroke goes next. Painting takes them all in one step; sculpting only needs the last. */
    private val pendingSteps = ArrayDeque<PendingStrokeStep>()
    private var lastStep: PendingStrokeStep? = null
    private var hoverInFlight = false
    private var hoverGen = 0L
    private var pendingHover: Pair<Float, Float>? = null
    val emptySpace = EmptySpace()
    private var releasePending = false
    private var cancelPending = false
    private val bonePose = BonePoseDrag(doc)

    private val heldInput = HeldBrushInput()

    /** Whether the kernel still has something to do for a brush stroke, also after its release. */
    private val strokeRuns: Boolean get() = strokeInFlight || sculptMeshId != null

    internal val isInteractiveDragActive: Boolean
        get() = isStrokeOrPoseActive() || strokeInFlight || !heldInput.isEmpty

    internal var lastSubPickAnchor: SubPickAnchor?
        get() = doc.lastSubPickAnchor
        set(value) {
            doc.lastSubPickAnchor = value
        }

    fun clearHoverCursor() {
        hoverGen++
        pendingHover = null
        emptySpace.forget()
        doc.sculptCursor = null
        doc.gizmoLitPart = null
    }

    fun isPrimaryToolDragActive(): Boolean = isStrokeOrPoseActive() || gizmo.isActive || !heldInput.isEmpty

    fun onHover(normX: Float, normY: Float) {
        if (sculptMeshId != null || strokeClaimed || bonePose.isActive) return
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
        if (doc.rigMeshIds(skelId).isEmpty()) {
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
            doc.rigMeshIds().toSet()
        } else {
            editableBrushMeshIds(doc)
        }
        val singleId = allowedIds.singleOrNull()
        val at = PlaceInView(doc, next.first, next.second)
        doc.context.scope.launch {
            try {
                if (canUpdateHover(gen)) {
                    applyHoverRaycast(HoverRaySpec(at, gen, singleId, allowedIds, radius, innerRatio))
                }
            } finally {
                hoverInFlight = false
                if (pendingHover != null) drainHoverRaycast()
            }
        }
    }

    private fun isStrokeOrPoseActive(): Boolean = sculptMeshId != null || strokeClaimed || bonePose.isActive

    private fun canUpdateHover(gen: Long): Boolean = !isStrokeOrPoseActive() && gen == hoverGen

    private suspend fun applyHoverRaycast(spec: HoverRaySpec) {
        val (meshId, hit) = if (spec.singleId != null) {
            spec.singleId to doc.input.raycastMesh(spec.singleId, spec.query)
        } else {
            doc.raycaster.raycastScene(spec.query)?.takeIf { it.meshId in spec.allowedIds }.let { it?.meshId to it?.hit }
        }
        if (!canUpdateHover(spec.gen)) return
        emptySpace.hovered(spec.at, nothing = hit == null)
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
        if (meshId != null && hit != null) doc.faceGroupLight.followBrush(meshId, hit.triIndex) { canUpdateHover(spec.gen) }
    }

    fun onHoverExit() {
        hoverGen++
        pendingHover = null
        emptySpace.forget()
        doc.gizmoLitPart = null
        camera.lastHoverHit = null
        if (doc.sculptCursor != null && sculptMeshId == null) {
            doc.sculptCursor = null
        }
    }

    fun onPrimaryPress(press: ViewportPressEvent) {
        emptySpace.beginPress()
        if (press.alt || doc.measureSession.active) return
        val normX = press.normX
        val normY = press.normY
        val shift = press.shift
        val ctrl = press.ctrl
        if (doc.state.macroMode == MacroMode.Rig) {
            handleRigPrimaryPress(normX, normY, shift, ctrl)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> takeBrushInput(BrushInput.Press(press, paintMode = false, nowNanos()))
            ModelToolMode.Paint -> takeBrushInput(BrushInput.Press(press, paintMode = true, nowNanos()))
            ModelToolMode.MeshEdit -> if (doc.state.gizmoMode != GizmoMode.Select) gizmo.beginDrag(normX, normY)
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.measureSession.active) return
        if (doc.state.macroMode == MacroMode.Rig) {
            handleRigPrimaryDrag(event)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> takeBrushInput(BrushInput.Drag(event, paintMode = false, nowNanos()))
            ModelToolMode.Paint -> takeBrushInput(BrushInput.Drag(event, paintMode = true, nowNanos()))
            ModelToolMode.MeshEdit -> if (gizmo.isActive) gizmo.continueDrag(event)
        }
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        val release = BrushInput.Release(wasDrag)
        if (heldInput.hold(release, strokeRuns)) return
        strokeClaimed = false
        if (bonePose.isActive) {
            bonePose.finish(commit = true, wasDrag = wasDrag)
            return
        }
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            Ditto3dRigWeightOps.endWeightStroke(doc)
            doc.sculptCursor = doc.sculptCursor?.copy(stroking = false)
            doc.requestRender()
            return
        }
        applyBrushInput(release)
        if (gizmo.isActive) gizmo.finishDrag(commit = wasDrag)
    }

    /** Draws with a brush. A stroke that begins before the last one is done in the kernel waits for it. */
    private fun takeBrushInput(input: BrushInput) {
        // A press while the button counts as down means that its release got lost.
        val releaseLost = heldInput.isEmpty && strokeRuns && !releasePending
        if (input is BrushInput.Press && releaseLost) endBrushStroke()
        if (!heldInput.hold(input, strokeRuns)) applyBrushInput(input)
    }

    private fun applyBrushInput(input: BrushInput) {
        when (input) {
            is BrushInput.Press -> beginBrushStroke(input)
            is BrushInput.Drag -> queueBrushDrag(input)
            is BrushInput.Release -> {
                strokeClaimed = false
                if (input.wasDrag) queueStrokeEnd()
                endBrushStroke()
            }
        }
    }

    private fun endBrushStroke() {
        if (strokeInFlight) {
            releasePending = true
        } else if (sculptMeshId != null) {
            finishBrushStroke()
        }
    }

    private fun applyHeldInput() {
        while (true) applyBrushInput(heldInput.next(strokeRuns) ?: return)
    }

    fun cancelActiveDrag(): Boolean = when {
        bonePose.isActive -> true.also { bonePose.finish(commit = false, wasDrag = true) }
        gizmo.isActive -> true.also { gizmo.finishDrag(commit = false, cancelled = true) }
        heldInput.dropLast() -> true
        sculptMeshId != null || strokeClaimed -> true.also {
            strokeClaimed = false
            pendingSteps.clear()
            cancelPending = true
            Ditto3dRigWeightOps.endWeightStroke(doc, cancelled = true)
            if (strokeInFlight) releasePending = true else finishBrushStroke()
        }
        else -> false
    }

    fun onPrimaryClick(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        if (doc.measureSession.active) {
            Ditto3dMeasureTool.pickAt(doc, normX, normY)
            return
        }
        if (doc.clickInOperation(normX, normY) { handleMeshEditClick(normX, normY, shift, ctrl) }) return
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
        bonePose.begin(normX, normY)
    }

    private fun handleRigPrimaryDrag(event: ViewportDragEvent) {
        if (doc.rigSubMode == RigSubMode.WeightPaint) {
            // Escape gives the stroke up, and so does a press that picked a bone.
            if (!strokeClaimed) return
            Ditto3dRigWeightOps.paintWeightAtScreen(doc, event.normX, event.normY, invert = event.ctrl)
            return
        }
        bonePose.drag(event)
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
        if (doc.constructionTool != null) {
            ConstructionTool.pickAt(doc, normX, normY)
            return
        }
        if (doc.modelingSession.isActive && Ditto3dModelingTool.handleViewportClick(doc, normX, normY)) {
            return
        }
        if (doc.retopoSession.isActive) {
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

    private fun beginBrushStroke(input: BrushInput.Press) {
        val press = input.event
        val allowedIds = editableBrushMeshIds(doc)
        if (allowedIds.isEmpty()) {
            strokeClaimed = false
            return
        }
        val ray = doc.camera.screenRay(press.normX, press.normY, doc.viewportAspect())
        val pen = PaintPen(press.pressure, press.isStylus, press.isEraser)
        val prefs = doc.sculptPrefs().underPen(pen)
        val brush = effectiveSculptBrush(press.shift, pen)
        // Until the kernel has said what is there, the drag is a stroke, or a quick one would turn the view.
        strokeClaimed = !emptySpace.isKnownAt(PlaceInView(doc, press.normX, press.normY))
        strokeInFlight = true
        releasePending = false
        cancelPending = false
        val gen = ++strokeGen
        pendingSteps.clear()
        lastStep = null
        smoother.begin(PenPoint(press.normX, press.normY, press.pressure), input.nanos)
        doc.context.scope.launch {
            try {
                val pressed = pressedSurface(ray.query(), allowedIds, input.paintMode)
                if (pressed == null || strokeGen != gen || cancelPending) {
                    if (strokeGen == gen) {
                        strokeClaimed = false
                        if (pressed == null && !cancelPending && heldInput.isEmpty) emptySpace.foundNothing()
                    }
                    return@launch
                }
                val (targetId, hit, set) = pressed
                sculptMeshId = targetId
                strokeSet = set
                strokeClaimed = true
                strokeIsPaint = input.paintMode
                val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
                val hitNorm = Vec3(hit.normX, hit.normY, hit.normZ).normalized()
                strokeNormal = if (hitNorm.length() > NORM_EPS) hitNorm else Vec3.UNIT_Y
                strokeStartPos = hitPos
                lastDabPos = hitPos
                lastDyntopoPos = hitPos
                sculptDabIndex = 0L
                if (set != null) {
                    val start = doc.paintSample(PendingStrokeStep(press.normX, press.normY, press.shift, press.ctrl, paintMode = true, pen))
                    strokePath = applyInitialPaintDab(doc, set, hit, strokeNormal, start)
                    return@launch
                }
                val initialDabIndex = sculptDabIndex++
                applyInitialSculptDab(doc, InitialSculptDabSpec(targetId, brush, prefs, press.ctrl, hitPos, strokeNormal, initialDabIndex))
                doc.lightGroupUnder(ray.query(), targetId)
            } finally {
                if (strokeGen == gen) finishInFlightStrokeStep()
            }
        }
    }

    private fun queueBrushDrag(input: BrushInput.Drag) {
        val event = input.event
        val paintMode = input.paintMode
        if (cancelPending || (sculptMeshId == null && !strokeClaimed)) return
        val lazySmooth = when {
            paintMode && doc.state.paintBrush.lazyMouse -> doc.state.paintBrush.lazySmoothing
            !paintMode && doc.state.brushPrefs.lazyMouse -> doc.state.brushPrefs.lazyMouseSmoothing
            else -> 0f
        }
        val smooth = max(Ditto3dPreferencesPages.penPrefs.strokeSmoothing, lazySmooth).coerceIn(0f, MAX_STROKE_SMOOTH)
        val passed = event.path + PenPoint(event.normX, event.normY, event.pressure)
        for (point in smoother.follow(passed, smooth, input.nanos)) {
            val pen = PaintPen(point.pressure, event.isStylus, event.isEraser)
            addPendingStep(PendingStrokeStep(point.x, point.y, event.shift, event.ctrl, paintMode, pen))
        }
        drainPendingStroke()
    }

    private fun addPendingStep(step: PendingStrokeStep) {
        if (!step.paintMode) {
            pendingSteps.clear()
        } else if (pendingSteps.size >= MAX_PENDING_STEPS) {
            // The kernel is far behind: keep the way the stroke took, in half the detail.
            val thinned = pendingSteps.filterIndexed { i, _ -> i % 2 == 1 }
            pendingSteps.clear()
            pendingSteps.addAll(thinned)
        }
        pendingSteps.addLast(step)
        lastStep = step
    }

    /** Takes a painted stroke the rest of the way to where the pen was lifted, which smoothing left it short of. */
    private fun queueStrokeEnd() {
        val last = lastStep?.takeIf { it.paintMode } ?: return
        val strokeRuns = sculptMeshId != null || strokeInFlight
        if (!strokeRuns || cancelPending || doc.state.paintBrush.lazyMouse) return
        val end = smoother.catchUp() ?: return
        addPendingStep(last.copy(normX = end.x, normY = end.y))
        drainPendingStroke()
    }

    private fun drainPendingStroke() {
        if (strokeInFlight || pendingSteps.isEmpty()) return
        val activeId = sculptMeshId
        if (activeId == null) {
            pendingSteps.clear()
            return
        }
        val steps = pendingSteps.toList()
        pendingSteps.clear()
        strokeInFlight = true
        val last = steps.last()
        if (last.paintMode) {
            dispatchPaint(strokeSet ?: doc.paintSet(activeId), steps.map { doc.paintSample(it) })
        } else {
            dispatchSculpt(activeId, doc.camera.screenRay(last.normX, last.normY, doc.viewportAspect()), last)
        }
    }

    private fun finishInFlightStrokeStep() {
        strokeInFlight = false
        if (pendingSteps.isNotEmpty() && sculptMeshId != null) {
            drainPendingStroke()
            return
        }
        if (releasePending) {
            releasePending = false
            strokeClaimed = false
            finishBrushStroke()
        }
        applyHeldInput()
    }

    private fun dispatchPaint(set: PaintSet, samples: List<PaintSample>) {
        doc.context.scope.launch {
            try {
                stepPaintDrag(set, samples)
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
                if (sculptMeshId == activeId && doc.history.inGesture) stepSculptDrag(spec)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun buildSculptSpec(activeId: Long, ray: Ray3, step: PendingStrokeStep): SculptSpec? {
        val prefs = doc.sculptPrefs()
        val underPen = prefs.underPen(step.pen)
        val brush = effectiveSculptBrush(step.shift, step.pen)
        val grabLike = isGrabLikeBrush(brush)
        val grabTarget = if (grabLike) {
            ViewportHandles.intersectPlane(ray.origin, ray.direction, strokeStartPos, doc.camera.facing()) ?: return null
        } else {
            null
        }
        val effectiveRadius = underPen.radius
        val effectiveStrength = underPen.strength
        val floorStep = min(effectiveRadius * STEP_FLOOR_RATIO, MIN_STEP_DIST).coerceAtLeast(MIN_MICRO_STEP)
        val minStep = if (grabLike) {
            min(effectiveRadius * STEP_FLOOR_RATIO, GRAB_MIN_STEP).coerceAtLeast(MIN_MICRO_STEP)
        } else {
            max(effectiveRadius * prefs.strokeSpacing, floorStep)
        }
        val sym = prefs.effectiveSymmetry(doc.state.sceneSymmetry)
        val params = buildSculptParams(brush, prefs, step.ctrl, effectiveRadius, effectiveStrength, sym, sculptSetup.faceGroup)
        return SculptSpec(
            activeId = activeId,
            ray = ray,
            step = step,
            prefs = prefs,
            brush = SculptStepParams(grabLike, grabTarget, effectiveRadius, minStep, sym, params),
        )
    }

    /** Where a stroke starts. A paint stroke starts on the faces of its [set]. */
    private data class PressedSurface(val meshId: Long, val hit: RayHit, val set: PaintSet?)

    private suspend fun pressedSurface(ray: RayQuery, allowedIds: Collection<Long>, paints: Boolean): PressedSurface? {
        val (meshId, hit) = doc.raycaster.raycastScene(ray)?.takeIf { it.meshId in allowedIds } ?: return null
        val set = if (paints) setUnder(ray, meshId) else null
        return PressedSurface(meshId, set?.let { doc.paint.raycast(it, ray) } ?: hit, set)
    }

    /** The set of layers that a stroke along [ray] paints. In a mesh with several materials, the panel follows to the one that is hit. */
    private suspend fun setUnder(ray: RayQuery, meshId: Long): PaintSet {
        val shown = doc.paintSet(meshId)
        val slot = shown.slot ?: return shown
        val set = doc.paintSet(meshId, doc.paint.pickSlot(meshId, ray, slot) ?: slot)
        set.slot?.let { doc.choosePaintSlot(meshId, it) }
        // The ray can only tell its faces from the others once it has layers.
        if (!doc.paint.hasLayers(set)) doc.paint.createLayers(set)
        return set
    }

    private suspend fun stepPaintDrag(set: PaintSet, samples: List<PaintSample>) {
        val start = strokePath ?: return
        // An edit in the middle of the stroke has ended it. The eyedropper paints nothing, so it is no gesture.
        if (!doc.history.inGesture && doc.state.paintBrush.tool != PaintToolKind.Eyedropper) return
        val outcome = doc.paint.stepPaintDragAndRender(PaintDragStepRequest(set, start, samples))
        strokePath = outcome.end.copy(waiting = start.waiting.takeIf { outcome.textures == null })
        val normal = outcome.hitNormal?.normalized()?.takeIf { it.length() > NORM_EPS }
        if (normal != null) strokeNormal = normal
        outcome.hitPos?.let { hitPos ->
            lastDabPos = hitPos
            doc.sculptCursor = SculptCursorState(
                hitPos,
                strokeNormal,
                samples.last().radius,
                stroking = true,
                innerRatio = doc.state.paintBrush.falloffHardness,
            )
        }
        outcome.textures?.let { doc.paint.attachTextureAfterDrag(set, it, outcome.rendered) }
    }

    private fun effectiveSculptBrush(shift: Boolean, pen: PaintPen): BrushKind = when {
        shift -> BrushKind.Smooth
        pen.isEraser && Ditto3dPreferencesPages.penPrefs.autoSwitchEraser -> BrushKind.Smooth
        else -> doc.activeBrush
    }

    private fun BrushPreferencesState.underPen(pen: PaintPen): BrushPreferencesState {
        val penPrefs = Ditto3dPreferencesPages.penPrefs
        return copy(
            radius = radius * penPrefs.radiusMultiplier(pen.pressure, pen.isStylus),
            strength = (strength * penPrefs.strengthMultiplier(pen.pressure, pen.isStylus)).coerceIn(MIN_BRUSH_STRENGTH, 1f),
        )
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
        doc.lightGroupUnder(request.motion.ray, spec.activeId)
    }

    private fun finishBrushStroke() {
        strokeGen++
        val targetId = sculptMeshId ?: return
        val wasPaint = strokeIsPaint
        val label = if (wasPaint) Labels.inputPaint() else Labels.inputSculpt(sculptBrushLabel(doc.activeBrush))
        sculptMeshId = null
        pendingSteps.clear()
        lastStep = null
        doc.sculptCursor = doc.sculptCursor?.copy(stroking = false, inverted = false)
        if (wasPaint) {
            finishPaintBrushStroke(doc, strokeSet ?: doc.paintSet(targetId), label, cancelPending, strokePath?.waiting)
            return
        }
        finishSculptBrushStroke(doc, targetId, label, cancelPending)
    }

    internal companion object {
        const val NORM_EPS = 1e-5f
        const val NORM_SMOOTH_OLD = 0.6f
        const val NORM_SMOOTH_NEW = 0.4f
        const val MIN_STEP_DIST = 0.0005f
        const val MIN_MICRO_STEP = 1e-6f
        const val STEP_FLOOR_RATIO = 0.08f
        const val GRAB_MIN_STEP = 0.004f
        const val DYNTOPO_STEP_RATIO = 0.25f
        const val MAX_STROKE_SMOOTH = 0.85f
        const val MAX_PENDING_STEPS = 64
    }
}

private data class InitialSculptDabSpec(
    val targetId: Long,
    val brush: BrushKind,
    val prefs: BrushPreferencesState,
    val ctrl: Boolean,
    val hitPos: Vec3,
    val strokeNormal: Vec3,
    val dabIndex: Long = 0L,
)

/** Begins a paint stroke and says where it is, or null where it paints nothing however far the pen drags, as when it picks a clone source. */
private suspend fun applyInitialPaintDab(
    doc: Ditto3dDocument,
    set: PaintSet,
    hit: RayHit,
    strokeNormal: Vec3,
    start: PaintSample,
): PaintPathEnd? {
    val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
    val tool = doc.state.paintBrush.tool
    if (tool == PaintToolKind.Clone && doc.state.paintBrush.cloneSource == null) {
        doc.paint.updateBrush { it.copy(cloneSource = hitPos) }
        doc.announce(Ditto3dStrings.paintClonePicked())
        return null
    }
    doc.paint.cloneOffset = doc.state.paintBrush.cloneSource?.let { it - hitPos } ?: Vec3.ZERO
    val isPick = tool == PaintToolKind.Eyedropper
    val isMask = tool == PaintToolKind.MaskPaint
    doc.sculptCursor = SculptCursorState(
        hitPos,
        strokeNormal,
        start.radius,
        stroking = true,
        innerRatio = doc.state.paintBrush.falloffHardness,
    )
    if (!isPick) {
        doc.history.beginGesture(EditScope.paint(set)) { doc.paint.endPaintStroke(set) }
        doc.paint.beginPaintStroke(set)
    }
    if (doc.state.paintBrush.waitsForWay) return waitingPath(start, WaitingDab(hitPos, hit.triIndex, start.pen))
    val tex = doc.paint.paintRibbon(set, listOf(hitPos), hit.triIndex, recordUndo = false, pen = start.pen)
    val updatedLayers = if (isMask) doc.paint.readLayers(set) else null
    doc.paint.attachTexture(set, tex)
    if (updatedLayers != null && doc.activePaintSet == set) {
        doc.materialLayers = updatedLayers
    } else if (doc.materialLayers.isEmpty()) {
        doc.paint.syncActiveMeshLayers()
    }
    return PaintPathEnd(start.ray, hitPos)
}

private suspend fun applyInitialSculptDab(doc: Ditto3dDocument, spec: InitialSculptDabSpec) {
    // A stroke that begins with Shift smooths, and goes on with the active brush when Shift is released.
    val opensEdit = spec.brush in UNRECORDED_BRUSHES || doc.activeBrush in UNRECORDED_BRUSHES
    doc.history.beginGesture(EditScope.mesh(spec.targetId), opensEdit = opensEdit) { doc.input.endStroke(spec.targetId) }
    if (spec.brush == BrushKind.Mask && !spec.prefs.maskEnabled) {
        doc.updateBrushPrefs { it.copy(maskEnabled = true) }
    }
    val setup = doc.interaction.sculptSetup
    setup.beforeStroke(spec.targetId, spec.brush, doc.activeBrush)
    val sym = spec.prefs.effectiveSymmetry(doc.state.sceneSymmetry)
    val dyn = applySculptBrushDynamics(
        SculptDabInput(spec.hitPos, spec.strokeNormal, spec.prefs.radius, spec.prefs.strength, spec.dabIndex),
        spec.prefs,
    )
    val params = buildSculptParams(spec.brush, spec.prefs, spec.ctrl, dyn.radius, dyn.strength, sym, setup.faceGroup)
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
    val detail = if (refine) DyntopoRefineSpec(point, dyn.radius, spec.prefs.detailEdge, sym) else null
    doc.input.sculpt(
        spec.targetId,
        SculptStep(
            point,
            params,
            sym.origin,
            spec.prefs.falloffHardness,
            spec.prefs.strokeSpacing,
            detail?.refinements().orEmpty(),
            rakes = emptyList(),
        ),
    )
}

private fun finishPaintBrushStroke(doc: Ditto3dDocument, set: PaintSet, label: String, cancelled: Boolean, waiting: WaitingDab?) {
    if (!doc.history.inGesture) return
    doc.context.scope.launch {
        if (cancelled) {
            doc.history.endGesture(label, cancelled = true) { doc.paint.runEdit(set, LayerEdit.CancelStroke) }
            return@launch
        }
        waiting?.let {
            doc.paint.attachTexture(set, doc.paint.paintRibbon(set, listOf(it.at), it.triIndex, recordUndo = false, pen = it.pen))
        }
        var strokes: Int? = null
        doc.history.endGesture(label) {
            val (recorded, count) = doc.paint.endPaintStroke(set)
            strokes = count
            if (recorded) doc.textureRevision++
        }
        strokes?.let { if (doc.paintStrokeCount != it) doc.paintStrokeCount = it }
        val needsUvWire = doc.uvOverlaySnapshot.let { it == null || it.edgeCount == 0 }
        if (doc.state.macroMode == MacroMode.Uv || needsUvWire) doc.studio.refreshUvPreview()
    }
}

private fun finishSculptBrushStroke(doc: Ditto3dDocument, targetId: Long, label: String, cancelled: Boolean) {
    doc.context.scope.launch {
        doc.history.endGesture(label, cancelled) {
            doc.input.endStroke(targetId)
            if (!cancelled) doc.interaction.sculptSetup.afterStroke(targetId)
            doc.refreshGeometryAfterEdit(targetId)
        }
        if (doc.activeBrush == BrushKind.FaceSet) doc.refreshFaceGroups()
    }
}

/** The brushes whose strokes the kernel leaves out of its history by itself. */
private val UNRECORDED_BRUSHES = setOf(
    BrushKind.VertexPaint,
    BrushKind.PaintSmear,
    BrushKind.Cloth,
    BrushKind.MultiPlaneScrape,
    BrushKind.FaceSet,
)

internal const val PICK_NDC_DIST = 0.08f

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
        SculptDabInput(targetPos, nextNorm, b.params.radius, b.params.strength, b.dabIndex),
        b.prefs,
    )
    val dabPt = DabPoint(dyn.pos.x, dyn.pos.y, dyn.pos.z, nextNorm.x, nextNorm.y, nextNorm.z)
    val dabParams = b.params.copy(radius = dyn.radius, strength = dyn.strength)
    val allowDyntopo = b.prefs.dyntopoEnabled && allowsDynamicDetail(dabParams.kind)
    val dynStep = max(b.effectiveRadius * Ditto3dInteractionController.DYNTOPO_STEP_RATIO, b.prefs.detailEdge)
    val refine = allowDyntopo && (targetPos - motion.prevDyntopo).length() >= dynStep
    val nextDyn = if (refine) targetPos else motion.prevDyntopo
    val detail = if (refine) DyntopoRefineSpec(dabPt, dyn.radius, b.prefs.detailEdge, b.sym) else null
    val rake = topologyRakes(b.rakeStrength, RakeStrokeSpec(motion.prevDab, targetPos, b.effectiveRadius), b.sym)
    val step = SculptStep(dabPt, dabParams, b.sym.origin, null, b.prefs.strokeSpacing, detail?.refinements().orEmpty(), rake)
    return step to nextDyn
}

/** Whether dynamic detail runs under the brush. Remesh is made of it and needs no second pass. */
internal fun allowsDynamicDetail(brush: BrushKind): Boolean = supportsDynamicDetail(brush) && brush != BrushKind.Remesh

/** How strongly edges are aligned along the stroke. It is part of dynamic detail, and dragging brushes go without. */
internal val SculptDragBrush.rakeStrength: Float
    get() = if (prefs.dyntopoEnabled && allowsDynamicDetail(params.kind) && !grabLike) prefs.topologyRake else 0f

/**
 * The settings of the sculpt brushes as they hold for the active brush and mesh. The detail is that of the size the
 * brush is set to: how hard the pen is pressed does not change it.
 */
private fun Ditto3dDocument.sculptPrefs(): BrushPreferencesState = state.brushPrefs.run {
    copy(dyntopoEnabled = hasDynamicDetail(activeBrush) && !keepsTopology, dyntopoDetailSize = detailEdge)
}

private fun isGrabLikeBrush(brush: BrushKind): Boolean = when (brush) {
    BrushKind.Grab,
    BrushKind.Elastic,
    BrushKind.SnakeHook,
    BrushKind.Thumb,
    BrushKind.Nudge,
    BrushKind.Pose,
    -> true
    else -> false
}

private fun buildSculptParams(
    brush: BrushKind,
    prefs: BrushPreferencesState,
    ctrl: Boolean,
    radius: Float = prefs.radius,
    strength: Float = prefs.strength,
    sym: SymmetrySettings = SymmetrySettings(),
    faceGroup: Int = 1,
): BrushDabParams = BrushDabParams(
    kind = if (brush == BrushKind.Remesh && prefs.remeshOnlyLowers) BrushKind.Simplify else brush,
    falloff = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
    // Remesh changes nothing but the detail, so it reaches nothing on a mesh that has to keep its points.
    radius = if (brush == BrushKind.Remesh && !prefs.dyntopoEnabled) 0f else radius,
    strength = strength.coerceIn(MIN_BRUSH_STRENGTH, 1.0f),
    invert = when (brush) {
        BrushKind.Mask -> ctrl xor prefs.maskErase
        // Group 0 holds the faces that are in no other group, and the kernel only puts faces back there when inverted.
        BrushKind.FaceSet -> ctrl || faceGroup == 0
        else -> ctrl
    },
    symmetryMask = sym.axisMask,
    secondary = when (brush) {
        BrushKind.Remesh -> prefs.detailEdge
        BrushKind.FaceSet -> faceGroup.toFloat()
        else -> 0f
    },
    radialX = if (sym.radialAxis == 0) sym.effectiveRadialCount else 1,
    radialY = if (sym.radialAxis == 1) sym.effectiveRadialCount else 1,
    radialZ = if (sym.radialAxis == 2) sym.effectiveRadialCount else 1,
)

private data class DyntopoRefineSpec(val dabPt: DabPoint, val radius: Float, val detailSize: Float, val sym: SymmetrySettings)

private fun DyntopoRefineSpec.refinements(): List<Refinement> {
    val detail = dynamicDetailEdge(detailSize, radius)
    return sym.copiesOf(Vec3(dabPt.cx, dabPt.cy, dabPt.cz), Vec3(dabPt.nx, dabPt.ny, dabPt.nz)).map { (at, normal) ->
        Refinement(DabPoint(at.x, at.y, at.z, normal.x, normal.y, normal.z), radius, detail)
    }
}

/** A place and a direction on every side of the symmetry, the given ones first. */
private fun SymmetrySettings.copiesOf(place: Vec3, direction: Vec3): List<Pair<Vec3, Vec3>> {
    if (axisMask == 0 && effectiveRadialCount <= 1) return listOf(place to direction)
    val mirrors = buildSymSignTriples(axisMask)
    return (0 until effectiveRadialCount).flatMap { turn ->
        val at = turned(place - origin, turn)
        val towards = turned(direction, turn)
        mirrors.map { (x, y, z) -> origin + Vec3(at.x * x, at.y * y, at.z * z) to Vec3(towards.x * x, towards.y * y, towards.z * z) }
    }
}

private fun buildSymSignTriples(axisMask: Int): List<Triple<Float, Float, Float>> {
    val sxList = if (axisMask and 1 != 0) listOf(1f, -1f) else listOf(1f)
    val syList = if (axisMask and 2 != 0) listOf(1f, -1f) else listOf(1f)
    val szList = if (axisMask and 4 != 0) listOf(1f, -1f) else listOf(1f)
    return sxList.flatMap { sx -> syList.flatMap { sy -> szList.map { sz -> Triple(sx, sy, sz) } } }
}

private fun SymmetrySettings.turned(v: Vec3, turn: Int): Vec3 {
    val ang = turn * (2.0 * kotlin.math.PI / effectiveRadialCount.toDouble())
    val ca = kotlin.math.cos(ang).toFloat()
    val sa = kotlin.math.sin(ang).toFloat()
    return when (radialAxis) {
        0 -> Vec3(v.x, v.y * ca - v.z * sa, v.y * sa + v.z * ca)
        2 -> Vec3(v.x * ca - v.y * sa, v.x * sa + v.y * ca, v.z)
        else -> Vec3(v.x * ca + v.z * sa, v.y, -v.x * sa + v.z * ca)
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
            val label = if (req.uvSeamAction) {
                com.isycat.ditto3d.i18n.Ditto3dStrings.uvMarkSeam()
            } else {
                com.isycat.ditto3d.i18n.Ditto3dStrings.uvClearSeam()
            }
            doc.history.run(label, EditScope.meshAndPaint(req.meshId)) {
                doc.primitives.uv.markSelectedSeams(req.meshId, seam = req.uvSeamAction)
                if (!req.uvSeamAction) doc.syncPaintAfterUvChange(req.meshId)
            }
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
    val w = doc.viewportWidthPx().coerceAtLeast(1)
    val h = doc.viewportHeightPx().coerceAtLeast(1)
    val projector = doc.camera.projector(w, h) ?: return
    val invW = 1f / w.toFloat()
    val invH = 1f / h.toFloat()
    val hitIds = doc.state.order.filter { id ->
        val obj = doc.state.objectById(id)
        obj != null && obj.visible && boundsMatchesScreen(obj.bounds, projector, invW, invH, pred)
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

private fun boundsMatchesScreen(
    b: BoundingBox,
    projector: ScreenProjector,
    invW: Float,
    invH: Float,
    pred: (Float, Float) -> Boolean,
): Boolean {
    fun hits(x: Float, y: Float, z: Float): Boolean {
        val px = projector.project(x, y, z)
        return px.isValid && pred(px.x * invW, px.y * invH)
    }
    val c = b.center
    return hits(c.x, c.y, c.z) ||
        hits(b.min.x, b.min.y, b.min.z) ||
        hits(b.max.x, b.min.y, b.min.z) ||
        hits(b.min.x, b.max.y, b.min.z) ||
        hits(b.max.x, b.max.y, b.min.z) ||
        hits(b.min.x, b.min.y, b.max.z) ||
        hits(b.max.x, b.min.y, b.max.z) ||
        hits(b.min.x, b.max.y, b.max.z) ||
        hits(b.max.x, b.max.y, b.max.z)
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

private fun topologyRakes(strength: Float, rake: RakeStrokeSpec, sym: SymmetrySettings): List<TopologyRakeParams> {
    if (strength <= RAKE_STRENGTH_EPS) return emptyList()
    return sym.copiesOf(rake.targetPos, rake.targetPos - rake.prevDab).map { (at, move) ->
        TopologyRakeParams(at.x, at.y, at.z, move.x, move.y, move.z, rake.radius, strength)
    }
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

/** Ends the drag of a handle where it has got to. */
internal fun Ditto3dInteractionController.finishHandleDrag() {
    if (gizmo.isActive) gizmo.finishDrag(commit = true)
}
