package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.transformSelectedMat4
import com.isycat.dittomat.DittoMatBridge
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs

private const val DEG_TO_RAD_F = (PI / 180.0).toFloat()
private const val EPS_TRANSFORM = 1e-4f
private const val MIN_SCALE_VAL = 0.01f

/** Sets exact numeric Rotation (degrees X, Y, Z) on the active mesh around its center. */
fun Ditto3dDocumentActions.rotateActiveTo(rxDeg: Float, ryDeg: Float, rzDeg: Float) {
    val obj = doc.state.activeObject() ?: return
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
    doc.state = doc.state.withUpdatedObject(obj.id) { it.copy(rotationDeg = Vec3(rxDeg, ryDeg, rzDeg)) }
    applyWholeMeshMat4("Rotate", mat)
}

/** Sets exact numeric Scale (X, Y, Z) on the active mesh around its center. */
fun Ditto3dDocumentActions.scaleActiveTo(sx: Float, sy: Float, sz: Float) {
    val obj = doc.state.activeObject() ?: return
    val safeX = sx.coerceAtLeast(MIN_SCALE_VAL)
    val safeY = sy.coerceAtLeast(MIN_SCALE_VAL)
    val safeZ = sz.coerceAtLeast(MIN_SCALE_VAL)
    val ratioX = safeX / obj.scale.x.coerceAtLeast(MIN_SCALE_VAL)
    val ratioY = safeY / obj.scale.y.coerceAtLeast(MIN_SCALE_VAL)
    val ratioZ = safeZ / obj.scale.z.coerceAtLeast(MIN_SCALE_VAL)
    if (abs(ratioX - 1f) < EPS_TRANSFORM && abs(ratioY - 1f) < EPS_TRANSFORM && abs(ratioZ - 1f) < EPS_TRANSFORM) return
    val mat = scaleAroundPivotMat4(obj.bounds.center, ratioX, ratioY, ratioZ)
    doc.state = doc.state.withUpdatedObject(obj.id) { it.copy(scale = Vec3(safeX, safeY, safeZ)) }
    applyWholeMeshMat4("Scale", mat)
}

/** Applies a typed numeric Move / Rotate / Scale delta (e.g. `G X 2.5 Enter`, `R Y 45 Enter`, `S 1.5 Enter`). */
fun Ditto3dDocumentActions.applyNumericTransform(mode: GizmoMode, axis: Char?, value: Float) {
    val obj = doc.state.activeObject() ?: return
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
            applyContextMat4("Move ${"%.2f".format(value)}", translationMat4(d.x, d.y, d.z))
        }
        GizmoMode.Rotate -> {
            val a = axisVec ?: Vec3.UNIT_Y
            applyContextMat4("Rotate ${"%.1f".format(value)}°", rotationAroundPivotMat4(pivot, a, value * DEG_TO_RAD_F))
        }
        GizmoMode.Scale -> {
            val f = value.coerceAtLeast(MIN_SCALE_VAL)
            val mat = when (axis?.uppercaseChar()) {
                'X' -> scaleAroundPivotMat4(pivot, f, 1f, 1f)
                'Y' -> scaleAroundPivotMat4(pivot, 1f, f, 1f)
                'Z' -> scaleAroundPivotMat4(pivot, 1f, 1f, f)
                else -> scaleAroundPivotMat4(pivot, f, f, f)
            }
            applyContextMat4("Scale ${"%.2f".format(f)}×", mat)
        }
        GizmoMode.Select -> Unit
    }
}

private fun Ditto3dDocumentActions.applyWholeMeshMat4(label: String, mat: FloatArray) {
    runMeshModifier(label) { scene, meshId ->
        // Whole-mesh transform via Zig 8-wide SIMD without forcing a HalfEdgeMesh topology build!
        scene.edit.clearSelection(meshId, SelectionDomain.Vertex)
        scene.edit.clearSelection(meshId, SelectionDomain.Edge)
        scene.edit.clearSelection(meshId, SelectionDomain.Face)
        scene.edit.transformSelectedMat4(meshId, mat)
    }
}

private fun Ditto3dDocumentActions.applyContextMat4(label: String, mat: FloatArray) {
    val subElem = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    runMeshModifier(label) { scene, meshId ->
        if (subElem) {
            scene.setMode(meshId, MeshMode.Edit)
        } else {
            scene.edit.clearSelection(meshId, SelectionDomain.Vertex)
            scene.edit.clearSelection(meshId, SelectionDomain.Edge)
            scene.edit.clearSelection(meshId, SelectionDomain.Face)
        }
        scene.edit.transformSelectedMat4(meshId, mat)
    }
}

/** Loads a material preset into the active paint brush (never overwrites the whole mesh unexpectedly). */
fun Ditto3dStudioActions.applyMaterialPreset(material: DittoMatData) {
    doc.paint.loadPresetIntoBrush(material)
}

fun Ditto3dStudioActions.openActiveMaterialInEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = DittoMatRegistry.findByName(doc.state.activeMaterialName)
    val bridge = DittoMatBridge(doc.context)
    bridge.openMaterialEditor(current) { updated, tex ->
        doc.paint.invalidateMaterialCache(updated.name)
        doc.state = doc.state.copy(activeMaterialName = updated.name)
        val matchingFill = doc.paint.fillConfigs.entries
            .firstOrNull { it.key.first == targetId && it.value.materialPresetName == updated.name }
            ?.key
            ?.second
        if (matchingFill != null) {
            doc.paint.updateFillLayer(matchingFill) { it }
        } else if (targetId != null) {
            doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
            doc.requestRender()
        }
    }
}

fun Ditto3dStudioActions.exportSmartGroupToMaterialEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = DittoMatRegistry.findByName(doc.state.activeMaterialName)
    val extraLayers = doc.materialLayers.mapIndexed { idx, item ->
        MatLayer(
            id = "paint-$idx-${item.id}",
            name = item.name,
            kind = if (item.kind == "Fill") MatLayerKind.Fill else MatLayerKind.Paint,
            visible = item.visible,
            opacity = item.opacity,
        )
    }
    val bridge = DittoMatBridge(doc.context)
    bridge.exportSmartGroup(
        groupName = "${current.name} Smart Group",
        layers = current.layers + extraLayers,
    ) { updated, tex ->
        doc.state = doc.state.copy(activeMaterialName = updated.name)
        if (targetId != null) {
            doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
            doc.requestRender()
        }
    }
    doc.announce(Ditto3dStrings.paintExportSmartGroup())
}

fun Ditto3dStudioActions.bakeMaterialMaps() {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val ok = doc.actor.runOnKernel { scene ->
            val stack = doc.paint.ensureStackSync(scene, id)
            stack.bakeMeshMaps(id)
        }
        doc.announce(if (ok) "Mesh Maps Baked" else "Bake Failed")
    }
}
