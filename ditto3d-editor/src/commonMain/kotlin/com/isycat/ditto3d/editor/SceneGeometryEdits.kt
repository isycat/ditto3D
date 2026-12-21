package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.formatFixed
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import kotlin.math.PI
import kotlin.math.abs

private const val DEG_TO_RAD_F = (PI / 180.0).toFloat()
private const val EPS_TRANSFORM = 1e-4f
private const val MIN_SCALE_VAL = 0.01f
private const val MOVE_EPS = 1e-5f

internal fun SceneEditorDocument.renameObject(id: Long, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    val existing = state.objectById(id) ?: return
    if (existing.name == trimmed) return
    val oldName = existing.name
    undo.perform(
        object : toolkit.ui.model.Edit {
            override val name: String = "Rename $oldName"
            override fun apply() {
                state = state.withUpdatedObject(id) { it.copy(name = trimmed) }
            }

            override fun revert() {
                state = state.withUpdatedObject(id) { it.copy(name = oldName) }
            }
        },
    )
}

/** Sets exact numeric Rotation (degrees X, Y, Z) on the active mesh around its center. */
internal fun SceneEditorDocument.rotateActiveTo(rxDeg: Float, ryDeg: Float, rzDeg: Float) {
    val obj = state.activeObject() ?: return
    val dRx = rxDeg - obj.rotationDeg.x
    val dRy = ryDeg - obj.rotationDeg.y
    val dRz = rzDeg - obj.rotationDeg.z
    if (abs(dRx) < EPS_TRANSFORM && abs(dRy) < EPS_TRANSFORM && abs(dRz) < EPS_TRANSFORM) return
    val pivot = obj.bounds.center
    val mat = when {
        abs(dRx) >= EPS_TRANSFORM -> rotationAroundPivotMat4(pivot, Vec3.UNIT_X, dRx * DEG_TO_RAD_F)
        abs(dRy) >= EPS_TRANSFORM -> rotationAroundPivotMat4(pivot, Vec3.UNIT_Y, dRy * DEG_TO_RAD_F)
        else -> rotationAroundPivotMat4(pivot, Vec3.UNIT_Z, dRz * DEG_TO_RAD_F)
    }
    state = state.withUpdatedObject(obj.id) { it.copy(rotationDeg = Vec3(rxDeg, ryDeg, rzDeg)) }
    transformObject(obj.id, "Rotate", mat)
}

/** Sets exact numeric Scale (X, Y, Z) on the active mesh around its center. */
internal fun SceneEditorDocument.scaleActiveTo(sx: Float, sy: Float, sz: Float) {
    val obj = state.activeObject() ?: return
    val safeX = sx.coerceAtLeast(MIN_SCALE_VAL)
    val safeY = sy.coerceAtLeast(MIN_SCALE_VAL)
    val safeZ = sz.coerceAtLeast(MIN_SCALE_VAL)
    val ratioX = safeX / obj.scale.x.coerceAtLeast(MIN_SCALE_VAL)
    val ratioY = safeY / obj.scale.y.coerceAtLeast(MIN_SCALE_VAL)
    val ratioZ = safeZ / obj.scale.z.coerceAtLeast(MIN_SCALE_VAL)
    if (abs(ratioX - 1f) < EPS_TRANSFORM && abs(ratioY - 1f) < EPS_TRANSFORM && abs(ratioZ - 1f) < EPS_TRANSFORM) return
    val mat = scaleAroundPivotMat4(obj.bounds.center, ratioX, ratioY, ratioZ)
    state = state.withUpdatedObject(obj.id) { it.copy(scale = Vec3(safeX, safeY, safeZ)) }
    transformObject(obj.id, "Scale", mat)
}

internal fun SceneEditorDocument.translateActiveTo(targetX: Float, targetY: Float, targetZ: Float) {
    val obj = state.activeObject() ?: return
    val dx = targetX - obj.location.x
    val dy = targetY - obj.location.y
    val dz = targetZ - obj.location.z
    if (abs(dx) < MOVE_EPS && abs(dy) < MOVE_EPS && abs(dz) < MOVE_EPS) return
    transformObject(obj.id, "Move", translationMat4(dx, dy, dz), announce = false)
}

private fun SceneEditorDocument.transformObject(id: Long, label: String, mat: FloatArray, announce: Boolean = true) =
    editGeometry(id, label, announce) { transformWholeMesh(id, mat) }

internal fun SceneEditorDocument.editGeometry(
    id: Long,
    label: String,
    announce: Boolean = true,
    change: suspend ScenePrimitives.() -> Unit,
) {
    context.scope.launch {
        primitives.change()
        refreshGeometryAfterEdit(id, if (announce) label else null)
        recordGeometryEdit(id, label)
    }
}

internal fun SceneEditorDocument.recordGeometryEdit(id: Long, label: String, coupledPaint: Boolean = false) {
    undo.record(
        object : Edit {
            override val name = label
            override fun apply() = step(true)
            override fun revert() = step(false)
            private fun step(forward: Boolean) {
                context.scope.launch {
                    primitives.stepHistory(id, forward)
                    if (coupledPaint && this@recordGeometryEdit is Ditto3dDocument) {
                        val edit = if (forward) LayerEdit.Redo else LayerEdit.Undo
                        val result = paint.executeEdit(id, edit, saveUndo = false)
                        if (state.activeObjectId == id) {
                            materialLayers = result.layers
                            if (result.layers.none { it.id == activePaintLayerId }) {
                                activePaintLayerId = result.layers.lastOrNull()?.id
                            }
                        }
                        paint.attachTexture(id, result.textures)
                        textureRevision++
                    }
                    refreshGeometryAfterEdit(id, if (forward) "Redo $label" else "Undo $label")
                }
            }
        },
    )
}

internal suspend fun SceneEditorDocument.refreshGeometryAfterEdit(id: Long, label: String? = null) {
    val current = state.objectById(id) ?: return
    val info = primitives.objectInfo(id, current.name)
    state = state.withUpdatedObject(id) {
        it.copy(
            location = info.bounds.center,
            vertexCount = info.vertexCount,
            triangleCount = info.triangleCount,
            edgeCount = info.edgeCount,
            bounds = info.bounds,
        )
    }
    if (label != null) announce(label)
    enforceKernelSelectionInvariant()
    requestRender()
    refreshUvPreview()
}

/** Applies a typed numeric Move / Rotate / Scale delta (e.g. `G X 2.5 Enter`, `R Y 45 Enter`, `S 1.5 Enter`). */
internal fun SceneEditorDocument.applyNumericTransform(mode: GizmoMode, axis: Char?, value: Float) {
    val obj = state.activeObject() ?: return
    val pivot = obj.bounds.center
    val axisVec = when (axis?.uppercaseChar()) {
        'X' -> Vec3.UNIT_X
        'Y' -> Vec3.UNIT_Y
        'Z' -> Vec3.UNIT_Z
        else -> null
    }
    when (mode) {
        GizmoMode.Move -> {
            val d = (axisVec ?: Vec3.UNIT_X) * value
            applyContextMat4("${Ditto3dStrings.toolMove()} ${formatFixed(value, 2)}", translationMat4(d.x, d.y, d.z))
        }
        GizmoMode.Rotate -> {
            val a = axisVec ?: Vec3.UNIT_Y
            applyContextMat4(
                "${Ditto3dStrings.toolRotate()} ${formatFixed(value, 1)}°",
                rotationAroundPivotMat4(
                    pivot,
                    a,
                    value * DEG_TO_RAD_F,
                ),
            )
        }
        GizmoMode.Scale -> {
            val f = value.coerceAtLeast(MIN_SCALE_VAL)
            val mat = when (axis?.uppercaseChar()) {
                'X' -> scaleAroundPivotMat4(pivot, f, 1f, 1f)
                'Y' -> scaleAroundPivotMat4(pivot, 1f, f, 1f)
                'Z' -> scaleAroundPivotMat4(pivot, 1f, 1f, f)
                else -> scaleAroundPivotMat4(pivot, f, f, f)
            }
            applyContextMat4("${Ditto3dStrings.toolScale()} ${formatFixed(f, 2)}×", mat)
        }
        GizmoMode.Select -> Unit
    }
}

private fun SceneEditorDocument.applyContextMat4(label: String, mat: FloatArray) {
    val id = state.activeObjectId ?: return
    val wholeMesh = state.editContext !in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    editGeometry(id, label) { applyTransform(id, mat, wholeMesh, drag = false) }
}
