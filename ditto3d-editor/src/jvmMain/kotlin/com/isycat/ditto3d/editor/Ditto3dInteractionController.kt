package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ActiveToolKind
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportDragEvent
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Handles continuous viewport interactions on the kernel worker thread:
 * - Sculpt hover 3D brush ring + continuous drag strokes (`dyntopoRefine` + `strokeTo`)
 * - Interactive Move / Rotate / Scale gizmo drags (`EditTransformSession`)
 * - Click selection picking (`raycastScene`)
 */
internal class Ditto3dInteractionController(private val doc: Ditto3dDocument) {
    private var sculptMeshId: Long? = null
    private var gizmoDragMeshId: Long? = null
    private var gizmoAccumX: Float = 0f
    private var gizmoAccumY: Float = 0f
    private var gizmoPivot: Vec3 = Vec3.ZERO

    fun onHover(normX: Float, normY: Float) {
        if (doc.state.activeTool.kind != ActiveToolKind.SculptDraw) {
            if (doc.sculptCursor != null) {
                doc.sculptCursor = null
                doc.requestRender()
            }
            return
        }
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
        if (doc.sculptCursor != null && sculptMeshId == null) {
            doc.sculptCursor = null
            doc.requestRender()
        }
    }

    fun onPrimaryPress(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean, alt: Boolean) {
        if (alt) return
        if (doc.state.activeTool.kind == ActiveToolKind.SculptDraw) {
            beginSculptAt(normX, normY, shift, ctrl)
            return
        }
        if (doc.state.gizmoMode != GizmoMode.Select) {
            beginGizmoDrag()
        }
    }

    fun onPrimaryDrag(event: ViewportDragEvent) {
        if (doc.state.activeTool.kind == ActiveToolKind.SculptDraw) {
            continueSculptAt(event.normX, event.normY, event.shift, event.ctrl)
            return
        }
        if (gizmoDragMeshId != null) {
            continueGizmoDrag(event.dxPx, event.dyPx)
        }
    }

    fun onPrimaryRelease(wasDrag: Boolean) {
        if (sculptMeshId != null) {
            finishSculptStroke()
        }
        if (gizmoDragMeshId != null) {
            finishGizmoDrag(commit = wasDrag)
        }
    }

    fun onPrimaryClick(normX: Float, normY: Float, additive: Boolean) {
        if (doc.state.activeTool.kind == ActiveToolKind.SculptDraw) return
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

    private fun beginSculptAt(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = if (shift) BrushKind.Smooth else doc.activeBrush
        val params = BrushDabParams(
            kind = brush,
            radius = prefs.radius,
            strength = prefs.strength,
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
            val hitNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ)
            doc.sculptCursor = SculptCursorState(hitPos, hitNorm, prefs.radius, stroking = true, inverted = ctrl)
            doc.actor.runOnKernel { scene ->
                scene.setMode(targetId, MeshMode.Sculpt)
                if (prefs.dyntopoEnabled) {
                    refineForBrush(scene, targetId, DabPoint(hitPos.x, hitPos.y, hitPos.z, hitNorm.x, hitNorm.y, hitNorm.z), prefs.radius)
                }
                scene.sculpt.beginStroke(targetId, brush, hitPos.x, hitPos.y, hitPos.z)
                scene.sculpt.dab(
                    targetId,
                    DabPoint(hitPos.x, hitPos.y, hitPos.z, hitNorm.x, hitNorm.y, hitNorm.z),
                    params,
                )
            }
            doc.requestRender()
        }
    }

    private fun continueSculptAt(normX: Float, normY: Float, shift: Boolean, ctrl: Boolean) {
        val ray = doc.state.camera.screenRay(normX, normY, doc.viewportAspect())
        val prefs = doc.state.brushPrefs
        val brush = if (shift) BrushKind.Smooth else doc.activeBrush
        val params = BrushDabParams(
            kind = brush,
            radius = prefs.radius,
            strength = prefs.strength,
            invert = ctrl,
            symmetryMask = if (prefs.symmetryX) SYMMETRY_X_BIT else 0,
        )
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            } ?: return@launch
            val activeId = sculptMeshId ?: hit.meshId.also { sculptMeshId = it }
            val hitPos = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
            val hitNorm = Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ)
            doc.sculptCursor = SculptCursorState(hitPos, hitNorm, prefs.radius, stroking = true, inverted = ctrl)
            doc.actor.runOnKernel { scene ->
                if (hit.meshId == activeId) {
                    if (prefs.dyntopoEnabled) {
                        refineForBrush(
                            scene,
                            activeId,
                            DabPoint(hitPos.x, hitPos.y, hitPos.z, hitNorm.x, hitNorm.y, hitNorm.z),
                            prefs.radius,
                        )
                    }
                    scene.sculpt.strokeTo(
                        activeId,
                        DabPoint(hitPos.x, hitPos.y, hitPos.z, hitNorm.x, hitNorm.y, hitNorm.z),
                        params,
                        spacingRatio = prefs.strokeSpacing,
                    )
                }
            }
            doc.requestRender()
        }
    }

    private fun finishSculptStroke() {
        val targetId = sculptMeshId ?: return
        val brushName = doc.activeBrush.name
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
            doc.undo.record(meshUndoEdit("Sculpt $brushName", targetId))
            doc.requestRender()
        }
    }

    private fun beginGizmoDrag() {
        val obj = doc.state.activeObject() ?: return
        gizmoDragMeshId = obj.id
        gizmoAccumX = 0f
        gizmoAccumY = 0f
        gizmoPivot = obj.bounds.center
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.setMode(obj.id, MeshMode.Edit)
                scene.edit.selectAll(obj.id, SelectionDomain.Vertex)
                scene.edit.beginTransformDrag(obj.id)
            }
        }
    }

    private fun continueGizmoDrag(dxPx: Float, dyPx: Float) {
        val id = gizmoDragMeshId ?: return
        gizmoAccumX += dxPx
        gizmoAccumY += dyPx
        val mat = buildGizmoMatrix(doc.state.gizmoMode, gizmoAccumX, gizmoAccumY)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.edit.updateTransformDrag(id, mat)
            }
            doc.requestRender()
        }
    }

    private fun finishGizmoDrag(commit: Boolean) {
        val id = gizmoDragMeshId ?: return
        val mode = doc.state.gizmoMode
        gizmoDragMeshId = null
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                if (commit) scene.edit.endTransformDrag(id) else scene.edit.cancelTransformDrag(id)
                scene.edit.clearSelection(id, SelectionDomain.Vertex)
                scene.setMode(id, MeshMode.Object)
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

    private fun buildGizmoMatrix(mode: GizmoMode, accumX: Float, accumY: Float): FloatArray {
        val cam = doc.state.camera
        return when (mode) {
            GizmoMode.Move -> {
                val scale = cam.distance * GIZMO_MOVE_SCALE
                val delta = cam.right() * (accumX * scale) + cam.up() * (-accumY * scale)
                translationMat4(delta.x, delta.y, delta.z)
            }
            GizmoMode.Rotate -> {
                val angle = accumX * GIZMO_ROTATE_RAD_PER_PX
                rotateAroundPivotY(gizmoPivot, angle)
            }
            GizmoMode.Scale -> {
                val factor = (1f + accumX * GIZMO_SCALE_PER_PX).coerceIn(MIN_SCALE_FACTOR, MAX_SCALE_FACTOR)
                scaleAroundPivot(gizmoPivot, factor)
            }
            GizmoMode.Select -> identityMat4()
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
                        vertexCount = next.vertexCount,
                        triangleCount = next.triangleCount,
                        edgeCount = next.edgeCount,
                        bounds = next.bounds,
                    )
                }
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
                        vertexCount = prev.vertexCount,
                        triangleCount = prev.triangleCount,
                        edgeCount = prev.edgeCount,
                        bounds = prev.bounds,
                    )
                }
                doc.requestRender()
            }
        }
    }

    private fun refineForBrush(scene: com.isycat.ditto3d.kernel.DittoScene, meshId: Long, point: DabPoint, brushRadius: Float) {
        val detail = max(brushRadius * DYNTOPO_DETAIL_RATIO, MIN_DYNTOPO_DETAIL)
        var splits = scene.sculpt.dyntopoRefine(meshId, point, brushRadius, detail)
        if (splits == 0) {
            val boundsRadius = doc.state.objectById(meshId)?.bounds?.radius ?: 0f
            val wideRadius = max(brushRadius * COARSE_RADIUS_MULT, boundsRadius * COARSE_BOUNDS_MULT)
            splits = scene.sculpt.dyntopoRefine(meshId, point, wideRadius, detail)
            if (splits > 0) {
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
        const val DYNTOPO_DETAIL_RATIO = 0.24f
        const val MIN_DYNTOPO_DETAIL = 0.04f
        const val COARSE_RADIUS_MULT = 3.0f
        const val COARSE_BOUNDS_MULT = 1.15f
        const val LOCAL_REFINE_RADIUS_MULT = 1.5f
        const val LOCAL_REFINE_DETAIL_MULT = 4.0f
        const val COARSE_REFINE_PASSES = 3
        const val GIZMO_MOVE_SCALE = 0.0022f
        const val GIZMO_ROTATE_RAD_PER_PX = 0.01f
        const val GIZMO_SCALE_PER_PX = 0.004f
        const val MIN_SCALE_FACTOR = 0.1f
        const val MAX_SCALE_FACTOR = 10f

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

        fun rotateAroundPivotY(pivot: Vec3, angleRad: Float): FloatArray {
            val c = cos(angleRad)
            val s = sin(angleRad)
            val tx = pivot.x - (c * pivot.x + s * pivot.z)
            val tz = pivot.z - (-s * pivot.x + c * pivot.z)
            return floatArrayOf(
                c, 0f, -s, 0f,
                0f, 1f, 0f, 0f,
                s, 0f, c, 0f,
                tx, 0f, tz, 1f,
            )
        }

        fun scaleAroundPivot(pivot: Vec3, factor: Float): FloatArray = floatArrayOf(
            factor, 0f, 0f, 0f,
            0f, factor, 0f, 0f,
            0f, 0f, factor, 0f,
            pivot.x * (1f - factor), pivot.y * (1f - factor), pivot.z * (1f - factor), 1f,
        )
    }
}
