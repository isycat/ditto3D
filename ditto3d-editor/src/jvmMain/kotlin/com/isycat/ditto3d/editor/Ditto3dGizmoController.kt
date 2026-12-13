package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.ProportionalMoveSpec
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.proportionalTranslate
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.GizmoRotatePreview
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

private class PendingGizmoStep(val id: Long, val mat: FloatArray, val useProp: Boolean, val stepDelta: Vec3, val inSubEdit: Boolean)

/**
 * Interactive 3D Move / Rotate / Scale handle controller with ray-axis / ray-plane drag,
 * Ctrl large-step and Shift fine-precision snapping, coalesced kernel updates (zero coroutine
 * pile-up on 1.5M+ triangle meshes), and live HeadsUp delta readout.
 */
internal class Ditto3dGizmoController(private val doc: Ditto3dDocument) {
    private var dragMeshId: Long? = null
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
    private val dragInFlight = AtomicBoolean(false)
    private val pendingDragStep = AtomicReference<PendingGizmoStep?>(null)

    val isActive: Boolean get() = dragMeshId != null

    fun updateHover(normX: Float, normY: Float) {
        val origin = doc.activeGizmoOrigin()
        val mode = doc.state.gizmoMode
        if (origin == null || mode == GizmoMode.Select) {
            doc.gizmoLitPart = null
            return
        }
        val px = Offset(normX * doc.viewportWidthPx(), normY * doc.viewportHeightPx())
        doc.gizmoLitPart = ViewportHandles.hitTest(
            GizmoHitQuery(mode, origin, doc.camera, doc.viewportWidthPx(), doc.viewportHeightPx(), px),
        )
    }

    fun beginDrag(normX: Float, normY: Float) {
        val obj = doc.state.activeObject() ?: return
        val origin = doc.activeGizmoOrigin() ?: obj.bounds.center
        val cam = doc.camera
        val px = Offset(normX * doc.viewportWidthPx(), normY * doc.viewportHeightPx())
        val hitPart = ViewportHandles.hitTest(
            GizmoHitQuery(doc.state.gizmoMode, origin, cam, doc.viewportWidthPx(), doc.viewportHeightPx(), px),
        ) ?: return

        dragMeshId = obj.id
        dragMode = doc.state.gizmoMode
        part = hitPart
        pivot = origin
        doc.liveGizmoOrigin = origin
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
        val rawDir = ringPlane?.let { it - origin } ?: Vec3.ZERO
        startRotateDir = if (rawDir.length() > MIN_PIVOT_DIST) rawDir.normalized() else orthogonalRef(rotAxis)
        val planeNorm = ViewportHandles.planeNormal(hitPart, cam.facing())
        val planeHit = ViewportHandles.intersectPlane(ray.origin, ray.direction, origin, planeNorm) ?: origin
        startPlaneHit = planeHit
        startDist = max((planeHit - origin).length(), MIN_PIVOT_DIST)

        usedTempSelectAll = doc.state.editContext !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        lastAppliedDelta = Vec3.ZERO
        lastMoveScalar = 0f
        lastScaleMul = Vec3(1f, 1f, 1f)
        lastScaleScalar = 1f
        lastRotDeltaDeg = Vec3.ZERO
        lastRotScalar = 0f
        hasDragged = false
        doc.transformDialog = null
        pendingDragStep.set(null)
        val wholeMesh = usedTempSelectAll
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                if (wholeMesh) {
                    // Whole-object drag operates directly on all vertices without building a HalfEdgeMesh!
                    scene.edit.clearSelection(obj.id, SelectionDomain.Vertex)
                    scene.edit.clearSelection(obj.id, SelectionDomain.Edge)
                    scene.edit.clearSelection(obj.id, SelectionDomain.Face)
                } else {
                    scene.setMode(obj.id, MeshMode.Edit)
                }
                scene.edit.beginTransformDrag(obj.id)
            }
        }
    }

    fun continueDrag(event: ViewportDragEvent) {
        val id = dragMeshId ?: return
        hasDragged = true
        val ray = doc.camera.screenRay(event.normX, event.normY, doc.viewportAspect())
        val (mat, readout) = computeTransform(dragMode, ray, event.ctrl, event.shift)
        if (dragMode == GizmoMode.Move) {
            doc.liveGizmoOrigin = pivot + Vec3(mat[TX_INDEX], mat[TY_INDEX], mat[TZ_INDEX])
        }
        doc.liveHeadsUp = readout
        doc.liveHeadsUpNote = when {
            event.ctrl -> Ditto3dStrings.headsUpLargeSteps()
            event.shift -> Ditto3dStrings.headsUpFine()
            else -> null
        }
        val prop = doc.state.proportionalEdit
        val useProp = prop.enabled && !usedTempSelectAll && dragMode == GizmoMode.Move
        val stepDelta = Vec3(mat[TX_INDEX] - lastAppliedDelta.x, mat[TY_INDEX] - lastAppliedDelta.y, mat[TZ_INDEX] - lastAppliedDelta.z)
        if (useProp) lastAppliedDelta = Vec3(mat[TX_INDEX], mat[TY_INDEX], mat[TZ_INDEX])
        val step = PendingGizmoStep(id, mat, useProp, stepDelta, !usedTempSelectAll)
        pendingDragStep.set(step)
        drainDragStep()
    }

    private fun drainDragStep() {
        val step = pendingDragStep.getAndSet(null) ?: return
        if (!dragInFlight.compareAndSet(false, true)) {
            pendingDragStep.compareAndSet(null, step)
            return
        }
        val prop = doc.state.proportionalEdit
        doc.context.scope.launch {
            try {
                val (srv, ov, topoRv) = doc.actor.runOnKernel { scene ->
                    if (step.useProp) {
                        val falloff = FalloffCurve.entries.getOrElse(prop.falloffOrdinal) { FalloffCurve.Smooth }
                        scene.edit.proportionalTranslate(
                            step.id,
                            ProportionalMoveSpec(
                                step.stepDelta.x,
                                step.stepDelta.y,
                                step.stepDelta.z,
                                prop.radius,
                                falloff,
                                prop.connectedOnly,
                            ),
                        )
                    } else {
                        scene.edit.updateTransformDrag(step.id, step.mat)
                    }
                    val s = scene.surface.syncSurfaceRenderView(step.id)
                    val o = if (step.inSubEdit) scene.views.syncEditOverlay(step.id) else null
                    val r = if (step.inSubEdit) scene.views.syncRenderView(step.id) else null
                    Triple(s, o, r)
                }
                doc.directMeshInputs = doc.directMeshInputs.map { input ->
                    if (input.id == step.id) input.copy(surfaceView = srv, overlayView = ov, overlayRenderView = topoRv) else input
                }
                doc.requestFastRender()
            } finally {
                dragInFlight.set(false)
                if (pendingDragStep.get() != null) drainDragStep()
            }
        }
    }

    fun finishDrag(commit: Boolean) {
        val id = dragMeshId ?: return
        val tempAll = usedTempSelectAll
        val mode = dragMode
        val shouldCommit = commit || hasDragged
        val finalScaleMul = lastScaleMul
        val finalRotDelta = lastRotDeltaDeg
        val finalPending = pendingDragStep.getAndSet(null)
        maybeOpenTransformDialog(id, shouldCommit)
        dragMeshId = null
        hasDragged = false
        doc.gizmoLitPart = null
        doc.liveHeadsUp = ""
        doc.liveHeadsUpNote = null
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                if (shouldCommit && finalPending != null && !finalPending.useProp) {
                    scene.edit.updateTransformDrag(id, finalPending.mat)
                }
                if (shouldCommit) scene.edit.endTransformDrag(id) else scene.edit.cancelTransformDrag(id)
                doc.actor.summarizeSync(scene, id)
            }
            doc.state = doc.state.withUpdatedObject(id) { obj ->
                val nextScale = if (shouldCommit && tempAll && mode == GizmoMode.Scale) {
                    Vec3(
                        (obj.scale.x * finalScaleMul.x).coerceAtLeast(MIN_SCALE),
                        (obj.scale.y * finalScaleMul.y).coerceAtLeast(MIN_SCALE),
                        (obj.scale.z * finalScaleMul.z).coerceAtLeast(MIN_SCALE),
                    )
                } else {
                    obj.scale
                }
                val nextRot = if (shouldCommit && tempAll && mode == GizmoMode.Rotate) {
                    obj.rotationDeg + finalRotDelta
                } else {
                    obj.rotationDeg
                }
                obj.copy(
                    location = summary.bounds.center,
                    rotationDeg = nextRot,
                    scale = nextScale,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            if (shouldCommit) doc.undo.record(createMeshUndoEdit(doc, mode.name, id))
            doc.liveGizmoOrigin = null
            doc.gizmoRotatePreview = null
            doc.requestRender()
        }
    }

    private fun maybeOpenTransformDialog(id: Long, shouldCommit: Boolean) {
        if (dragMode == GizmoMode.Select) return
        val isAxisClick = !hasDragged && part in AXIS_PARTS
        if (!isAxisClick && !(hasDragged && shouldCommit)) return
        val appliedVal = when (dragMode) {
            GizmoMode.Move -> lastMoveScalar
            GizmoMode.Rotate -> lastRotScalar
            GizmoMode.Scale -> lastScaleScalar
            GizmoMode.Select -> 0f
        }
        val initVal = when {
            hasDragged -> appliedVal
            dragMode == GizmoMode.Scale -> 1f
            else -> 0f
        }
        doc.transformDialog = Ditto3dTransformDialog(id, dragMode, part, pivot, usedTempSelectAll, initVal)
    }

    private fun computeTransform(mode: GizmoMode, ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> = when (mode) {
        GizmoMode.Move -> computeMove(ray, snapLarge, fine)
        GizmoMode.Rotate -> computeRotate(ray, snapLarge, fine)
        GizmoMode.Scale -> computeScale(ray, snapLarge, fine)
        GizmoMode.Select -> identityMat4() to ""
    }

    private fun computeMove(ray: Ray3, snapLarge: Boolean, fine: Boolean): Pair<FloatArray, String> {
        val axisDir = ViewportHandles.axisDirection(part)
        val delta = if (axisDir != null) {
            val nowParam = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, pivot, axisDir) ?: startParam
            axisDir * snapStep(nowParam - startParam, MOVE_SNAP_LARGE, MOVE_SNAP_FINE, snapLarge, fine)
        } else {
            val planeNorm = ViewportHandles.planeNormal(part, doc.camera.facing())
            val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, pivot, planeNorm) ?: startPlaneHit
            val raw = hit - startPlaneHit
            Vec3(
                snapStep(raw.x, MOVE_SNAP_LARGE, MOVE_SNAP_FINE, snapLarge, fine),
                snapStep(raw.y, MOVE_SNAP_LARGE, MOVE_SNAP_FINE, snapLarge, fine),
                snapStep(raw.z, MOVE_SNAP_LARGE, MOVE_SNAP_FINE, snapLarge, fine),
            )
        }
        val label = if (axisDir != null) {
            lastMoveScalar = delta.dot(axisDir)
            "Move ${axisName(part)}  ${formatSignedDelta(lastMoveScalar)}"
        } else {
            lastMoveScalar = delta.length()
            "Move  ${formatSignedDelta(delta.x)}, ${formatSignedDelta(delta.y)}, ${formatSignedDelta(delta.z)}"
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
        return rotationAroundPivotMat4(pivot, axis, angleRad) to "Rotate ${axisName(part)}  ${formatSignedDelta(deg)}°"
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
        return scaleAroundPivotMat4(pivot, sx, sy, sz) to "Scale ${axisName(part)}  ${"%.2f".format(factor)}×"
    }

    private companion object {
        const val MIN_PIVOT_DIST = 0.05f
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

private const val AXIS_POLE_DOT = 0.9f
private const val HALF_TURN_DEG = 180f
private const val FULL_TURN_DEG = 360f

private fun snapStep(value: Float, largeStep: Float, fineStep: Float, snapLarge: Boolean, fine: Boolean): Float = when {
    snapLarge -> round(value / largeStep) * largeStep
    fine -> round(value / fineStep) * fineStep
    else -> value
}

private fun axisName(part: GizmoPartId): String = when (part) {
    GizmoPartId.AxisX -> "X"
    GizmoPartId.AxisY -> "Y"
    GizmoPartId.AxisZ -> "Z"
    GizmoPartId.PlaneXY -> "XY"
    GizmoPartId.PlaneYZ -> "YZ"
    GizmoPartId.PlaneXZ -> "XZ"
    GizmoPartId.Center -> ""
}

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

private fun formatSignedDelta(v: Float): String = if (v >= 0f) "+%.2f".format(v) else "%.2f".format(v)

internal fun createMeshUndoEdit(doc: Ditto3dDocument, label: String, id: Long): Edit = object : Edit {
    override val name: String = label
    override fun apply() {
        doc.context.scope.launch {
            val s = doc.actor.runOnKernel { scene ->
                scene.history.redo(id)
                doc.actor.summarizeSync(scene, id)
            }
            applyUndoSummary(doc, id, s)
        }
    }

    override fun revert() {
        doc.context.scope.launch {
            val s = doc.actor.runOnKernel { scene ->
                scene.history.undo(id)
                doc.actor.summarizeSync(scene, id)
            }
            applyUndoSummary(doc, id, s)
        }
    }
}

private fun applyUndoSummary(doc: Ditto3dDocument, id: Long, s: com.isycat.ditto3d.core.MeshSummary) {
    doc.state = doc.state.withUpdatedObject(id) {
        it.copy(
            location = s.bounds.center,
            vertexCount = s.vertexCount,
            triangleCount = s.triangleCount,
            edgeCount = s.edgeCount,
            bounds = s.bounds,
        )
    }
    doc.requestRender()
}

internal fun identityMat4(): FloatArray = floatArrayOf(
    1f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f,
    0f, 0f, 1f, 0f,
    0f, 0f, 0f, 1f,
)

private const val TX_INDEX = 12
private const val TY_INDEX = 13
private const val TZ_INDEX = 14

internal fun translationMat4(dx: Float, dy: Float, dz: Float): FloatArray = floatArrayOf(
    1f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f,
    0f, 0f, 1f, 0f,
    dx, dy, dz, 1f,
)

internal fun rotationAroundPivotMat4(pivot: Vec3, axis: Vec3, angleRad: Float): FloatArray {
    val a = axis.normalized()
    val c = cos(angleRad)
    val s = sin(angleRad)
    val t = 1f - c
    val r00 = t * a.x * a.x + c
    val r01 = t * a.x * a.y - s * a.z
    val r02 = t * a.x * a.z + s * a.y
    val r10 = t * a.x * a.y + s * a.z
    val r11 = t * a.y * a.y + c
    val r12 = t * a.y * a.z - s * a.x
    val r20 = t * a.x * a.z - s * a.y
    val r21 = t * a.y * a.z + s * a.x
    val r22 = t * a.z * a.z + c
    val tx = pivot.x - (r00 * pivot.x + r01 * pivot.y + r02 * pivot.z)
    val ty = pivot.y - (r10 * pivot.x + r11 * pivot.y + r12 * pivot.z)
    val tz = pivot.z - (r20 * pivot.x + r21 * pivot.y + r22 * pivot.z)
    return floatArrayOf(
        r00, r10, r20, 0f,
        r01, r11, r21, 0f,
        r02, r12, r22, 0f,
        tx, ty, tz, 1f,
    )
}

internal fun scaleAroundPivotMat4(pivot: Vec3, sx: Float, sy: Float, sz: Float): FloatArray = floatArrayOf(
    sx, 0f, 0f, 0f,
    0f, sy, 0f, 0f,
    0f, 0f, sz, 0f,
    pivot.x * (1f - sx), pivot.y * (1f - sy), pivot.z * (1f - sz), 1f,
)
