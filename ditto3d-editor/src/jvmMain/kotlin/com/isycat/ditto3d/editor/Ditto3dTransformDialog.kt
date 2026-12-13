package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.ViewportHandles
import com.isycat.ditto3d.viewport.trackFocusedInput
import kotlinx.coroutines.launch
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.TextInput
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class Ditto3dTransformDialog(
    val meshId: Long,
    val mode: GizmoMode,
    val part: GizmoPartId,
    val pivot: Vec3,
    val wholeMesh: Boolean,
    val appliedValue: Float,
) {
    val label: String
        get() {
            val axis = when (part) {
                GizmoPartId.AxisX -> "X"
                GizmoPartId.AxisY -> "Y"
                GizmoPartId.AxisZ -> "Z"
                else -> ""
            }
            return if (axis.isNotEmpty()) "${mode.name} $axis" else mode.name
        }

    val suffix: String
        get() = when (mode) {
            GizmoMode.Rotate -> "°"
            GizmoMode.Scale -> "×"
            else -> ""
        }
}

private const val DIALOG_Z = 12f
private const val DIALOG_ALPHA = 0.90f
private const val DEG_TO_RAD_VAL = (PI / 180.0).toFloat()
private const val MIN_SCALE_VAL = 0.05f
private const val MAX_SCALE_VAL = 20f
private const val EPS_DELTA = 1e-5f
private val DIALOG_CORNER = 10.dp
private val INPUT_WIDTH = 92.dp

/**
 * Compact dittoCAD / Blender-style numeric transform dialog shown immediately when clicking an
 * axis handle or after dragging a Move / Rotate / Scale handle. Changes apply live (never a
 * preview); pressing Enter or clicking elsewhere confirms and dismisses it.
 */
@Composable
internal fun TransformNumericDialogPill(doc: Ditto3dDocument, dialog: Ditto3dTransformDialog, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(DIALOG_CORNER)
    val focusRequester = remember { FocusRequester() }
    var text by remember(dialog.meshId, dialog.mode, dialog.part, dialog.appliedValue) {
        mutableStateOf("%.2f".format(dialog.appliedValue))
    }

    LaunchedEffect(dialog.meshId, dialog.mode, dialog.part) {
        runCatching { focusRequester.requestFocus() }
    }

    Row(
        modifier = modifier
            .zIndex(DIALOG_Z)
            .graphicsLayer()
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = DIALOG_ALPHA), shape)
            .border(1.dp, colors.accent.copy(alpha = 0.72f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label(dialog.label, style = type.small, color = colors.accent)
        TextInput(
            value = text,
            onCommit = { raw ->
                val parsed = raw.trim().replace("°", "").replace("×", "").toFloatOrNull()
                if (parsed != null) {
                    applyTransformDialogValue(doc, dialog, parsed)
                }
                doc.transformDialog = null
            },
            selectOnFocus = true,
            onEscape = { doc.transformDialog = null },
            modifier = Modifier
                .width(INPUT_WIDTH)
                .focusRequester(focusRequester)
                .trackFocusedInput(),
        )
        if (dialog.suffix.isNotEmpty()) {
            Label(dialog.suffix, style = type.small, color = colors.textMuted)
        }
        IconButton(Icons.Close, "Done", size = 20.dp, iconSize = 11.dp) {
            doc.transformDialog = null
        }
    }
}

internal fun applyTransformDialogValue(doc: Ditto3dDocument, dialog: Ditto3dTransformDialog, targetValue: Float) {
    val deltaMat = buildTransformDeltaMat4(dialog, targetValue) ?: return
    val id = dialog.meshId
    val wholeMesh = dialog.wholeMesh
    doc.context.scope.launch {
        val summary = doc.actor.runOnKernel { scene ->
            if (wholeMesh) {
                scene.edit.clearSelection(id, SelectionDomain.Vertex)
                scene.edit.clearSelection(id, SelectionDomain.Edge)
                scene.edit.clearSelection(id, SelectionDomain.Face)
            } else {
                scene.setMode(id, MeshMode.Edit)
            }
            scene.edit.beginTransformDrag(id)
            scene.edit.updateTransformDrag(id, deltaMat)
            scene.edit.endTransformDrag(id)
            doc.actor.summarizeSync(scene, id)
        }
        doc.state = doc.state.withUpdatedObject(id) { obj ->
            obj.copy(
                location = summary.bounds.center,
                vertexCount = summary.vertexCount,
                triangleCount = summary.triangleCount,
                edgeCount = summary.edgeCount,
                bounds = summary.bounds,
            )
        }
        doc.undo.record(createMeshUndoEdit(doc, dialog.mode.name, id))
        doc.requestRender()
    }
}

private fun buildTransformDeltaMat4(dialog: Ditto3dTransformDialog, targetValue: Float): FloatArray? {
    val axis = ViewportHandles.axisDirection(dialog.part) ?: Vec3.UNIT_X
    return when (dialog.mode) {
        GizmoMode.Move -> {
            val d = targetValue - dialog.appliedValue
            if (kotlin.math.abs(d) < EPS_DELTA) {
                null
            } else {
                val v = axis * d
                floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, v.x, v.y, v.z, 1f)
            }
        }
        GizmoMode.Rotate -> {
            val deg = targetValue - dialog.appliedValue
            if (kotlin.math.abs(deg) < EPS_DELTA) null else axisRotationMat4(dialog.pivot, axis, deg * DEG_TO_RAD_VAL)
        }
        GizmoMode.Scale -> {
            val prev = dialog.appliedValue.coerceIn(MIN_SCALE_VAL, MAX_SCALE_VAL)
            val next = targetValue.coerceIn(MIN_SCALE_VAL, MAX_SCALE_VAL)
            val ratio = next / prev
            if (kotlin.math.abs(ratio - 1f) < EPS_DELTA) null else axisScaleMat4(dialog.pivot, dialog.part, ratio)
        }
        GizmoMode.Select -> null
    }
}

private fun axisRotationMat4(pivot: Vec3, axis: Vec3, rad: Float): FloatArray {
    val n = axis.normalized()
    val c = cos(rad)
    val s = sin(rad)
    val t = 1f - c
    val r00 = t * n.x * n.x + c
    val r01 = t * n.x * n.y - s * n.z
    val r02 = t * n.x * n.z + s * n.y
    val r10 = t * n.x * n.y + s * n.z
    val r11 = t * n.y * n.y + c
    val r12 = t * n.y * n.z - s * n.x
    val r20 = t * n.x * n.z - s * n.y
    val r21 = t * n.y * n.z + s * n.x
    val r22 = t * n.z * n.z + c
    val tx = pivot.x - (r00 * pivot.x + r01 * pivot.y + r02 * pivot.z)
    val ty = pivot.y - (r10 * pivot.x + r11 * pivot.y + r12 * pivot.z)
    val tz = pivot.z - (r20 * pivot.x + r21 * pivot.y + r22 * pivot.z)
    return floatArrayOf(r00, r10, r20, 0f, r01, r11, r21, 0f, r02, r12, r22, 0f, tx, ty, tz, 1f)
}

private fun axisScaleMat4(pivot: Vec3, part: GizmoPartId, factor: Float): FloatArray {
    val sx = if (part == GizmoPartId.AxisX || part == GizmoPartId.Center) factor else 1f
    val sy = if (part == GizmoPartId.AxisY || part == GizmoPartId.Center) factor else 1f
    val sz = if (part == GizmoPartId.AxisZ || part == GizmoPartId.Center) factor else 1f
    return floatArrayOf(
        sx, 0f, 0f, 0f,
        0f, sy, 0f, 0f,
        0f, 0f, sz, 0f,
        pivot.x * (1f - sx), pivot.y * (1f - sy), pivot.z * (1f - sz), 1f,
    )
}
