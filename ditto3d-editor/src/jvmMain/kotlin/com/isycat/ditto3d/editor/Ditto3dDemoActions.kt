package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.translateSelected
import com.isycat.ditto3d.viewport.SculptCursorState
import kotlinx.coroutines.runBlocking
import toolkit.appshell.keys.KeyDeclaration

fun Ditto3dDocument.shortcutHint(declaration: KeyDeclaration): String? = Ditto3dKeys.formatShortcut(declaration)

fun Ditto3dDocument.tipWithShortcut(label: String, declaration: KeyDeclaration): String {
    val hint = shortcutHint(declaration)
    return if (hint != null) "$label  $hint" else label
}

/** Strict single-level Escape stack: cancel drag -> return to Select gizmo -> clear selection -> exit sub-edit. */
fun Ditto3dDocument.handleEscape(): Boolean {
    if (interaction.cancelActiveDrag()) return true
    if (state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit && state.gizmoMode != GizmoMode.Select) {
        view.setGizmoMode(GizmoMode.Select)
        return true
    }
    if (state.selectedIds.isNotEmpty() && state.editContext in setOf(EditContext.Object, EditContext.Scene)) {
        state = state.withSelection(emptySet())
        requestRender()
        return true
    }
    if (state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
        view.setEditContext(EditContext.Object)
        return true
    }
    return false
}

fun Ditto3dDocumentActions.renameObject(id: Long, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    val existing = doc.state.objectById(id) ?: return
    if (existing.name == trimmed) return
    val oldName = existing.name
    doc.undo.perform(
        object : toolkit.ui.model.Edit {
            override val name: String = "Rename $oldName"
            override fun apply() {
                doc.state = doc.state.withUpdatedObject(id) { it.copy(name = trimmed) }
            }

            override fun revert() {
                doc.state = doc.state.withUpdatedObject(id) { it.copy(name = oldName) }
            }
        },
    )
}

private const val DEMO_SPHERE_RADIUS = 1.2f
private const val DEMO_SPHERE_SUBDIV = 3
private const val DEMO_START_X = -0.35f
private const val DEMO_START_Y = 2.28f
private const val DEMO_START_Z = 0.22f
private const val DEMO_END_X = 0.35f
private const val DEMO_END_Y = 2.24f
private const val DEMO_END_Z = 0.32f
private const val DEMO_CURSOR_Y = 2.30f
private const val DEMO_REFINE_RADIUS_LOCAL = 0.70f
private const val DEMO_DETAIL_SIZE = 0.09f
private const val DEMO_BRUSH_RADIUS = 0.42f
private const val DEMO_BRUSH_STRENGTH = 0.65f
private const val DEMO_SPACING_RATIO = 0.15f

/**
 * Runs a deterministic, smooth dynamic-detail sculpt stroke on an organic clay sphere in this document,
 * leaving the viewport in Sculpt mode with the 3D brush cursor visible over the sculpted ridge.
 */
fun Ditto3dDocument.runSculptDemoSync() {
    runBlocking {
        val summary = actor.runOnKernel { scene ->
            val id = scene.primitives.createIcosphere(DEMO_SPHERE_RADIUS, DEMO_SPHERE_SUBDIV)
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectAll(id, SelectionDomain.Vertex)
            scene.edit.translateSelected(id, 0f, DEMO_SPHERE_RADIUS, 0f)
            scene.edit.clearSelection(id, SelectionDomain.Vertex)
            scene.setMode(id, MeshMode.Sculpt)
            val p0 = DabPoint(DEMO_START_X, DEMO_START_Y, DEMO_START_Z, 0f, 1f, 0f)
            val p1 = DabPoint(DEMO_END_X, DEMO_END_Y, DEMO_END_Z, 0f, 1f, 0f)
            scene.sculpt.beginStroke(id, BrushKind.Draw, p0.cx, p0.cy, p0.cz)
            scene.sculpt.dyntopoRefine(id, p0, radius = DEMO_REFINE_RADIUS_LOCAL, detailSize = DEMO_DETAIL_SIZE)
            val params = BrushDabParams(kind = BrushKind.Draw, radius = DEMO_BRUSH_RADIUS, strength = DEMO_BRUSH_STRENGTH)
            scene.sculpt.dab(id, p0, params)
            scene.sculpt.strokeTo(id, p1, params, spacingRatio = DEMO_SPACING_RATIO)
            scene.sculpt.endStroke(id)
            id to actor.summarizeSync(scene, id)
        }
        val (id, info) = summary
        val obj = SceneObjectInfo(
            id = id,
            name = "Clay Sphere",
            location = info.bounds.center,
            vertexCount = info.vertexCount,
            triangleCount = info.triangleCount,
            edgeCount = info.edgeCount,
            bounds = info.bounds,
        )
        state = state.withAddedObject(obj, select = true)
            .let { it.copy(camera = it.camera.frameBounds(info.bounds)) }
        sculptCursor = SculptCursorState(
            center = Vec3(DEMO_END_X, DEMO_CURSOR_Y, DEMO_END_Z),
            normal = Vec3.UNIT_Y,
            radius = DEMO_BRUSH_RADIUS,
            stroking = false,
        )
        studio.setToolMode(ModelToolMode.Sculpt)
        requestRender()
    }
}

/**
 * Switches to Paint mode and applies a deterministic multi-dab **Aged Oak** material stroke right
 * across the front UV seam of the active mesh so visual verification confirms seamless 3D triplanar
 * wood grain, real height-to-normal bump relief, zero white UV-seam artifacts, and live Undo state.
 */
fun Ditto3dDocument.runPaintDemoStroke() {
    studio.setToolMode(ModelToolMode.Paint)
    paint.loadPresetIntoBrush(com.isycat.dittomat.DittoMatRegistry.findByName("Aged Oak"))
    paint.updateBrush { it.copy(radius = 0.65f, strength = 1f) }
    val id = state.activeObjectId ?: return
    runBlocking {
        val ray = camera.screenRay(0.5f, 0.5f, viewportAspect())
        val (hitPos, hitNorm, tex) = actor.runOnKernel { scene ->
            val hit = scene.views.raycastScene(
                com.isycat.ditto3d.kernel.RayQuery(
                    ray.origin.x,
                    ray.origin.y,
                    ray.origin.z,
                    ray.direction.x,
                    ray.direction.y,
                    ray.direction.z,
                ),
            )
            val pos = if (hit != null) Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ) else Vec3(0f, 1.2f, 1.2f)
            val norm = if (hit != null) Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized() else Vec3.UNIT_Z
            val tri = hit?.hit?.triIndex ?: 0
            paint.beginPaintStrokeSync(scene, id)
            // Apply two overlapping dabs (soft pass + full pass) to exercise multi-dab seam padding!
            paint.paintAtSync(scene, id, pos, tri, recordUndo = true, pressure = 0.25f)
            val packed = paint.paintAtSync(scene, id, pos, tri, recordUndo = false, pressure = 1f)
            paint.endPaintStrokeSync(id)
            Triple(pos, norm, packed)
        }
        paint.recordPaintEdit(id, "Paint Stroke")
        sculptCursor = SculptCursorState(center = hitPos, normal = hitNorm, radius = state.paintBrush.radius, stroking = false)
        attachMeshTexture(id, tex)
        requestRender()
    }
}
