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
import com.isycat.ditto3d.kernel.BoxSelectQuery
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.CircleSelectQuery
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.LassoSelectQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.TopologyRakeParams
import com.isycat.ditto3d.kernel.selectCircleNdc
import com.isycat.ditto3d.kernel.selectLassoNdc
import com.isycat.ditto3d.kernel.selectShortestPath
import com.isycat.ditto3d.kernel.strokeCount
import com.isycat.ditto3d.kernel.topologyRake
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.launch
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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

internal data class CircleSelectSpec(val normX: Float, val normY: Float, val radiusNdc: Float, val shift: Boolean, val ctrl: Boolean)

internal data class SubPickAnchor(val meshId: Long, val domain: SelectionDomain, val index: Int) {
    fun canChainTo(meshId: Long, domain: SelectionDomain, idx: Int): Boolean =
        this.meshId == meshId && this.domain == domain && this.index != idx
}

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
    val bvhKey: Long,
    val radius: Float,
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

private class DirectSculptSpec(
    val activeId: Long,
    val ray: Ray3,
    val step: PendingStrokeStep,
    val prefs: BrushPreferencesState,
    val brush: SculptStepParams,
)

/**
 * Coordinates 3D viewport interactions: coalesced sculpt strokes (with Grab/Elastic off-mesh
 * camera-plane drag), real 3D Substance layer painting, void deselect, Shift-toggle multi-select,
 * and 16-core marquee box selection (`dm_select_box_ndc`), delegating camera & gizmos cleanly.
 */
internal class Ditto3dInteractionController(internal val doc: Ditto3dDocument) {
    val camera: Ditto3dCameraController = Ditto3dCameraController(doc)
    val gizmo: Ditto3dGizmoController = Ditto3dGizmoController(doc)

    @Volatile private var sculptMeshId: Long? = null

    @Volatile private var strokeClaimed: Boolean = false

    @Volatile private var strokeNormal: Vec3 = Vec3.UNIT_Y

    @Volatile private var strokeStartPos: Vec3 = Vec3.ZERO

    @Volatile private var lastDabPos: Vec3 = Vec3.ZERO

    @Volatile private var lastDyntopoPos: Vec3 = Vec3.ZERO
    private var smoothedNormX: Float = 0f
    private var smoothedNormY: Float = 0f
    private var hasSmoothedNorm: Boolean = false
    private var strokeIsPaint: Boolean = false
    private val strokeInFlight = AtomicBoolean(false)
    private val strokeGen = AtomicLong(0L)
    private val pendingStroke = java.util.concurrent.atomic.AtomicReference<PendingStrokeStep?>(null)
    private val hoverInFlight = AtomicBoolean(false)
    private val hoverGen = AtomicLong(0L)
    private val pendingHover = java.util.concurrent.atomic.AtomicReference<Pair<Float, Float>?>(null)

    @Volatile private var warmHoverBvhKey: Long = Long.MIN_VALUE

    @Volatile internal var lastSubPickAnchor: SubPickAnchor? = null

    @Volatile internal var lastObjectPickAnchor: Long? = null

    fun clearHoverCursor() {
        hoverGen.incrementAndGet()
        pendingHover.set(null)
        doc.sculptCursor = null
        doc.gizmoLitPart = null
    }

    fun isPrimaryToolDragActive(): Boolean = strokeClaimed || sculptMeshId != null || gizmo.isActive

    fun onHover(normX: Float, normY: Float) {
        if (doc.state.macroMode != MacroMode.Model) return
        if (sculptMeshId != null || strokeClaimed) return
        val toolMode = doc.state.toolMode
        val showRing = toolMode == ModelToolMode.Sculpt || toolMode == ModelToolMode.Paint
        if (!showRing) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            gizmo.updateHover(normX, normY)
            return
        }
        val singleId = singleEditableBrushMeshId(doc)
        if (singleId == NO_EDITABLE_MESH) {
            if (doc.sculptCursor != null) doc.sculptCursor = null
            return
        }
        if (doc.gizmoLitPart != null) doc.gizmoLitPart = null
        // Zero-lag same-frame path: when hovering a single mesh whose SIMD BVH8 is already warm
        // and the kernel thread is idle, run the ~10us raycast inline (tryLock never blocks EDT).
        if (singleId >= 0L && tryInlineHoverRaycast(singleId, toolMode, normX, normY)) {
            return
        }
        // Fallback: coalesce on ditto3d-kernel (warms BVH on first hover or when kernel is busy).
        pendingHover.set(normX to normY)
        drainHoverRaycast()
    }

    private fun tryInlineHoverRaycast(meshId: Long, toolMode: ModelToolMode, normX: Float, normY: Float): Boolean {
        val bvhKey = meshBvhCacheKey(meshId)
        if (bvhKey == Long.MIN_VALUE || bvhKey != warmHoverBvhKey) return false
        val radius = if (toolMode == ModelToolMode.Paint) doc.state.paintBrush.radius else doc.state.brushPrefs.radius
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        return doc.actor.tryRunInline { scene ->
            val hit = scene.views.raycastMesh(meshId, query)
            camera.lastHoverHit = hit?.let { Vec3(it.posX, it.posY, it.posZ) }
            doc.sculptCursor = hit?.let {
                SculptCursorState(
                    center = Vec3(it.posX, it.posY, it.posZ),
                    normal = Vec3(it.normX, it.normY, it.normZ),
                    radius = radius,
                    stroking = false,
                )
            }
        }
    }

    private fun meshBvhCacheKey(meshId: Long): Long {
        val input = doc.directMeshInputs.firstOrNull { it.id == meshId } ?: return Long.MIN_VALUE
        val g = input.surfaceView.generations
        return (meshId * BVH_KEY_PRIME + g.geometry) * BVH_KEY_PRIME + g.topology
    }

    private fun drainHoverRaycast() {
        val next = pendingHover.getAndSet(null) ?: return
        if (!hoverInFlight.compareAndSet(false, true)) {
            pendingHover.compareAndSet(null, next)
            return
        }
        val (normX, normY) = next
        val gen = hoverGen.get()
        val toolMode = doc.state.toolMode
        val radius = if (toolMode == ModelToolMode.Paint) doc.state.paintBrush.radius else doc.state.brushPrefs.radius
        val allowedIds = editableBrushMeshIds(doc)
        val singleId = allowedIds.singleOrNull()
        val bvhKey = singleId?.let(::meshBvhCacheKey) ?: Long.MIN_VALUE
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        // Run directly on ditto3d-kernel and update DirectViewportBridge with ZERO coroutine / EDT round-trip!
        doc.actor.postOnKernel { scene ->
            try {
                if (sculptMeshId == null && !strokeClaimed && gen == hoverGen.get()) {
                    applyHoverRaycastSync(scene, HoverRaySpec(gen, singleId, allowedIds, bvhKey, radius, query))
                }
            } finally {
                hoverInFlight.set(false)
                if (pendingHover.get() != null) drainHoverRaycast()
            }
        }
    }

    private fun applyHoverRaycastSync(scene: DittoScene, spec: HoverRaySpec) {
        val hit = if (spec.singleId != null) {
            scene.views.raycastMesh(spec.singleId, spec.query).also {
                if (spec.bvhKey != Long.MIN_VALUE) warmHoverBvhKey = spec.bvhKey
            }
        } else {
            scene.views.raycastScene(spec.query)?.takeIf { it.meshId in spec.allowedIds }?.hit
        }
        if (sculptMeshId != null || strokeClaimed || spec.gen != hoverGen.get()) return
        val snap = doc.state
        if (snap.macroMode != MacroMode.Model || (snap.toolMode != ModelToolMode.Sculpt && snap.toolMode != ModelToolMode.Paint)) {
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
            )
        }
    }

    fun onHoverExit() {
        hoverGen.incrementAndGet()
        pendingHover.set(null)
        doc.gizmoLitPart = null
        camera.lastHoverHit = null
        if (doc.sculptCursor != null && sculptMeshId == null) {
            doc.sculptCursor = null
        }
    }

    fun onPrimaryPress(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, alt: Boolean) {
        if (alt) return
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            strokeClaimed = true
            Ditto3dRigWeightOps.paintWeightAtScreen(doc, normX, normY, invert = ctrl)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> beginBrushStroke(normX, normY, shift, ctrl, paintMode = false)
            ModelToolMode.Paint -> beginBrushStroke(normX, normY, shift, ctrl, paintMode = true)
            ModelToolMode.MeshEdit -> if (doc.state.gizmoMode != GizmoMode.Select) gizmo.beginDrag(normX, normY)
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            Ditto3dRigWeightOps.paintWeightAtScreen(doc, event.normX, event.normY, invert = event.ctrl)
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> queueBrushDrag(event, paintMode = false)
            ModelToolMode.Paint -> queueBrushDrag(event, paintMode = true)
            ModelToolMode.MeshEdit -> if (gizmo.isActive) gizmo.continueDrag(event)
        }
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        strokeClaimed = false
        if (doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint) {
            doc.sculptCursor = doc.sculptCursor?.copy(stroking = false)
            return
        }
        if (sculptMeshId != null) finishBrushStroke()
        if (gizmo.isActive) gizmo.finishDrag(commit = wasDrag)
    }

    fun cancelActiveDrag(): Boolean = when {
        gizmo.isActive -> true.also { gizmo.finishDrag(commit = false) }
        sculptMeshId != null || strokeClaimed -> true.also {
            strokeClaimed = false
            finishBrushStroke()
            doc.undo.undo()
        }
        else -> false
    }

    fun onSecondaryClick(pxX: Float, pxY: Float) {
        if (doc.state.macroMode != MacroMode.Model) return
        val nx = pxX / doc.viewportWidthPx().coerceAtLeast(1)
        val ny = pxY / doc.viewportHeightPx().coerceAtLeast(1)
        val ray = doc.camera.screenRay(nx, ny, doc.viewportAspect())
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

    fun onPrimaryClick(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        if (doc.measureSession.active) {
            Ditto3dMeasureTool.pickAt(doc, normX, normY)
            return
        }
        if (doc.state.macroMode == MacroMode.Uv) {
            val activeId = doc.state.activeObjectId ?: return
            val uvCtx = doc.state.editContext.takeIf(::isSubElementCtx) ?: EditContext.Face
            pickSubElement(this, SubPickRequest(activeId, uvCtx, normX, normY, shift, ctrl))
            return
        }
        if (doc.state.macroMode == MacroMode.Rig) {
            if (doc.rigSubMode == RigSubMode.Skeleton) {
                Ditto3dRigWeightOps.pickBoneAtRay(doc, normX, normY)
            }
            return
        }
        if (doc.state.macroMode != MacroMode.Model) return
        if (doc.state.toolMode == ModelToolMode.Paint || doc.state.toolMode == ModelToolMode.Sculpt) return
        val editCtx = doc.state.editContext
        val activeId = doc.state.activeObjectId
        if (doc.state.toolMode == ModelToolMode.MeshEdit && activeId != null && isSubElementCtx(editCtx)) {
            pickSubElement(this, SubPickRequest(activeId, editCtx, normX, normY, shift, ctrl))
            return
        }
        pickObjectByRay(this, normX, normY, shift, ctrl)
    }

    private fun beginBrushStroke(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, paintMode: Boolean) {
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
        strokeInFlight.set(true)
        val gen = strokeGen.incrementAndGet()
        pendingStroke.set(null)
        smoothedNormX = normX
        smoothedNormY = normY
        hasSmoothedNorm = true
        doc.context.scope.launch {
            try {
                val hit = doc.actor.runOnKernel { scene ->
                    scene.views.raycastScene(
                        RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                    )
                }?.takeIf { it.meshId in allowedIds }
                if (hit == null || strokeGen.get() != gen) {
                    if (strokeGen.get() == gen) strokeClaimed = false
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
                if (paintMode) {
                    applyInitialPaintDab(doc, targetId, hitPos, strokeNormal, hit.hit.triIndex)
                    return@launch
                }
                applyInitialSculptDab(doc, InitialSculptDabSpec(targetId, brush, prefs, ctrl, hitPos, strokeNormal))
            } finally {
                strokeInFlight.set(false)
                if (strokeGen.get() == gen) drainPendingStroke()
            }
        }
    }

    private fun queueBrushDrag(event: ViewportDragEvent, paintMode: Boolean) {
        if (sculptMeshId == null && !strokeClaimed) return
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
        pendingStroke.set(
            PendingStrokeStep(
                normX = nx,
                normY = ny,
                shift = event.shift,
                ctrl = event.ctrl,
                paintMode = paintMode,
                pressure = event.pressure,
                isStylus = event.isStylus,
                isEraser = event.isEraser,
            ),
        )
        drainPendingStroke()
    }

    private fun drainPendingStroke() {
        val next = pendingStroke.getAndSet(null) ?: return
        if (!strokeInFlight.compareAndSet(false, true)) {
            pendingStroke.compareAndSet(null, next)
            return
        }
        val activeId = sculptMeshId
        if (activeId == null) {
            strokeInFlight.set(false)
            return
        }
        val ray = doc.camera.screenRay(next.normX, next.normY, doc.viewportAspect())
        when {
            !next.paintMode -> dispatchDirectSculpt(activeId, ray, next)
            isDirectPaintReady(activeId) -> dispatchDirectPaint(activeId, ray, next)
            else -> dispatchAsyncPaint(activeId, ray, next)
        }
    }

    private fun isDirectPaintReady(activeId: Long): Boolean = doc.paint.reusableTextures[activeId] != null &&
        doc.directMeshInputs.any { it.id == activeId && it.materialTextures.isNotEmpty() }

    private fun finishInFlightStrokeStep() {
        strokeInFlight.set(false)
        if (pendingStroke.get() != null && sculptMeshId != null) drainPendingStroke()
    }

    private fun dispatchDirectPaint(activeId: Long, ray: Ray3, next: PendingStrokeStep) {
        doc.actor.postOnKernel { scene ->
            try {
                stepPaintDragDirect(scene, activeId, ray, next)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun dispatchAsyncPaint(activeId: Long, ray: Ray3, next: PendingStrokeStep) {
        doc.context.scope.launch {
            try {
                stepPaintDrag(activeId, ray, next)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun dispatchDirectSculpt(activeId: Long, ray: Ray3, next: PendingStrokeStep) {
        val spec = buildDirectSculptSpec(activeId, ray, next)
        if (spec == null) {
            finishInFlightStrokeStep()
            return
        }
        doc.actor.postOnKernel { scene ->
            try {
                if (sculptMeshId == activeId) stepSculptDragDirect(scene, spec)
            } finally {
                finishInFlightStrokeStep()
            }
        }
    }

    private fun buildDirectSculptSpec(activeId: Long, ray: Ray3, step: PendingStrokeStep): DirectSculptSpec? {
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
        return DirectSculptSpec(
            activeId = activeId,
            ray = ray,
            step = step,
            prefs = prefs,
            brush = SculptStepParams(grabLike, grabTarget, effectiveRadius, minStep, sym, params),
        )
    }

    private fun stepPaintDragDirect(scene: DittoScene, activeId: Long, ray: Ray3, step: PendingStrokeStep) {
        val pen = Ditto3dPreferencesPages.penPrefs
        val brush = doc.state.paintBrush
        val effectiveRadius = brush.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        val floorDist = min(effectiveRadius * STEP_FLOOR_RATIO, MIN_STEP_DIST).coerceAtLeast(MIN_MICRO_STEP)
        val minDist = max(effectiveRadius * brush.spacing, floorDist)
        val prevDab = lastDabPos
        val hit = scene.views.raycastMesh(
            activeId,
            RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
        ) ?: return
        val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
        val rawNorm = Vec3(hit.normX, hit.normY, hit.normZ).normalized()
        if (rawNorm.length() > NORM_EPS) strokeNormal = rawNorm
        doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, effectiveRadius, stroking = true)
        val dist = (hitPos - prevDab).length()
        if (dist < minDist) return
        val pts = buildPaintRibbonPoints(brush.tool, prevDab, hitPos, dist, minDist)
        doc.paint.paintRibbonSync(
            scene = scene,
            meshId = activeId,
            points = pts,
            triIndex = hit.triIndex,
            recordUndo = false,
            pressure = step.pressure,
            isStylus = step.isStylus,
            isEraser = step.isEraser,
        )
        lastDabPos = hitPos
        doc.requestFastRender()
    }

    private suspend fun stepPaintDrag(activeId: Long, ray: Ray3, step: PendingStrokeStep) {
        val pen = Ditto3dPreferencesPages.penPrefs
        val brush = doc.state.paintBrush
        val effectiveRadius = brush.radius * pen.radiusMultiplier(step.pressure, step.isStylus)
        val floorDist = min(effectiveRadius * STEP_FLOOR_RATIO, MIN_STEP_DIST).coerceAtLeast(MIN_MICRO_STEP)
        val minDist = max(effectiveRadius * brush.spacing, floorDist)
        val prevDab = lastDabPos
        val result = doc.actor.runOnKernel { scene ->
            val hit = scene.views.raycastMesh(
                activeId,
                RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
            ) ?: return@runOnKernel null
            val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
            val dist = (hitPos - prevDab).length()
            if (dist < minDist) return@runOnKernel null
            val pts = buildPaintRibbonPoints(brush.tool, prevDab, hitPos, dist, minDist)
            val finalTex = doc.paint.paintRibbonSync(
                scene = scene,
                meshId = activeId,
                points = pts,
                triIndex = hit.triIndex,
                recordUndo = false,
                pressure = step.pressure,
                isStylus = step.isStylus,
                isEraser = step.isEraser,
            )
            val rawNorm = Vec3(hit.normX, hit.normY, hit.normZ).normalized()
            Triple(hitPos, rawNorm, finalTex)
        } ?: return
        val (hitPos, rawNorm, tex) = result
        lastDabPos = hitPos
        if (rawNorm.length() > NORM_EPS) strokeNormal = rawNorm
        doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, effectiveRadius, stroking = true)
        doc.attachMeshTexture(activeId, tex)
    }

    private fun resolveEffectiveSculptBrush(step: PendingStrokeStep, pen: PenTabletPreferences): BrushKind = when {
        step.shift -> BrushKind.Smooth
        step.isEraser && pen.autoSwitchEraser -> BrushKind.Smooth
        else -> doc.activeBrush
    }

    private fun stepSculptDragDirect(scene: DittoScene, spec: DirectSculptSpec) {
        val prevDab = lastDabPos
        val prevDyn = lastDyntopoPos
        val b = spec.brush
        val (targetPos, nextNorm) = resolveSculptTargetSync(scene, spec.activeId, spec.ray, b.grabTarget, strokeNormal)
            ?: return
        if ((targetPos - prevDab).length() < b.minStep) return
        val dabPt = DabPoint(targetPos.x, targetPos.y, targetPos.z, nextNorm.x, nextNorm.y, nextNorm.z)
        val allowDyntopo = spec.prefs.dyntopoEnabled &&
            supportsDynamicDetail(b.params.kind) &&
            b.params.kind != BrushKind.Simplify
        val nextDyn = if (allowDyntopo) {
            maybeRefineDyntopo(
                scene,
                spec.activeId,
                prevDyn,
                DyntopoRefineSpec(dabPt, b.effectiveRadius, spec.prefs.dyntopoDetailSize, b.sym),
            )
        } else {
            prevDyn
        }
        scene.sculpt.setSymmetryOrigin(spec.activeId, b.sym.origin.x, b.sym.origin.y, b.sym.origin.z)
        scene.sculpt.strokeTo(spec.activeId, dabPt, b.params, spacingRatio = spec.prefs.strokeSpacing)
        if (!b.grabLike) {
            applyTopologyRakeIfActive(
                scene = scene,
                activeId = spec.activeId,
                strength = doc.state.brushPrefs.topologyRake,
                rake = RakeStrokeSpec(prevDab, targetPos, b.effectiveRadius),
            )
        }
        val srv = scene.surface.syncSurfaceRenderView(spec.activeId)
        val vp = doc.state.viewportPrefs
        val needWire = vp.showWireframeOverlay || vp.shading == ShadingMode.Wireframe
        val ov = if (needWire) scene.views.syncEditOverlay(spec.activeId) else null
        val topoRv = if (needWire) scene.views.syncRenderView(spec.activeId) else null
        lastDabPos = targetPos
        lastDyntopoPos = nextDyn
        strokeNormal = nextNorm
        doc.sculptCursor = SculptCursorState(targetPos, nextNorm, b.effectiveRadius, stroking = true, inverted = spec.step.ctrl)
        updateDirectMeshSurface(doc, spec.activeId, srv, ov, topoRv)
        doc.requestFastRender()
    }

    private fun maybeRefineDyntopo(scene: DittoScene, activeId: Long, prevDyn: Vec3, spec: DyntopoRefineSpec): Vec3 {
        val targetPos = Vec3(spec.dabPt.cx, spec.dabPt.cy, spec.dabPt.cz)
        val dynStep = max(spec.radius * DYNTOPO_STEP_RATIO, spec.detailSize)
        if ((targetPos - prevDyn).length() < dynStep) return prevDyn
        refineSculptRegion(scene, activeId, spec)
        return targetPos
    }

    private fun resolveSculptTargetSync(
        scene: DittoScene,
        activeId: Long,
        ray: Ray3,
        grabTarget: Vec3?,
        prevNorm: Vec3,
    ): Pair<Vec3, Vec3>? {
        if (grabTarget != null) return grabTarget to prevNorm
        val hit = scene.views.raycastMesh(
            activeId,
            RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
        ) ?: return null
        val rawNorm = Vec3(hit.normX, hit.normY, hit.normZ).normalized()
        val nextNorm = if (rawNorm.length() > NORM_EPS) {
            (prevNorm * NORM_SMOOTH_OLD + rawNorm * NORM_SMOOTH_NEW).normalized()
        } else {
            prevNorm
        }
        return Vec3(hit.posX, hit.posY, hit.posZ) to nextNorm
    }

    private fun finishBrushStroke() {
        strokeGen.incrementAndGet()
        val targetId = sculptMeshId ?: return
        val wasPaint = strokeIsPaint
        val label = if (wasPaint) "Paint Stroke" else "Sculpt ${doc.activeBrush.name}"
        sculptMeshId = null
        pendingStroke.set(null)
        doc.sculptCursor = doc.sculptCursor?.copy(stroking = false, inverted = false)
        if (wasPaint) {
            finishPaintBrushStroke(doc, targetId, label)
            return
        }
        finishSculptBrushStroke(doc, targetId, label)
    }

    internal companion object {
        const val NORM_EPS = 1e-5f
        const val NORM_SMOOTH_OLD = 0.6f
        const val NORM_SMOOTH_NEW = 0.4f
        const val MIN_STEP_DIST = 0.008f
        const val MIN_MICRO_STEP = 1e-4f
        const val STEP_FLOOR_RATIO = 0.08f
        const val GRAB_MIN_STEP = 0.004f
        const val PAINT_SPACING_RATIO = 0.12f
        const val DYNTOPO_STEP_RATIO = 0.25f
        const val MAX_STROKE_SMOOTH = 0.85f
        const val MIN_SMOOTH_THRESHOLD = 0.01f
        const val MIN_RAKE_STRENGTH = 0.01f
        const val MAX_PAINT_RIBBON_STEPS = 24
        const val BVH_KEY_PRIME = 31L
    }
}

private data class InitialSculptDabSpec(
    val targetId: Long,
    val brush: BrushKind,
    val prefs: BrushPreferencesState,
    val ctrl: Boolean,
    val hitPos: Vec3,
    val strokeNormal: Vec3,
)

private suspend fun applyInitialPaintDab(doc: Ditto3dDocument, targetId: Long, hitPos: Vec3, strokeNormal: Vec3, triIndex: Int) {
    val isPick = doc.state.paintBrush.tool == PaintToolKind.Eyedropper
    val isMask = doc.state.paintBrush.tool == PaintToolKind.MaskPaint
    doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, doc.state.paintBrush.radius, stroking = true)
    val (tex, updatedLayers) = doc.actor.runOnKernel { scene ->
        if (!isPick) doc.paint.beginPaintStrokeSync(scene, targetId)
        val packed = doc.paint.paintAtSync(scene, targetId, hitPos, triIndex, recordUndo = !isPick)
        val layers = if (isMask) doc.paint.stacks[targetId]?.let(::mapMaterialLayers) else null
        packed to layers
    }
    doc.attachMeshTexture(targetId, tex)
    if (updatedLayers != null && doc.state.activeObjectId == targetId) {
        doc.materialLayers = updatedLayers
    } else if (doc.materialLayers.isEmpty()) {
        doc.paint.syncActiveMeshLayers()
    }
}

private suspend fun applyInitialSculptDab(doc: Ditto3dDocument, spec: InitialSculptDabSpec) {
    val sym = spec.prefs.effectiveSymmetry(doc.state.sceneSymmetry)
    val params = buildSculptParams(spec.brush, spec.prefs, spec.ctrl, sym = sym)
    doc.sculptCursor = SculptCursorState(spec.hitPos, spec.strokeNormal, spec.prefs.radius, stroking = true, inverted = spec.ctrl)
    val (srv, ov, topoRv) = doc.actor.runOnKernel { scene ->
        scene.setMode(spec.targetId, MeshMode.Sculpt)
        scene.sculpt.setSymmetryOrigin(spec.targetId, sym.origin.x, sym.origin.y, sym.origin.z)
        scene.sculpt.setFalloffHardness(spec.targetId, spec.prefs.falloffHardness)
        val dabPt = DabPoint(
            spec.hitPos.x,
            spec.hitPos.y,
            spec.hitPos.z,
            spec.strokeNormal.x,
            spec.strokeNormal.y,
            spec.strokeNormal.z,
        )
        scene.sculpt.beginStroke(spec.targetId, spec.brush, spec.hitPos.x, spec.hitPos.y, spec.hitPos.z)
        if (spec.prefs.dyntopoEnabled && supportsDynamicDetail(spec.brush) && spec.brush != BrushKind.Simplify) {
            refineSculptRegion(scene, spec.targetId, DyntopoRefineSpec(dabPt, spec.prefs.radius, spec.prefs.dyntopoDetailSize, sym))
        }
        scene.sculpt.dab(spec.targetId, dabPt, params)
        val s = scene.surface.syncSurfaceRenderView(spec.targetId)
        val vp = doc.state.viewportPrefs
        val needWire = vp.showWireframeOverlay ||
            vp.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.Wireframe
        val e = if (needWire) scene.views.syncEditOverlay(spec.targetId) else null
        val r = if (needWire) scene.views.syncRenderView(spec.targetId) else null
        Triple(s, e, r)
    }
    updateDirectMeshSurface(doc, spec.targetId, srv, ov, topoRv)
    doc.requestFastRender()
}

private fun finishPaintBrushStroke(doc: Ditto3dDocument, targetId: Long, label: String) {
    if (doc.state.paintBrush.tool == PaintToolKind.Eyedropper) return
    doc.context.scope.launch {
        val (recorded, strokes) = doc.actor.runOnKernel {
            val ok = doc.paint.endPaintStrokeSync(targetId)
            ok to doc.paint.stacks[targetId]?.strokeCount()
        }
        if (recorded) doc.paint.recordPaintEdit(targetId, label)
        if (strokes != null && doc.paintStrokeCount != strokes) {
            doc.paintStrokeCount = strokes
        }
        doc.studio.refreshUvPreview()
    }
}

private fun finishSculptBrushStroke(doc: Ditto3dDocument, targetId: Long, label: String) {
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

private const val MAX_PAINT_RIBBON_STEPS = 24
private const val PICK_NDC_DIST = 0.08f

private fun buildPaintRibbonPoints(tool: PaintToolKind, prevDab: Vec3, hitPos: Vec3, dist: Float, minDist: Float): List<Vec3> {
    val ribbonSteps = if (tool in setOf(PaintToolKind.Brush, PaintToolKind.Eraser, PaintToolKind.MaskPaint, PaintToolKind.Smudge)) {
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
private const val LONG_BYTES = 8L
private const val WORD_SHIFT = 6
private const val WORD_MASK = 63

private fun isSubElementCtx(ctx: EditContext): Boolean = ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)

private fun domainForEditCtx(ctx: EditContext): SelectionDomain = when (ctx) {
    EditContext.Vertex -> SelectionDomain.Vertex
    EditContext.Edge -> SelectionDomain.Edge
    else -> SelectionDomain.Face
}

internal fun supportsDynamicDetail(brush: BrushKind): Boolean = brush in setOf(
    BrushKind.Draw,
    BrushKind.DrawSharp,
    BrushKind.Clay,
    BrushKind.ClayStrips,
    BrushKind.Inflate,
    BrushKind.Crease,
    BrushKind.Flatten,
    BrushKind.Scrape,
    BrushKind.Fill,
    BrushKind.Pinch,
    BrushKind.Blob,
    BrushKind.SnakeHook,
    BrushKind.Smooth,
    BrushKind.Simplify,
)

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
    invert = ctrl,
    symmetryMask = sym.axisMask,
    secondary = if (brush == BrushKind.Simplify) prefs.dyntopoDetailSize else 0f,
    radialX = if (sym.radialAxis == 0) sym.effectiveRadialCount else 1,
    radialY = if (sym.radialAxis == 1) sym.effectiveRadialCount else 1,
    radialZ = if (sym.radialAxis == 2) sym.effectiveRadialCount else 1,
)

private data class DyntopoRefineSpec(val dabPt: DabPoint, val radius: Float, val detailSize: Float, val sym: SymmetrySettings)

private fun refineSculptRegion(scene: DittoScene, meshId: Long, spec: DyntopoRefineSpec) {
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
            scene.sculpt.dyntopoRefine(meshId, pt, spec.radius, detail)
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

private fun pickObjectByRay(controller: Ditto3dInteractionController, normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
    val doc = controller.doc
    val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
    doc.context.scope.launch {
        val hit = doc.actor.runOnKernel { scene ->
            scene.views.raycastScene(
                RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
            )
        }
        if (hit != null && hit.meshId in doc.state.objectsById) {
            applyObjectPick(controller, hit.meshId, shift, ctrl)
        } else if (!shift && !ctrl) {
            val prev = doc.state.selectedIds
            controller.lastObjectPickAnchor = null
            doc.state = doc.state.withSelection(emptySet())
            doc.clearSubSelectionsForRemoved(prev)
            doc.navigation.recordCurrent()
            doc.requestRender()
        }
    }
}

private fun applyObjectPick(controller: Ditto3dInteractionController, hitId: Long, shift: Boolean, ctrl: Boolean) {
    val doc = controller.doc
    when {
        ctrl -> {
            if (hitId in doc.state.selectedIds) {
                doc.state = doc.state.withSelection(doc.state.selectedIds - hitId)
                doc.clearSubSelectionsForRemoved(setOf(hitId))
                doc.navigation.recordCurrent()
                doc.requestRender()
            } else {
                controller.lastObjectPickAnchor = hitId
                doc.actions.selectObject(hitId, additive = true)
            }
        }
        shift -> {
            val anchor = controller.lastObjectPickAnchor
            val order = doc.state.order.filter { doc.state.objectById(it)?.visible == true }
            val iA = anchor?.let(order::indexOf) ?: -1
            val iB = order.indexOf(hitId)
            val range = if (iA >= 0 && iB >= 0) {
                order.subList(min(iA, iB), max(iA, iB) + 1).toSet()
            } else {
                setOf(hitId)
            }
            controller.lastObjectPickAnchor = hitId
            doc.state = doc.state.withSelection(doc.state.selectedIds + range, activeId = hitId)
            doc.navigation.recordCurrent()
            doc.requestRender()
        }
        else -> {
            controller.lastObjectPickAnchor = hitId
            doc.actions.selectObject(hitId, additive = false)
        }
    }
}

private fun isSelectionBitSet(words: MemorySegment, wordCount: Int, idx: Int): Boolean {
    val wIdx = idx ushr WORD_SHIFT
    if (wIdx !in 0 until wordCount) return false
    val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
    return (word and (1L shl (idx and WORD_MASK))) != 0L
}

private fun applySubPick(controller: Ditto3dInteractionController, scene: DittoScene, spec: SubPickSpec, find: () -> Pair<Int, Boolean>) {
    val (idx, wasSelected) = find()
    val keepExisting = spec.ctrl || spec.shift
    if (!keepExisting) {
        // Plain click clears all three sub-element domains so stale edges/verts never linger across domain switches.
        scene.edit.clearSelection(spec.meshId, SelectionDomain.Vertex)
        scene.edit.clearSelection(spec.meshId, SelectionDomain.Edge)
        scene.edit.clearSelection(spec.meshId, SelectionDomain.Face)
    }
    if (idx < 0) {
        if (!keepExisting) controller.lastSubPickAnchor = null
        return
    }
    when {
        spec.ctrl -> {
            val selectNow = !wasSelected
            scene.edit.setSelected(spec.meshId, spec.domain, idx, selectNow)
            if (selectNow) controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        spec.shift -> {
            val anchor = controller.lastSubPickAnchor
            val chained = if (anchor != null && anchor.canChainTo(spec.meshId, spec.domain, idx)) {
                scene.edit.selectShortestPath(spec.meshId, spec.domain, anchor.index, idx)
            } else {
                0
            }
            if (chained <= 0) {
                scene.edit.setSelected(spec.meshId, spec.domain, idx, true)
            }
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
        else -> {
            scene.edit.setSelected(spec.meshId, spec.domain, idx, true)
            controller.lastSubPickAnchor = SubPickAnchor(spec.meshId, spec.domain, idx)
        }
    }
}

private data class SubPickRequest(
    val meshId: Long,
    val ctx: EditContext,
    val normX: Float,
    val normY: Float,
    val shift: Boolean,
    val ctrl: Boolean,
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
        doc.actor.runOnKernel { scene ->
            scene.setMode(req.meshId, MeshMode.Edit)
            val ov = scene.views.syncEditOverlay(req.meshId)
            when (req.ctx) {
                EditContext.Vertex -> applySubPick(
                    controller,
                    scene,
                    SubPickSpec(req.meshId, SelectionDomain.Vertex, req.shift, req.ctrl),
                ) {
                    val idx = scene.surface.pickElementNdc(req.meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = false)
                    idx to (idx >= 0 && isSelectionBitSet(ov.selection.vertSelectWords, ov.selection.vertSelectWordCount, idx))
                }
                EditContext.Edge -> applySubPick(controller, scene, SubPickSpec(req.meshId, SelectionDomain.Edge, req.shift, req.ctrl)) {
                    val idx = scene.surface.pickElementNdc(req.meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = true)
                    val already = idx in 0 until ov.edges.edgeCount &&
                        (ov.edges.edgeFlags.get(ValueLayout.JAVA_BYTE, idx.toLong()).toInt() and 1) != 0
                    idx to already
                }
                EditContext.Face -> applySubPick(controller, scene, SubPickSpec(req.meshId, SelectionDomain.Face, req.shift, req.ctrl)) {
                    val hit = scene.views.raycastScene(
                        RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                    )
                    val idx = if (hit != null && hit.meshId == req.meshId) hit.hit.faceIndex else -1
                    idx to (idx >= 0 && isSelectionBitSet(ov.selection.faceSelectWords, ov.selection.faceSelectWordCount, idx))
                }
                else -> Unit
            }
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
        doc.requestRender()
    }
}

private const val MIN_BRUSH_STRENGTH = 0.05f
private const val MIN_LASSO_FLOATS = 6
private const val MIN_POLY_VERTS = 3

internal fun Ditto3dInteractionController.clearSubPickAnchor() {
    lastSubPickAnchor = null
}

internal fun Ditto3dInteractionController.selectObjectWithModifiers(id: Long, shift: Boolean, ctrl: Boolean) =
    applyObjectPick(this, id, shift, ctrl)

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
    val editCtx = if (doc.state.macroMode == MacroMode.Uv) {
        doc.state.editContext.takeIf(::isSubElementCtx) ?: EditContext.Face
    } else {
        doc.state.editContext
    }
    val selectedMeshes = doc.state.selectedIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
    if (selectedMeshes.isNotEmpty() && isSubElementCtx(editCtx)) {
        val domain = domainForEditCtx(editCtx)
        val vp = doc.camera.viewProjectionMatrix(doc.viewportAspect())
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = BoxSelectQuery(vp, domain, minNx * 2f - 1f, 1f - maxNy * 2f, maxNx * 2f - 1f, 1f - minNy * 2f, op, xray)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (id in selectedMeshes) {
                    scene.setMode(id, MeshMode.Edit)
                    scene.edit.selectBoxNdc(id, query)
                }
            }
            if (doc.state.macroMode == MacroMode.Uv) doc.studio.refreshUvPreview()
            doc.requestRender()
        }
        return
    }
    selectObjectsByScreenPredicate(doc, op) { nx, ny -> nx in minNx..maxNx && ny in minNy..maxNy }
}

private fun performCircleSelect(doc: Ditto3dDocument, spec: CircleSelectSpec) {
    if (doc.state.macroMode != MacroMode.Model) return
    val op = if (spec.ctrl) SelectionOp.Subtract else SelectionOp.Add
    val editCtx = doc.state.editContext
    val selectedMeshes = doc.state.selectedIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
    val aspect = doc.viewportAspect()
    val cx = spec.normX * 2f - 1f
    val cy = 1f - spec.normY * 2f
    if (selectedMeshes.isNotEmpty() && isSubElementCtx(editCtx)) {
        val domain = domainForEditCtx(editCtx)
        val vp = doc.camera.viewProjectionMatrix(aspect)
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = CircleSelectQuery(vp, domain, cx, cy, spec.radiusNdc, aspect, op, xray)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (id in selectedMeshes) {
                    scene.setMode(id, MeshMode.Edit)
                    scene.edit.selectCircleNdc(id, query)
                }
            }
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
    val editCtx = doc.state.editContext
    val selectedMeshes = doc.state.selectedIds.ifEmpty { listOfNotNull(doc.state.activeObjectId) }
    if (selectedMeshes.isNotEmpty() && isSubElementCtx(editCtx)) {
        val domain = domainForEditCtx(editCtx)
        val vp = doc.camera.viewProjectionMatrix(doc.viewportAspect())
        val xray = doc.state.viewportPrefs.xraySelection ||
            doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode) == ShadingMode.XRay
        val query = LassoSelectQuery(vp, domain, polyNdc, op, xray)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (id in selectedMeshes) {
                    scene.setMode(id, MeshMode.Edit)
                    scene.edit.selectLassoNdc(id, query)
                }
            }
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
    doc.clearSubSelectionsForRemoved(prev - next)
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

private fun updateDirectMeshSurface(
    doc: Ditto3dDocument,
    activeId: Long,
    srv: com.isycat.ditto3d.kernel.SurfaceRenderView,
    ov: com.isycat.ditto3d.kernel.EditOverlayView?,
    topoRv: com.isycat.ditto3d.kernel.ZeroCopyRenderView?,
) {
    val current = doc.directMeshInputs
    val idx = current.indexOfFirst { it.id == activeId }
    if (idx < 0) return
    val updated = ArrayList(current)
    val prev = current[idx]
    updated[idx] = prev.copy(
        surfaceView = srv,
        overlayView = ov ?: prev.overlayView,
        overlayRenderView = topoRv ?: prev.overlayRenderView,
    )
    doc.directMeshInputs = updated
}

private class RakeStrokeSpec(val prevDab: Vec3, val targetPos: Vec3, val radius: Float)

private fun applyTopologyRakeIfActive(scene: DittoScene, activeId: Long, strength: Float, rake: RakeStrokeSpec) {
    if (strength <= RAKE_STRENGTH_EPS) return
    val move = rake.targetPos - rake.prevDab
    scene.sculpt.topologyRake(
        activeId,
        TopologyRakeParams(
            cx = rake.targetPos.x,
            cy = rake.targetPos.y,
            cz = rake.targetPos.z,
            dx = move.x,
            dy = move.y,
            dz = move.z,
            radius = rake.radius,
            strength = strength,
        ),
    )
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
