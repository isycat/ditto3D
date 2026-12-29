package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.OnModelField
import com.isycat.compose.ditto.OnModelKeys
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.ViewportHandles
import com.isycat.ditto3d.viewport.ViewportHudInsets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

/** The number beside the handle that was held last: how far the mesh went since [value] was that of [atRest]. */
internal data class TransformField(
    val meshId: Long,
    val mode: GizmoMode,
    val part: GizmoPartId,
    /** Which way it moves, or what it turns about. */
    val axis: Vec3,
    val pivot: Vec3,
    val wholeMesh: Boolean,
    val value: Float = atRest(mode),
    val dragged: Boolean = false,
) {
    companion object {
        fun atRest(mode: GizmoMode): Float = if (mode == GizmoMode.Scale) 1f else 0f
    }
}

/** Takes the digits that are typed over the view to the [TransformField], also those that came before it was there. */
internal class TransformKeys {
    val field = OnModelKeys()
    private var waiting: KeyEvent? = null

    val isWaiting: Boolean get() = waiting != null

    fun typed(event: KeyEvent) {
        if (!field.keyed(event)) waiting = event
    }

    fun fieldShown() {
        waiting?.let(field::keyed)
        waiting = null
    }

    fun forget() {
        waiting = null
    }
}

private const val DEG_TO_RAD_VAL = (PI / 180.0).toFloat()
private const val MIN_SCALE_VAL = 0.05f
private const val MAX_SCALE_VAL = 20f
private const val EPS_DELTA = 1e-5f
private const val SCALE_STEP = 0.01
private const val HALF = 0.5f
private val FIELD_WIDTH = 112.dp
private val FROM_HANDLE = 24.dp
private val FROM_EDGE = 10.dp

private val AXIS_LETTERS = mapOf(Key.X to GizmoPartId.AxisX, Key.Y to GizmoPartId.AxisY, Key.Z to GizmoPartId.AxisZ)

private val Factor = Reading(Measure.Times, decimals = 2, step = SCALE_STEP, shown = { it.toDouble() }, kept = { it.toFloat() })

/** Which handle a letter means. */
internal fun handleOf(key: Key): GizmoPartId? = AXIS_LETTERS[key]

/** Opens the number of [part] of the handles in the view, without anything having been dragged. False where there are none. */
internal fun Ditto3dDocument.openTransformField(part: GizmoPartId? = null): Boolean {
    val mode = state.gizmoMode
    val origin = activeGizmoOrigin()
    if (origin == null) {
        state.activeObject()?.let(::refusesEdits)
        return false
    }
    val id = state.activeObjectId ?: return false
    val shown = part ?: when (mode) {
        GizmoMode.Rotate -> GizmoPartId.AxisY
        GizmoMode.Scale -> GizmoPartId.Center
        GizmoMode.Move, GizmoMode.Select -> GizmoPartId.AxisX
    }
    transformField = TransformField(
        meshId = id,
        mode = mode,
        part = shown,
        axis = ViewportHandles.axisDirection(shown) ?: Vec3.UNIT_X,
        pivot = origin,
        wholeMesh = !state.handlesMoveParts,
    )
    transformFieldClosed = false
    return true
}

/** Puts the number away that stands beside a handle, if there is one, and keeps it away from the next digit. */
internal fun Ditto3dDocument.closeTransformField() {
    if (shownTransformField() != null) transformFieldClosed = true
    transformField = null
    transformKeys.forget()
}

/** Goes on with another axis while nothing has changed on this one. */
private fun Ditto3dDocument.turnTransformField(part: GizmoPartId) {
    val field = transformField?.takeIf { it.value == TransformField.atRest(it.mode) } ?: return
    transformField = field.copy(part = part, axis = ViewportHandles.axisDirection(part) ?: field.axis)
}

/** The number that stands beside a handle now: not one of another mesh, or of a tool that was put away. */
internal fun Ditto3dDocument.shownTransformField(): TransformField? =
    transformField?.takeIf { it.meshId == state.activeObjectId && it.mode == state.gizmoMode && activeGizmoOrigin() != null }

/** The number of the handle that is held, or was held last, beside it. */
@Composable
internal fun TransformFieldOnView(doc: Ditto3dDocument, hudInsets: ViewportHudInsets) {
    val field = doc.shownTransformField() ?: return
    val origin = doc.shownGizmoOrigin() ?: return
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tip = ViewportHandles.beside(
            GizmoHitQuery(field.mode, origin, doc.shownCamera, constraints.maxWidth, constraints.maxHeight, Offset.Zero, density.density),
            field.part,
        ) ?: return@BoxWithConstraints
        Box(
            Modifier.layout { measurable, limits ->
                val placed = measurable.measure(limits.copy(minWidth = 0, minHeight = 0))
                layout(limits.maxWidth, limits.maxHeight) {
                    val left = (hudInsets.start + FROM_EDGE).roundToPx()
                    val right = limits.maxWidth - (hudInsets.end + FROM_EDGE).roundToPx() - placed.width
                    val after = (tip.x + FROM_HANDLE.toPx()).roundToInt()
                    val x = if (after <= right) after else (tip.x - FROM_HANDLE.toPx()).roundToInt() - placed.width
                    val y = (tip.y - placed.height * HALF).roundToInt()
                    val edge = FROM_EDGE.roundToPx()
                    placed.place(
                        x.coerceIn(left, maxOf(left, right)),
                        y.coerceIn(edge, maxOf(edge, limits.maxHeight - edge - placed.height)),
                    )
                }
            },
        ) {
            // A field takes the keyboard as it appears, which it must not in the middle of a drag.
            key(field.meshId, field.mode, field.dragged) { HandleNumber(doc, field) }
        }
    }
}

@Composable
private fun HandleNumber(doc: Ditto3dDocument, field: TransformField) {
    val reading = when (field.mode) {
        GizmoMode.Rotate -> Reading.Degrees
        GizmoMode.Scale -> Factor
        GizmoMode.Move, GizmoMode.Select -> doc.sceneLength().reading
    }
    val focus = LocalFocusManager.current
    // The number is gone before the field is left, so what is still typed in it comes to nothing. Then the view has the keyboard.
    val leave = {
        doc.closeTransformField()
        focus.clearFocus()
    }
    // While something is typed, undoing is the text's own.
    var typed by remember { mutableStateOf(false) }
    val takesKeyboard = remember { !field.dragged && !doc.transformKeys.isWaiting }
    OnModelField(
        value = reading.shown(field.value),
        onSet = {
            typed = false
            doc.applyTransformField(reading.kept(it))
        },
        name = field.mode.toolLabel(),
        modifier = Modifier.onPreviewKeyEvent { event ->
            // By itself the field would put the old number back first, and stay.
            if (event.key == Key.Escape) {
                if (event.type == KeyEventType.KeyDown) leave()
                return@onPreviewKeyEvent true
            }
            val travels = if (typed) null else doc.history.travelOf(event)
            if (travels != null) {
                if (event.type == KeyEventType.KeyDown) {
                    leave()
                    travels()
                }
                return@onPreviewKeyEvent true
            }
            val held = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
            if (event.changesText(held)) typed = true
            val part = handleOf(event.key).takeUnless { held } ?: return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) doc.turnTransformField(part)
            true
        },
        unit = reading.unit,
        onApply = leave,
        step = reading.step,
        decimals = reading.decimals,
        axis = axisColor(field.part),
        word = if (axisColor(field.part) == Color.Unspecified) field.mode.toolLabel() else "",
        width = FIELD_WIDTH,
        dragged = field.dragged,
        keys = doc.transformKeys.field,
        focused = takesKeyboard,
    )
    LaunchedEffect(Unit) { doc.transformKeys.fieldShown() }
}

/** What a key for undo or redo does; null for any other key. */
private fun SceneHistory.travelOf(event: KeyEvent): (() -> Unit)? {
    if (event.isAltPressed || !(event.isCtrlPressed || event.isMetaPressed)) return null
    return when (event.key) {
        Key.Z -> if (event.isShiftPressed) ({ redo() }) else ({ undo() })
        Key.Y -> ({ redo() })
        else -> null
    }
}

/** Whether a field's text is another after this key, pressed with a modifier [held] or without. */
private fun KeyEvent.changesText(held: Boolean): Boolean = when {
    type != KeyEventType.KeyDown -> false
    held -> key == Key.V || key == Key.X
    else -> key == Key.Backspace || key == Key.Delete || utf16CodePoint in PRINTED
}

@Composable
private fun axisColor(part: GizmoPartId): Color = when (part) {
    GizmoPartId.AxisX -> Ditto.colors.axisX
    GizmoPartId.AxisY -> Ditto.colors.axisY
    GizmoPartId.AxisZ -> Ditto.colors.axisZ
    GizmoPartId.PlaneXY, GizmoPartId.PlaneYZ, GizmoPartId.PlaneXZ, GizmoPartId.Center -> Color.Unspecified
}

/** Moves, turns or scales the object by what is missing until the number beside its handle is [target]. */
internal fun Ditto3dDocument.applyTransformField(target: Float) {
    val field = transformField ?: return
    val matrix = field.missing(target) ?: return
    transformField = field.copy(value = target)
    if (field.wholeMesh) {
        if (state.objectById(field.meshId)?.let(::refusesEdits) != false) return
        val rig = rigOf(field.meshId)
        history.edit(field.mode.toolLabel(), EditScope(rig.meshes)) { moveRig(rig, listOf(matrix)) }
        return
    }
    editGeometry(field.meshId, field.mode.toolLabel(), announce = false) {
        applyTransform(field.meshId, matrix, wholeMesh = false, drag = false)
    }
}

private fun TransformField.missing(target: Float): FloatArray? = when (mode) {
    GizmoMode.Move -> (axis * (target - value)).takeIf { it.length() >= EPS_DELTA }?.let { translationMat4(it.x, it.y, it.z) }
    GizmoMode.Rotate -> (target - value).takeIf { abs(it) >= EPS_DELTA }?.let { rotationAroundPivotMat4(pivot, axis, it * DEG_TO_RAD_VAL) }
    GizmoMode.Scale -> {
        val factor = target.coerceIn(MIN_SCALE_VAL, MAX_SCALE_VAL) / value.coerceIn(MIN_SCALE_VAL, MAX_SCALE_VAL)
        factor.takeIf { abs(it - 1f) >= EPS_DELTA }?.let(::scaled)
    }
    GizmoMode.Select -> null
}

private fun TransformField.scaled(factor: Float): FloatArray = when (part) {
    GizmoPartId.AxisX -> scaleAroundPivotMat4(pivot, factor, 1f, 1f)
    GizmoPartId.AxisY -> scaleAroundPivotMat4(pivot, 1f, factor, 1f)
    GizmoPartId.AxisZ -> scaleAroundPivotMat4(pivot, 1f, 1f, factor)
    GizmoPartId.PlaneXY, GizmoPartId.PlaneYZ, GizmoPartId.PlaneXZ, GizmoPartId.Center ->
        scaleAroundPivotMat4(pivot, factor, factor, factor)
}
