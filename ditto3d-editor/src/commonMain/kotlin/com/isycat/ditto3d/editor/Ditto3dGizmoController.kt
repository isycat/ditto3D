package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.core.isSubElement
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.GizmoRotatePreview
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.round

private class PendingGizmoStep(val handles: HandleDrag, val mat: FloatArray, val useProp: Boolean, val inSubEdit: Boolean)

/**
 * Interactive 3D Move / Rotate / Scale handle controller with ray-axis / ray-plane drag,
 * Ctrl large-step and Shift fine-precision snapping, coalesced kernel updates (zero coroutine
 * pile-up on 1.5M+ triangle meshes), and live HeadsUp delta readout.
 */
internal class Ditto3dGizmoController(private val doc: Ditto3dDocument) {
    private var draggedId: Long? = null
    private var dragMode: GizmoMode = GizmoMode.Select
    private var part: GizmoPartId = GizmoPartId.Center
    private var pivot: Vec3 = Vec3.ZERO
    private var startParam: Float = 0f
    private var startPlaneHit: Vec3 = Vec3.ZERO
    private var startAngle: Float = 0f
    private var startRotateDir: Vec3 = Vec3.UNIT_X
    private var startDist: Float = 1f
    private var usedTempSelectAll: Boolean = false
    private var lastAppliedDelta: Vec3 = Vec3.ZERO
    private var lastMoveScalar: Float = 0f
    private var lastScaleMul: Vec3 = Vec3(1f, 1f, 1f)
    private var lastScaleScalar: Float = 1f
    private var lastRotDeltaDeg: Vec3 = Vec3.ZERO
    private var lastRotScalar: Float = 0f
    private var hasDragged: Boolean = false

    /** Which way the number beside the handle counts, or what it turns about. */
    private var lastWay: Vec3 = Vec3.UNIT_X
    private var dragInFlight = false
    private var dragStart: Job? = null
    private var pendingDragStep: PendingGizmoStep? = null

    val isActive: Boolean get() = draggedId != null

    fun updateHover(normX: Float, normY: Float) {
        doc.gizmoLitPart = if (doc.state.gizmoMode == GizmoMode.Select) null else partAt(normX, normY)
    }

    /** The part of the handles that is seen under the pointer, though the view may already be on its way elsewhere. */
    private fun partAt(normX: Float, normY: Float) = doc.shownGizmoOrigin()?.let { origin ->
        val (width, height) = doc.viewportWidthPx() to doc.viewportHeightPx()
        val at = Offset(normX * width, normY * height)
        ViewportHandles.hitTest(GizmoHitQuery(doc.state.gizmoMode, origin, doc.shownCamera, width, height, at, doc.viewportDensity))
    }

    fun beginDrag(normX: Float, normY: Float) {
        val obj = doc.state.activeObject() ?: return
        val origin = doc.activeGizmoOrigin() ?: return
        val cam = doc.camera
        val hitPart = partAt(normX, normY) ?: return

        usedTempSelectAll = !obj.isMesh || !doc.state.editContext.isSubElement
        draggedId = obj.id
        val moved = if (usedTempSelectAll) doc.rigOf(obj.id) else Rig(listOf(obj.id), emptyList())
        dragMode = doc.state.gizmoMode
        part = hitPart
        pivot = origin
        doc.liveGizmoOrigin = origin
        val handles = HandleDrag(origin, moved)
        doc.handleDrag = handles
        doc.gizmoRotatePreview = null
        doc.gizmoLitPart = hitPart

        val ray = cam.screenRay(normX, normY, doc.viewportAspect())
        val axisDir = ViewportHandles.axisDirection(hitPart)
        if (axisDir != null) {
            startParam = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, origin, axisDir) ?: 0f
        }
        val rotAxis = axisDir ?: cam.facing()
        val ringPlane = ViewportHandles.intersectPlane(ray.origin, ray.direction, origin, rotAxis)
        startAngle = ringPlane?.let { angleInAxisPlane(it - origin, rotAxis) } ?: 0f
        startRotateDir = (ringPlane?.minus(origin) ?: Vec3.ZERO).directionOr(rotAxis)
        val planeNorm = ViewportHandles.planeNormal(hitPart, cam.facing())
        val planeHit = ViewportHandles.intersectPlane(ray.origin, ray.direction, origin, planeNorm) ?: origin
        startPlaneHit = planeHit
        startDist = max((planeHit - origin).length(), MIN_PIVOT_DIST)

        lastAppliedDelta = Vec3.ZERO
        lastMoveScalar = 0f
        lastScaleMul = Vec3(1f, 1f, 1f)
        lastScaleScalar = 1f
        lastRotDeltaDeg = Vec3.ZERO
        lastRotScalar = 0f
        hasDragged = false
        pendingDragStep = null
        val wholeMesh = usedTempSelectAll
        lastWay = axisDir ?: cam.facing()
        showField(obj.id, dragged = true)
        dragInFlight = true
        dragStart = doc.context.scope.launch {
            try {
                // The kernel records the drag of a mesh by itself, but not that its skeleton went along.
                doc.history.beginGesture(EditScope(moved.meshes), opensEdit = moved.skeletons.isNotEmpty()) { endKernelDrag(handles) }
                doc.input.beginDrag(moved.meshes, wholeMesh)
            } finally {
                dragInFlight = false
                drainDragStep()
            }
        }
    }

    fun continueDrag(event: ViewportDragEvent) {
        val id = draggedId ?: return
        val handles = doc.handleDrag ?: return
        hasDragged = true
        val ray = doc.camera.screenRay(event.normX, event.normY, doc.viewportAspect())
        val (mat, readout) = computeTransform(dragMode, ray, event.ctrl, event.shift)
        if (dragMode == GizmoMode.Move) {
            doc.liveGizmoOrigin = pivot + Vec3(mat[TX_INDEX], mat[TY_INDEX], mat[TZ_INDEX])
        }
        doc.liveHeadsUp = readout
        showField(id, dragged = true)
        val prop = doc.state.proportionalEdit
        val useProp = prop.enabled && !usedTempSelectAll && dragMode == GizmoMode.Move
        val step = PendingGizmoStep(handles, mat, useProp, !usedTempSelectAll)
        pendingDragStep = step
        drainDragStep()
    }

    private fun drainDragStep() {
        if (dragInFlight) return
        val step = pendingDragStep ?: return
        pendingDragStep = null
        dragInFlight = true
        doc.context.scope.launch {
            try {
                applyStep(step)
            } finally {
                dragInFlight = false
                drainDragStep()
            }
        }
    }

    private suspend fun applyStep(step: PendingGizmoStep, finishing: Boolean = false) {
        // An edit in the middle of the drag has ended it.
        if (!finishing && !doc.history.inGesture) return
        val mat = resolveSnappedMoveMatrix(step)
        val prop = doc.state.proportionalEdit
        val move = if (step.useProp) {
            val delta = Vec3(mat[TX_INDEX], mat[TY_INDEX], mat[TZ_INDEX])
            val increment = delta - lastAppliedDelta
            lastAppliedDelta = delta
            ProportionalMoveSpec(
                increment.x,
                increment.y,
                increment.z,
                prop.radius,
                FalloffCurve.entries.getOrElse(prop.falloffOrdinal) { FalloffCurve.Smooth },
                prop.connectedOnly,
            )
        } else {
            null
        }
        doc.input.drag(step.handles.rig.meshes, mat, move, step.inSubEdit)
        step.handles.matrix = mat
    }

    fun finishDrag(commit: Boolean, cancelled: Boolean = false) {
        val id = draggedId ?: return
        val handles = doc.handleDrag ?: return
        val moved = handles.rig
        val tempAll = usedTempSelectAll
        val mode = dragMode
        val shouldCommit = !cancelled && (commit || hasDragged)
        val finalScaleMul = lastScaleMul
        val finalRotDelta = lastRotDeltaDeg
        val finalPending = pendingDragStep
        pendingDragStep = null
        val asksForNumber = if (hasDragged) shouldCommit else !cancelled && part in AXIS_PARTS
        when {
            asksForNumber -> showField(id, dragged = false)
            cancelled -> doc.closeTransformField()
            // A click on a handle without an axis shows no number, but the next digit may still open one.
            else -> {
                doc.transformField = null
                doc.transformFieldClosed = false
            }
        }
        draggedId = null
        hasDragged = false
        doc.gizmoLitPart = null
        doc.liveHeadsUp = ""
        val started = dragStart
        doc.context.scope.launch {
            try {
                started?.join()
                doc.history.endGesture(mode.toolLabel(), cancelled = !shouldCommit) {
                    if (shouldCommit && finalPending != null) applyStep(finalPending, finishing = true)
                    if (!shouldCommit) {
                        handles.waiting = emptySet()
                        doc.input.endDrag(moved.meshes, commit = false)
                    } else {
                        endKernelDrag(handles)
                    }
                    for (mesh in moved.meshes) doc.refreshGeometryAfterEdit(mesh)
                    // A drag sets only one of the two, and the other is as it began.
                    if (shouldCommit && tempAll) doc.noteTurnAndScale(moved, finalRotDelta, finalScaleMul)
                }
            } finally {
                doc.liveGizmoOrigin = null
                doc.handleDrag = null
                doc.gizmoRotatePreview = null
                doc.requestRender()
            }
        }
    }

    /** Ends the drag where it is now. The skeletons follow in one go, and are drawn as they are from then on. */
    private suspend fun endKernelDrag(handles: HandleDrag) {
        doc.input.endDrag(handles.rig.meshes, commit = true)
        val matrix = handles.matrix
        if (matrix != null && handles.waiting.isNotEmpty()) {
            doc.takeBonesAlong(handles.rig, matrix)
            for (id in handles.rig.skeletons) {
                doc.showMovedBones(id)
                handles.waiting -= id
            }
        }
    }

    private suspend fun resolveSnappedMoveMatrix(step: PendingGizmoStep): FloatArray {
        val snap = doc.state.snapSettings
        if (dragMode != GizmoMode.Move || !snap.enabled || snap.target == SnapTargetKind.Grid) return step.mat
        val rawDelta = Vec3(step.mat[TX_INDEX], step.mat[TY_INDEX], step.mat[TZ_INDEX])
        // What is dragged is no target. The kernel leaves out one mesh.
        val dragged = step.handles.rig.meshes.firstOrNull() ?: 0L
        val hit = doc.primitives.modeling.snapQuery(dragged, pivot + rawDelta, snap.target, snap.maxDistance) ?: return step.mat
        val axisDir = ViewportHandles.axisDirection(part)
        val snappedDelta = if (axisDir != null) axisDir * (hit.position - pivot).dot(axisDir) else hit.position - pivot
        doc.liveGizmoOrigin = pivot + snappedDelta
        return translationMat4(snappedDelta.x, snappedDelta.y, snappedDelta.z)
    }

    private fun showField(id: Long, dragged: Boolean) {
        if (dragMode == GizmoMode.Move && part !in AXIS_PARTS) {
            // One number says nothing of a move in a plane or across the view: none shows, and no digit opens one after it.
            doc.transformField = null
            doc.transformFieldClosed = true
            return
        }
        val value = when (dragMode) {
            GizmoMode.Move -> lastMoveScalar
            GizmoMode.Rotate -> lastRotScalar
            GizmoMode.Scale -> lastScaleScalar
            GizmoMode.Select -> return
        }
        doc.transformField = TransformField(id, dragMode, part, lastWay, pivot, usedTempSelectAll, value, dragged)
        doc.transformFieldClosed = false
    }

    private fun computeTransform(mode: GizmoMode, ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> = when (mode) {
        GizmoMode.Move -> computeMove(ray, snapLarge, fine)
        GizmoMode.Rotate -> computeRotate(ray, snapLarge, fine)
        GizmoMode.Scale -> computeScale(ray, snapLarge, fine)
        GizmoMode.Select -> identityMat4() to ""
    }

    private fun computeMove(ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> {
        val snap = doc.state.snapSettings
        val gridSnap = snap.enabled && snap.target == SnapTargetKind.Grid
        val largeStep = if (gridSnap) snap.gridStep else MOVE_SNAP_LARGE
        val useLarge = snapLarge || gridSnap
        val axisDir = ViewportHandles.axisDirection(part)
        val delta = if (axisDir != null) {
            val nowParam = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, pivot, axisDir) ?: startParam
            axisDir * snapStep(nowParam - startParam, largeStep, MOVE_SNAP_FINE, useLarge, fine)
        } else {
            val planeNorm = ViewportHandles.planeNormal(part, doc.camera.facing())
            val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, pivot, planeNorm) ?: startPlaneHit
            val raw = hit - startPlaneHit
            Vec3(
                snapStep(raw.x, largeStep, MOVE_SNAP_FINE, useLarge, fine),
                snapStep(raw.y, largeStep, MOVE_SNAP_FINE, useLarge, fine),
                snapStep(raw.z, largeStep, MOVE_SNAP_FINE, useLarge, fine),
            )
        }
        val label = if (axisDir != null) {
            lastMoveScalar = delta.dot(axisDir)
            doc.sceneLength().change(lastMoveScalar)
        } else {
            doc.sceneLength().change(delta)
        }
        return translationMat4(delta.x, delta.y, delta.z) to label
    }

    private fun computeRotate(ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> {
        val axis = ViewportHandles.axisDirection(part) ?: doc.camera.facing()
        val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, pivot, axis) ?: startPlaneHit
        val rawDeg = wrapAngleDeg((angleInAxisPlane(hit - pivot, axis) - startAngle) * RAD_TO_DEG)
        val deg = snapStep(rawDeg, ROT_SNAP_LARGE, ROT_SNAP_FINE, snapLarge, fine)
        val angleRad = deg * DEG_TO_RAD
        lastRotDeltaDeg = Vec3(axis.x * deg, axis.y * deg, axis.z * deg)
        lastRotScalar = deg
        doc.gizmoRotatePreview = GizmoRotatePreview(part, axis, startRotateDir, angleRad)
        return rotationAroundPivotMat4(pivot, axis, angleRad) to angleChange(deg)
    }

    private fun computeScale(ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> {
        val axisDir = ViewportHandles.axisDirection(part)
        val factor = if (axisDir != null) {
            val nowParam = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, pivot, axisDir) ?: startParam
            val raw = (1f + (nowParam - startParam) / max(startDist, MIN_PIVOT_DIST)).coerceIn(MIN_SCALE, MAX_SCALE)
            snapStep(raw, SCALE_SNAP_LARGE, SCALE_SNAP_FINE, snapLarge, fine)
        } else {
            val planeNorm = ViewportHandles.planeNormal(part, doc.camera.facing())
            val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, pivot, planeNorm) ?: startPlaneHit
            val raw = ((hit - pivot).length() / startDist).coerceIn(MIN_SCALE, MAX_SCALE)
            snapStep(raw, SCALE_SNAP_LARGE, SCALE_SNAP_FINE, snapLarge, fine)
        }
        val (sx, sy, sz) = when (part) {
            GizmoPartId.AxisX -> Triple(factor, 1f, 1f)
            GizmoPartId.AxisY -> Triple(1f, factor, 1f)
            GizmoPartId.AxisZ -> Triple(1f, 1f, factor)
            else -> Triple(factor, factor, factor)
        }
        lastScaleMul = Vec3(sx, sy, sz)
        lastScaleScalar = factor
        return scaleAroundPivotMat4(pivot, sx, sy, sz) to "×${NumberFormatter.decimal(factor.toDouble())}"
    }

    private companion object {
        val AXIS_PARTS = setOf(GizmoPartId.AxisX, GizmoPartId.AxisY, GizmoPartId.AxisZ)
        const val MIN_SCALE = 0.05f
        const val MAX_SCALE = 20f
        const val MOVE_SNAP_LARGE = 0.5f
        const val MOVE_SNAP_FINE = 0.05f
        const val ROT_SNAP_LARGE = 15f
        const val ROT_SNAP_FINE = 1f
        const val SCALE_SNAP_LARGE = 0.25f
        const val SCALE_SNAP_FINE = 0.05f
        const val RAD_TO_DEG = (180.0 / PI).toFloat()
        const val DEG_TO_RAD = (PI / 180.0).toFloat()
    }
}

private const val MIN_PIVOT_DIST = 0.05f
private const val AXIS_POLE_DOT = 0.9f
private const val HALF_TURN_DEG = 180f
private const val FULL_TURN_DEG = 360f

private fun snapStep(value: Float, largeStep: Float, fineStep: Float, snapLarge: Boolean, fine: Boolean): Float = when {
    snapLarge -> round(value / largeStep) * largeStep
    fine -> round(value / fineStep) * fineStep
    else -> value
}

/** The direction of this, or one square to [axis] where it is too short to have any. */
private fun Vec3.directionOr(axis: Vec3): Vec3 = if (length() > MIN_PIVOT_DIST) normalized() else orthogonalRef(axis)

private fun orthogonalRef(axis: Vec3): Vec3 {
    val ref = if (abs(axis.y) < AXIS_POLE_DOT) Vec3.UNIT_Y else Vec3.UNIT_X
    return ref.cross(axis).normalized()
}

private fun angleInAxisPlane(v: Vec3, axis: Vec3): Float {
    val ref = if (abs(axis.y) < AXIS_POLE_DOT) Vec3.UNIT_Y else Vec3.UNIT_X
    val u = ref.cross(axis).normalized()
    val w = axis.cross(u).normalized()
    return atan2(v.dot(w), v.dot(u))
}

private fun wrapAngleDeg(deg: Float): Float {
    var d = deg
    while (d > HALF_TURN_DEG) d -= FULL_TURN_DEG
    while (d < -HALF_TURN_DEG) d += FULL_TURN_DEG
    return d
}

private const val TX_INDEX = 12
private const val TY_INDEX = 13
private const val TZ_INDEX = 14

internal fun GizmoMode.toolLabel(): String = when (this) {
    GizmoMode.Select -> Ditto3dStrings.toolSelect()
    GizmoMode.Move -> Ditto3dStrings.toolMove()
    GizmoMode.Rotate -> Ditto3dStrings.toolRotate()
    GizmoMode.Scale -> Ditto3dStrings.toolScale()
}
