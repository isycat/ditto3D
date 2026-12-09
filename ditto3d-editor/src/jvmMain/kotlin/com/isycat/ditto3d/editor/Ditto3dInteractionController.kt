package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

/**
 * Handles all continuous 3D viewport interactions on the kernel worker thread:
 * - Sculpting with fixed manifold Dyntopo + atomic full-snapshot Ctrl+Z undo + 3D brush ring
 * - Material/vertex painting in Paint mode
 * - Screen-constant 3D Move / Rotate / Scale gizmos with exact 1:1 ray-axis / ray-plane drag
 * - Object, Vertex, Edge, and Face picking with live GPU selection highlighting
 */
internal class Ditto3dInteractionController(private val doc: Ditto3dDocument) {
    private var sculptMeshId: Long? = null
    private var strokeNormal: Vec3 = Vec3.UNIT_Y

    private var gizmoDragMeshId: Long? = null
    private var gizmoPart: GizmoPartId = GizmoPartId.Center
    private var gizmoPivot: Vec3 = Vec3.ZERO
    private var gizmoStartParam: Float = 0f
    private var gizmoStartPlaneHit: Vec3 = Vec3.ZERO
    private var gizmoStartAngle: Float = 0f
    private var gizmoStartDist: Float = 1f
    private var gizmoUsedTempSelectAll: Boolean = false

    fun onHover(normX: Float, normY: Float) {
        if (doc.state.macroMode != MacroMode.Model) return
        val toolMode = doc.state.toolMode
        if (toolMode == ModelToolMode.Sculpt || toolMode == ModelToolMode.Paint) {
            doc.gizmoLitPart = null
            updateBrushHover(normX, normY)
            return
        }
        if (doc.sculptCursor != null) {
            doc.sculptCursor = null
            doc.requestRender()
        }
        updateGizmoHover(normX, normY)
    }

    private fun updateGizmoHover(normX: Float, normY: Float) {
        val origin = doc.activeGizmoOrigin()
        val mode = doc.state.gizmoMode
        if (origin == null || mode == GizmoMode.Select) {
            doc.gizmoLitPart = null
            return
        }
        val px = Offset(normX * doc.viewportWidthPx(), normY * doc.viewportHeightPx())
        doc.gizmoLitPart = ViewportHandles.hitTest(
            GizmoHitQuery(mode, origin, doc.state.camera, doc.viewportWidthPx(), doc.viewportHeightPx(), px),
        )
    }

    private fun updateBrushHover(normX: Float, normY: Float) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val radius = doc.state.brushPrefs.radius
        val ticket = doc.hoverTicket.incrementAndGet()
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (doc.hoverTicket.get() != ticket) return@launch
            doc.sculptCursor = hit?.let {
                SculptCursorState(
                    center = Vec3(it.hit.posX, it.hit.posY, it.hit.posZ),
                    normal = Vec3(it.hit.normX, it.hit.normY, it.hit.normZ),
                    radius = radius,
                    stroking = false,
                )
            }
            doc.requestRender()
        }
    }

    fun onHoverExit() {
        doc.gizmoLitPart = null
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
            ModelToolMode.MeshEdit -> {
                if (doc.state.gizmoMode != GizmoMode.Select) {
                    beginGizmoDrag(normX, normY)
                }
            }
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.state.macroMode != MacroMode.Model) return
        when (doc.state.toolMode) {
            ModelToolMode.Sculpt -> continueBrushStroke(event.normX, event.normY, event.shift, event.ctrl, paintMode = false)
            ModelToolMode.Paint -> continueBrushStroke(event.normX, event.normY, event.shift, event.ctrl, paintMode = true)
            ModelToolMode.MeshEdit -> if (gizmoDragMeshId != null) continueGizmoDrag(event)
        }
    }

    fun cancelActiveDrag(): Boolean {
        if (gizmoDragMeshId != null) {
            finishGizmoDrag(commit = false)
            return true
        }
        if (sculptMeshId != null) {
            finishBrushStroke()
            doc.undo.undo()
            return true
        }
        return false
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        if (sculptMeshId != null) {
            finishBrushStroke()
        }
        if (gizmoDragMeshId != null) {
            finishGizmoDrag(commit = wasDrag)
        }
    }

    fun onPrimaryClick(normX: Float, normY: Float, additive: Boolean) {
        if (doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.MeshEdit) return
        val editCtx = doc.state.editContext
        val activeId = doc.state.activeObjectId
        if (activeId != null && isSubElementContext(editCtx)) {
            pickSubElement(activeId, editCtx, normX, normY, additive)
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
                doc.actions.selectObject(hit.meshId, additive = additive)
                doc.studio.refreshUvPreview()
            } else if (!additive) {
                doc.state = doc.state.withSelection(emptySet())
                doc.requestRender()
            }
        }
    }

    private fun pickSubElement(meshId: Long, ctx: EditContext, normX: Float, normY: Float, additive: Boolean) {
        val cam = doc.state.camera
        val aspect = doc.viewportAspect()
        val ndcX = normX * 2f - 1f
        val ndcY = 1f - normY * 2f
        val vp = cam.viewProjectionMatrix(aspect)
        val ray = cam.screenRay(normX, normY, aspect)
        doc.context.scope.launch {
            val pickedLabel = doc.actor.runOnKernel { scene ->
                scene.setMode(meshId, MeshMode.Edit)
                when (ctx) {
                    EditContext.Vertex -> {
                        val idx = scene.surface.pickElementNdc(meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = false)
                        if (!additive) scene.edit.clearSelection(meshId, SelectionDomain.Vertex)
                        if (idx >= 0) {
                            scene.edit.setSelected(meshId, SelectionDomain.Vertex, idx, true)
                            "Vertex #$idx"
                        } else {
                            null
                        }
                    }
                    EditContext.Edge -> {
                        val idx = scene.surface.pickElementNdc(meshId, vp, ndcX, ndcY, PICK_NDC_DIST, edge = true)
                        if (!additive) scene.edit.clearSelection(meshId, SelectionDomain.Edge)
                        if (idx >= 0) {
                            scene.edit.setSelected(meshId, SelectionDomain.Edge, idx, true)
                            "Edge #$idx"
                        } else {
                            null
                        }
                    }
                    EditContext.Face -> {
                        val hit = scene.views.raycastScene(
                            RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                        )
                        if (!additive) scene.edit.clearSelection(meshId, SelectionDomain.Face)
                        if (hit != null && hit.meshId == meshId && hit.hit.faceIndex >= 0) {
                            scene.edit.setSelected(meshId, SelectionDomain.Face, hit.hit.faceIndex, true)
                            "Face #${hit.hit.faceIndex}"
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }
            if (pickedLabel != null) {
                doc.announce(pickedLabel)
            }
            doc.requestRender()
        }
    }

    private fun beginBrushStroke(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, paintMode: Boolean) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = when {
            paintMode -> BrushKind.VertexPaint
            shift -> BrushKind.Smooth
            else -> doc.activeBrush
        }
        val params = BrushDabParams(
            kind = brush,
            radius = prefs.radius,
            strength = prefs.strength.coerceIn(0.05f, 1.0f),
            invert = ctrl,
            symmetryMask = if (prefs.symmetryX) SYMMETRY_X_BIT else 0,
        )
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            } ?: return@launch
            val targetId = hit.meshId
            sculptMeshId = targetId
            val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
            val hitNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
            strokeNormal = if (hitNorm.length() > NORM_EPS) hitNorm else Vec3.UNIT_Y
            doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, prefs.radius, stroking = true, inverted = ctrl)
            doc.actor.runOnKernel { scene ->
                scene.setMode(targetId, MeshMode.Sculpt)
                val dabPt = DabPoint(hitPos.x, hitPos.y, hitPos.z, strokeNormal.x, strokeNormal.y, strokeNormal.z)
                scene.sculpt.beginStroke(targetId, brush, hitPos.x, hitPos.y, hitPos.z)
                if (!paintMode && prefs.dyntopoEnabled) {
                    refineForBrush(scene, targetId, dabPt, prefs.radius)
                }
                scene.sculpt.dab(targetId, dabPt, params)
            }
            doc.requestRender()
        }
    }

    private fun continueBrushStroke(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, paintMode: Boolean) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = when {
            paintMode -> BrushKind.VertexPaint
            shift -> BrushKind.Smooth
            else -> doc.activeBrush
        }
        val params = BrushDabParams(
            kind = brush,
            radius = prefs.radius,
            strength = prefs.strength.coerceIn(0.05f, 1.0f),
            invert = ctrl,
            symmetryMask = if (prefs.symmetryX) SYMMETRY_X_BIT else 0,
        )
        doc.context.scope.launch {
            val activeId = sculptMeshId ?: return@launch
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            } ?: return@launch
            if (hit.meshId != activeId) return@launch
            val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
            val rawNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized()
            if (rawNorm.length() > NORM_EPS) {
                strokeNormal = (strokeNormal * NORM_SMOOTH_OLD + rawNorm * NORM_SMOOTH_NEW).normalized()
            }
            doc.sculptCursor = SculptCursorState(hitPos, strokeNormal, prefs.radius, stroking = true, inverted = ctrl)
            doc.actor.runOnKernel { scene ->
                val dabPt = DabPoint(hitPos.x, hitPos.y, hitPos.z, strokeNormal.x, strokeNormal.y, strokeNormal.z)
                if (!paintMode && prefs.dyntopoEnabled) {
                    val detail = max(prefs.radius * DYNTOPO_DETAIL_RATIO, MIN_DYNTOPO_DETAIL)
                    scene.sculpt.dyntopoRefine(activeId, dabPt, prefs.radius, detail)
                }
                scene.sculpt.strokeTo(activeId, dabPt, params, spacingRatio = prefs.strokeSpacing)
            }
            doc.requestRender()
        }
    }

    private fun finishBrushStroke() {
        val targetId = sculptMeshId ?: return
        val label = if (doc.state.toolMode == ModelToolMode.Paint) "Paint" else "Sculpt ${doc.activeBrush.name}"
        sculptMeshId = null
        doc.sculptCursor = doc.sculptCursor?.copy(stroking = false, inverted = false)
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
            doc.undo.record(meshUndoEdit(label, targetId))
            doc.requestRender()
        }
    }

    private fun beginGizmoDrag(normX: Float, normY: Float) {
        val obj = doc.state.activeObject() ?: return
        val origin = obj.bounds.center
        val cam = doc.state.camera
        val px = Offset(normX * doc.viewportWidthPx(), normY * doc.viewportHeightPx())
        val hitPart = ViewportHandles.hitTest(
            GizmoHitQuery(doc.state.gizmoMode, origin, cam, doc.viewportWidthPx(), doc.viewportHeightPx(), px),
        ) ?: return

        gizmoDragMeshId = obj.id
        gizmoPart = hitPart
        gizmoPivot = origin
        doc.gizmoLitPart = hitPart

        val ray = cam.screenRay(normX, normY, doc.viewportAspect())
        val axisDir = ViewportHandles.axisDirection(hitPart)
        if (axisDir != null) {
            gizmoStartParam = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, origin, axisDir) ?: 0f
            val ringPlane = ViewportHandles.intersectPlane(ray.origin, ray.direction, origin, axisDir)
            gizmoStartAngle = ringPlane?.let { angleInAxisPlane(it - origin, axisDir) } ?: 0f
        }
        val planeNorm = ViewportHandles.planeNormal(hitPart, cam.facing())
        val planeHit = ViewportHandles.intersectPlane(ray.origin, ray.direction, origin, planeNorm) ?: origin
        gizmoStartPlaneHit = planeHit
        gizmoStartDist = max((planeHit - origin).length(), MIN_PIVOT_DIST)

        val subElemMode = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        gizmoUsedTempSelectAll = !subElemMode
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.setMode(obj.id, MeshMode.Edit)
                if (gizmoUsedTempSelectAll) {
                    scene.edit.selectAll(obj.id, SelectionDomain.Vertex)
                }
                scene.edit.beginTransformDrag(obj.id)
            }
        }
    }

    private fun continueGizmoDrag(event: ViewportDragEvent) {
        val id = gizmoDragMeshId ?: return
        val cam = doc.state.camera
        val ray = cam.screenRay(event.normX, event.normY, doc.viewportAspect())
        val mode = doc.state.gizmoMode
        val (mat, readout) = computeGizmoTransform(mode, ray, snapLarge = event.ctrl, fine = event.shift)
        doc.liveHeadsUp = readout
        doc.liveHeadsUpNote = when {
            event.ctrl -> Ditto3dStrings.headsUpLargeSteps()
            event.shift -> Ditto3dStrings.headsUpFine()
            else -> null
        }
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.edit.updateTransformDrag(id, mat)
            }
            doc.requestRender()
        }
    }

    private fun computeGizmoTransform(
        mode: GizmoMode,
        ray: com.isycat.ditto3d.core.Ray3,
        snapLarge: Boolean,
        fine: Boolean,
    ): Pair<FloatArray, String> {
        val camFacing = doc.state.camera.facing()
        return when (mode) {
            GizmoMode.Move -> computeMoveTransform(ray, camFacing, snapLarge, fine)
            GizmoMode.Rotate -> computeRotateTransform(ray, camFacing, snapLarge, fine)
            GizmoMode.Scale -> computeScaleTransform(ray, camFacing, snapLarge, fine)
            GizmoMode.Select -> identityMat4() to ""
        }
    }

    private fun computeMoveTransform(
        ray: com.isycat.ditto3d.core.Ray3,
        camFacing: Vec3,
        snapLarge: Boolean,
        fine: Boolean,
    ): Pair<FloatArray, String> {
        val axisDir = ViewportHandles.axisDirection(gizmoPart)
        var delta = if (axisDir != null) {
            val cur = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, gizmoPivot, axisDir) ?: gizmoStartParam
            axisDir * (cur - gizmoStartParam)
        } else {
            val n = ViewportHandles.planeNormal(gizmoPart, camFacing)
            val cur = ViewportHandles.intersectPlane(ray.origin, ray.direction, gizmoPivot, n) ?: gizmoStartPlaneHit
            cur - gizmoStartPlaneHit
        }
        if (fine) delta *= FINE_SCALE
        if (snapLarge) delta = Vec3(snapStep(delta.x, SNAP_MOVE_STEP), snapStep(delta.y, SNAP_MOVE_STEP), snapStep(delta.z, SNAP_MOVE_STEP))
        val text = "Move  ${"%+.2f".format(delta.x)}, ${"%+.2f".format(delta.y)}, ${"%+.2f".format(delta.z)}"
        return translationMat4(delta.x, delta.y, delta.z) to text
    }

    private fun computeRotateTransform(
        ray: com.isycat.ditto3d.core.Ray3,
        camFacing: Vec3,
        snapLarge: Boolean,
        fine: Boolean,
    ): Pair<FloatArray, String> {
        val axisDir = ViewportHandles.axisDirection(gizmoPart) ?: camFacing
        val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, gizmoPivot, axisDir)
        var ang = if (hit != null) angleInAxisPlane(hit - gizmoPivot, axisDir) - gizmoStartAngle else 0f
        if (fine) ang *= FINE_SCALE
        if (snapLarge) ang = snapStep(ang, SNAP_ROTATE_RAD)
        return rotateAroundAxis(gizmoPivot, axisDir, ang) to "Rotate  ${"%+.1f".format(ang * RAD_TO_DEG)}°"
    }

    private fun computeScaleTransform(
        ray: com.isycat.ditto3d.core.Ray3,
        camFacing: Vec3,
        snapLarge: Boolean,
        fine: Boolean,
    ): Pair<FloatArray, String> {
        val axisDir = ViewportHandles.axisDirection(gizmoPart)
        val rawFactor = if (axisDir == null) {
            val hit = ViewportHandles.intersectPlane(ray.origin, ray.direction, gizmoPivot, camFacing) ?: gizmoStartPlaneHit
            (hit - gizmoPivot).length() / gizmoStartDist
        } else {
            val cur = ViewportHandles.closestParamOnAxis(ray.origin, ray.direction, gizmoPivot, axisDir) ?: gizmoStartParam
            val denom = if (kotlin.math.abs(gizmoStartParam) > MIN_PIVOT_DIST) gizmoStartParam else 1f
            cur / denom
        }
        var factor = if (fine) 1f + (rawFactor - 1f) * FINE_SCALE else rawFactor
        if (snapLarge) factor = snapStep(factor, SNAP_SCALE_STEP)
        factor = factor.coerceIn(MIN_SCALE_FACTOR, MAX_SCALE_FACTOR)
        val sx = if (axisDir == null || gizmoPart == GizmoPartId.AxisX) factor else 1f
        val sy = if (axisDir == null || gizmoPart == GizmoPartId.AxisY) factor else 1f
        val sz = if (axisDir == null || gizmoPart == GizmoPartId.AxisZ) factor else 1f
        return scaleAroundPivot(gizmoPivot, sx, sy, sz) to "Scale  ${"%.2f".format(factor)}×"
    }

    private fun isSubElementContext(ctx: EditContext): Boolean =
        ctx == EditContext.Vertex || ctx == EditContext.Edge || ctx == EditContext.Face

    private fun finishGizmoDrag(commit: Boolean) {
        val id = gizmoDragMeshId ?: return
        val mode = doc.state.gizmoMode
        val clearTemp = gizmoUsedTempSelectAll
        gizmoDragMeshId = null
        doc.gizmoLitPart = null
        doc.liveHeadsUp = ""
        doc.liveHeadsUpNote = null
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                if (commit) scene.edit.endTransformDrag(id) else scene.edit.cancelTransformDrag(id)
                if (clearTemp) {
                    scene.edit.clearSelection(id, SelectionDomain.Vertex)
                    scene.setMode(id, MeshMode.Object)
                }
                doc.actor.summarizeSync(scene, id)
            }
            doc.state = doc.state.withUpdatedObject(id) {
                it.copy(
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            }
            if (commit) {
                doc.undo.record(meshUndoEdit(mode.name, id))
            }
            doc.requestRender()
        }
    }

    private fun meshUndoEdit(label: String, targetId: Long): Edit = object : Edit {
        override val name: String = label
        override fun apply() {
            doc.context.scope.launch {
                val next = doc.actor.runOnKernel { scene ->
                    scene.history.redo(targetId)
                    doc.actor.summarizeSync(scene, targetId)
                }
                doc.state = doc.state.withUpdatedObject(targetId) {
                    it.copy(
                        location = next.bounds.center,
                        vertexCount = next.vertexCount,
                        triangleCount = next.triangleCount,
                        edgeCount = next.edgeCount,
                        bounds = next.bounds,
                    )
                }
                doc.announce("Redo $label")
                doc.requestRender()
            }
        }

        override fun revert() {
            doc.context.scope.launch {
                val prev = doc.actor.runOnKernel { scene ->
                    scene.history.undo(targetId)
                    doc.actor.summarizeSync(scene, targetId)
                }
                doc.state = doc.state.withUpdatedObject(targetId) {
                    it.copy(
                        location = prev.bounds.center,
                        vertexCount = prev.vertexCount,
                        triangleCount = prev.triangleCount,
                        edgeCount = prev.edgeCount,
                        bounds = prev.bounds,
                    )
                }
                doc.announce("Undo $label")
                doc.requestRender()
            }
        }
    }

    private fun refineForBrush(scene: com.isycat.ditto3d.kernel.DittoScene, meshId: Long, point: DabPoint, brushRadius: Float) {
        val detail = max(brushRadius * DYNTOPO_DETAIL_RATIO, MIN_DYNTOPO_DETAIL)
        val splits = scene.sculpt.dyntopoRefine(meshId, point, brushRadius, detail)
        if (splits == 0) {
            val boundsRadius = doc.state.objectById(meshId)?.bounds?.radius ?: 0f
            val wideRadius = max(brushRadius * COARSE_RADIUS_MULT, boundsRadius * COARSE_BOUNDS_MULT)
            if (scene.sculpt.dyntopoRefine(meshId, point, wideRadius, detail) > 0) {
                repeat(COARSE_REFINE_PASSES) {
                    scene.sculpt.dyntopoRefine(
                        meshId,
                        point,
                        max(brushRadius * LOCAL_REFINE_RADIUS_MULT, detail * LOCAL_REFINE_DETAIL_MULT),
                        detail,
                    )
                }
            }
        }
    }

    private companion object {
        const val SYMMETRY_X_BIT = 1
        const val PICK_NDC_DIST = 0.08f
        const val DYNTOPO_DETAIL_RATIO = 0.24f
        const val MIN_DYNTOPO_DETAIL = 0.04f
        const val COARSE_RADIUS_MULT = 3.0f
        const val COARSE_BOUNDS_MULT = 1.15f
        const val LOCAL_REFINE_RADIUS_MULT = 1.5f
        const val LOCAL_REFINE_DETAIL_MULT = 4.0f
        const val COARSE_REFINE_PASSES = 3
        const val MIN_SCALE_FACTOR = 0.08f
        const val MAX_SCALE_FACTOR = 10f
        const val MIN_PIVOT_DIST = 0.05f
        const val FINE_SCALE = 0.25f
        const val SNAP_MOVE_STEP = 0.5f
        const val SNAP_ROTATE_RAD = (15.0 * PI / 180.0).toFloat()
        const val SNAP_SCALE_STEP = 0.25f
        const val NORM_EPS = 1e-4f
        const val NORM_SMOOTH_OLD = 0.65f
        const val NORM_SMOOTH_NEW = 0.35f
        const val RAD_TO_DEG = (180.0 / PI).toFloat()

        fun snapStep(value: Float, step: Float): Float = round(value / step) * step

        fun angleInAxisPlane(v: Vec3, axis: Vec3): Float {
            val ref = if (kotlin.math.abs(axis.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
            val u = ref.cross(axis).normalized()
            val w = axis.cross(u).normalized()
            return atan2(v.dot(w), v.dot(u))
        }

        fun identityMat4(): FloatArray = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )

        fun translationMat4(tx: Float, ty: Float, tz: Float): FloatArray = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            tx, ty, tz, 1f,
        )

        fun rotateAroundAxis(pivot: Vec3, axisRaw: Vec3, angleRad: Float): FloatArray {
            val a = axisRaw.normalized()
            val c = cos(angleRad)
            val s = sin(angleRad)
            val omc = 1f - c
            val r00 = c + a.x * a.x * omc
            val r01 = a.x * a.y * omc - a.z * s
            val r02 = a.x * a.z * omc + a.y * s
            val r10 = a.y * a.x * omc + a.z * s
            val r11 = c + a.y * a.y * omc
            val r12 = a.y * a.z * omc - a.x * s
            val r20 = a.z * a.x * omc - a.y * s
            val r21 = a.z * a.y * omc + a.x * s
            val r22 = c + a.z * a.z * omc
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

        fun scaleAroundPivot(pivot: Vec3, sx: Float, sy: Float, sz: Float): FloatArray = floatArrayOf(
            sx, 0f, 0f, 0f,
            0f, sy, 0f, 0f,
            0f, 0f, sz, 0f,
            pivot.x * (1f - sx), pivot.y * (1f - sy), pivot.z * (1f - sz), 1f,
        )
    }
}
