package com.isycat.ditto3d.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.viewport.PbrChannelSolo
import toolkit.ui.TextFocus
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private val NUMERIC_KEY_CHARS: Map<Key, Char> = mapOf(
    Key.Zero to '0',
    Key.NumPad0 to '0',
    Key.One to '1',
    Key.NumPad1 to '1',
    Key.Two to '2',
    Key.NumPad2 to '2',
    Key.Three to '3',
    Key.NumPad3 to '3',
    Key.Four to '4',
    Key.NumPad4 to '4',
    Key.Five to '5',
    Key.NumPad5 to '5',
    Key.Six to '6',
    Key.NumPad6 to '6',
    Key.Seven to '7',
    Key.NumPad7 to '7',
    Key.Eight to '8',
    Key.NumPad8 to '8',
    Key.Nine to '9',
    Key.NumPad9 to '9',
    Key.Period to '.',
    Key.NumPadDot to '.',
    Key.Minus to '-',
    Key.NumPadSubtract to '-',
)

private const val BRUSH_RADIUS_STEP = 1.15f
private const val MIN_SCULPT_RADIUS = 0.002f
private const val MAX_SCULPT_RADIUS = 3.0f
private const val MIN_PAINT_RADIUS = 0.002f
private const val MAX_PAINT_RADIUS = 2.5f
private const val MIN_BRUSH_SELECT_PX = 8f
private const val MAX_BRUSH_SELECT_PX = 200f

private val AXIS_KEYS: Map<Key, Char> = mapOf(Key.X to 'X', Key.Y to 'Y', Key.Z to 'Z')

internal fun handleDitto3dKeyEvent(doc: Ditto3dDocument, ev: KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    // Never hijack keystrokes while any TextInput, SearchField, or inline numeric field is focused.
    if (TextFocus.typing) return false
    val ctrl = ev.isCtrlPressed
    val shift = ev.isShiftPressed
    val alt = ev.isAltPressed
    return when {
        ev.key == Key.Escape -> handleEscapeStack(doc)
        ctrl && alt && ev.key == Key.DirectionLeft -> true.also { doc.navigation.back() }
        ctrl && alt && ev.key == Key.DirectionRight -> true.also { doc.navigation.forward() }
        !ctrl && !alt && handleNumericTransformKey(doc, ev.key) -> true
        ctrl -> handleCtrlShortcut(doc, ev.key, shift)
        alt -> handleAltShortcut(doc, ev.key)
        shift -> handleShiftShortcut(doc, ev.key)
        else -> handlePlainShortcut(doc, ev.key)
    }
}

private fun handleCtrlShortcut(doc: Ditto3dDocument, key: Key, shift: Boolean): Boolean = if (shift) {
    handleCtrlShiftShortcut(doc, key)
} else {
    when (key) {
        Key.C -> true.also { doc.actions.copyActive() }
        Key.V -> true.also { doc.actions.pasteClipboard() }
        Key.A -> true.also { doc.actions.selectAllInContext() }
        Key.I -> true.also {
            if (doc.state.toolMode == ModelToolMode.Sculpt) doc.actions.sculptMaskOp("invert") else doc.actions.invertSelection()
        }
        Key.G -> true.also { Ditto3dHierarchyOps.groupSelected(doc) }
        else -> handleCtrlMeshShortcut(doc, key)
    }
}

private fun handleCtrlMeshShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.X -> true.also { doc.actions.dissolveActive() }
    Key.B -> true.also { doc.actions.bevelActive() }
    Key.R -> if (doc.state.toolMode == ModelToolMode.MeshEdit) {
        Ditto3dRound2Actions.runEditOp(doc, "loop-cut")
        true
    } else {
        false
    }
    Key.T -> true.also { Ditto3dBlenderDispatcher.runTopologyAction(doc, "triangulate") }
    Key.Two -> true.also { doc.actions.subdivideActive() }
    else -> false
}

private fun handleCtrlShiftShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.B -> true.also { Ditto3dBlenderDispatcher.runTopologyAction(doc, "bevel-verts") }
    Key.N -> true.also { Ditto3dBlenderDispatcher.runNormalAction(doc, "inside") }
    Key.S -> true.also { doc.actions.subdivideActive() }
    Key.Two -> true.also { doc.actions.smoothSubdivideActive() }
    else -> false
}

private fun handleAltShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.DirectionLeft -> true.also { doc.navigation.back() }
    Key.DirectionRight -> true.also { doc.navigation.forward() }
    Key.Z -> true.also { doc.view.toggleXRay() }
    Key.J -> true.also { Ditto3dBlenderDispatcher.runTopologyAction(doc, "tris-to-quads") }
    Key.S -> true.also { Ditto3dBlenderDispatcher.runTopologyAction(doc, "shrink-fatten") }
    Key.M -> true.also { doc.actions.sculptMaskOp("clear") }
    else -> false
}

private fun handleShiftShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.Z -> true.also { doc.view.toggleWireframeOverlay() }
    Key.N -> true.also { Ditto3dBlenderDispatcher.runNormalAction(doc, "outside") }
    Key.M -> true.also { Ditto3dMeasureTool.toggle(doc) }
    else -> false
}

private fun handlePlainShortcut(doc: Ditto3dDocument, key: Key): Boolean = when {
    handleUvShortcut(doc, key) -> true
    handlePaintShortcut(doc, key) -> true
    handleBrushRadiusShortcut(doc, key) -> true
    handleEditConnectKey(doc, key) -> true
    else -> handleModelPlainShortcut(doc, key)
}

private fun handlePaintShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.Paint) return false
    return when (key) {
        Key.B -> true.also { doc.paint.updateBrush { it.copy(tool = PaintToolKind.Brush) } }
        Key.E -> true.also { doc.paint.updateBrush { it.copy(tool = PaintToolKind.Eraser) } }
        Key.K -> true.also {
            val b = doc.state.paintBrush
            if (b.tool == PaintToolKind.MaskPaint) {
                val nextWhite = !b.maskPaintWhite
                doc.paint.updateBrush { it.copy(maskPaintWhite = nextWhite) }
            } else {
                doc.paint.updateBrush { it.copy(tool = PaintToolKind.MaskPaint) }
            }
        }
        Key.I -> true.also { doc.paint.updateBrush { it.copy(tool = PaintToolKind.Eyedropper) } }
        Key.C -> true.also { cyclePaintChannelSolo(doc) }
        Key.X -> true.also { togglePaintEraserOrMask(doc) }
        Key.M -> true.also { doc.view.setChannelSolo(PbrChannelSolo.Lit) }
        else -> false
    }
}

private fun handleEditConnectKey(doc: Ditto3dDocument, key: Key): Boolean {
    if (key != Key.J || doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.MeshEdit) return false
    Ditto3dRound3Actions.connectVertices(doc)
    return true
}

private fun handleUvShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (doc.state.macroMode != MacroMode.Uv) return false
    val uvTool = when (key) {
        Key.Spacebar -> {
            val cycle = listOf(UvToolKind.Select, UvToolKind.Move, UvToolKind.Rotate, UvToolKind.Scale)
            val idx = cycle.indexOf(doc.state.uvPrefs.activeTool)
            cycle[(idx + 1) % cycle.size]
        }
        Key.G -> UvToolKind.Move
        Key.R -> UvToolKind.Rotate
        Key.S -> UvToolKind.Scale
        Key.Q -> UvToolKind.Select
        else -> null
    } ?: return false
    doc.studio.updateUvPrefs { it.copy(activeTool = uvTool) }
    return true
}

private fun handleBrushRadiusShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (key != Key.LeftBracket && key != Key.RightBracket) return false
    val factor = if (key == Key.RightBracket) BRUSH_RADIUS_STEP else 1f / BRUSH_RADIUS_STEP
    return when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> true.also {
            doc.updateBrushPrefs { it.copy(radius = (it.radius * factor).coerceIn(MIN_SCULPT_RADIUS, MAX_SCULPT_RADIUS)) }
        }
        ModelToolMode.Paint -> true.also {
            doc.paint.updateBrush { it.copy(radius = (it.radius * factor).coerceIn(MIN_PAINT_RADIUS, MAX_PAINT_RADIUS)) }
        }
        ModelToolMode.MeshEdit -> if (doc.state.selectTool == SelectToolKind.Circle) {
            val next = (doc.state.viewportPrefs.brushSelectRadiusPx * factor).coerceIn(MIN_BRUSH_SELECT_PX, MAX_BRUSH_SELECT_PX)
            doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(brushSelectRadiusPx = next))
            true
        } else {
            false
        }
    }
}

private fun handleModelPlainShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    val action: (() -> Unit)? = when (key) {
        Key.Delete -> doc.actions::deleteInContext
        Key.Spacebar -> if (doc.state.toolMode == ModelToolMode.MeshEdit) {
            {
                val cycle = listOf(GizmoMode.Select, GizmoMode.Move, GizmoMode.Rotate, GizmoMode.Scale)
                val next = cycle[(cycle.indexOf(doc.state.gizmoMode) + 1) % cycle.size]
                doc.view.setGizmoMode(next)
            }
        } else {
            null
        }
        Key.Tab -> doc.studio::toggleEditSculptMode
        Key.G -> ({ doc.view.setGizmoMode(GizmoMode.Move) })
        Key.R -> ({ doc.view.setGizmoMode(GizmoMode.Rotate) })
        Key.S -> ({ doc.view.setGizmoMode(GizmoMode.Scale) })
        Key.D, Key.B -> ({ doc.studio.setToolMode(ModelToolMode.Sculpt) })
        Key.P -> ({ doc.studio.setToolMode(ModelToolMode.Paint) })
        Key.E -> doc.actions::extrudeActive
        Key.I -> doc.actions::insetActive
        Key.One -> ({ doc.view.setEditContext(EditContext.Object) })
        Key.Two -> ({ doc.view.setEditContext(EditContext.Vertex) })
        Key.Three -> ({ doc.view.setEditContext(EditContext.Edge) })
        Key.Four -> ({ doc.view.setEditContext(EditContext.Face) })
        Key.F -> doc.view::frameSelection
        Key.M -> ({ handleMergeOrLitKey(doc) })
        Key.O -> (
            {
                val prop = doc.state.proportionalEdit
                doc.state = doc.state.copy(proportionalEdit = prop.copy(enabled = !prop.enabled))
            }
            )
        Key.V -> ({ Ditto3dRound2Actions.runEditOp(doc, "rip") })
        Key.Y -> ({ Ditto3dBlenderDispatcher.runTopologyAction(doc, "split") })
        Key.C -> if (doc.state.toolMode == ModelToolMode.Paint) ({ cyclePaintChannelSolo(doc) }) else null
        Key.X -> if (doc.state.toolMode == ModelToolMode.Paint) ({ togglePaintEraserOrMask(doc) }) else null
        else -> null
    }
    action?.invoke()
    return action != null
}

private fun handleMergeOrLitKey(doc: Ditto3dDocument) {
    if (doc.state.toolMode == ModelToolMode.Paint) {
        doc.view.setChannelSolo(PbrChannelSolo.Lit)
    } else {
        Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-center")
    }
}

private fun cyclePaintChannelSolo(doc: Ditto3dDocument) {
    val entries = PbrChannelSolo.entries
    val next = entries[(entries.indexOf(doc.channelSolo) + 1) % entries.size]
    doc.view.setChannelSolo(next)
}

private fun togglePaintEraserOrMask(doc: Ditto3dDocument) {
    val b = doc.state.paintBrush
    if (b.tool == PaintToolKind.MaskPaint) {
        doc.paint.updateBrush { it.copy(maskPaintWhite = !it.maskPaintWhite) }
    } else {
        val nextTool = if (b.tool == PaintToolKind.Eraser) PaintToolKind.Brush else PaintToolKind.Eraser
        doc.paint.updateBrush { it.copy(tool = nextTool) }
    }
}

private fun handleNumericTransformKey(doc: Ditto3dDocument, key: Key): Boolean {
    val canType = doc.state.macroMode == MacroMode.Model &&
        doc.state.toolMode == ModelToolMode.MeshEdit &&
        doc.state.gizmoMode != GizmoMode.Select
    if (!canType) return false
    val mode = doc.state.gizmoMode
    val tool = doc.state.activeTool
    val digit = NUMERIC_KEY_CHARS[key]
    val axis = AXIS_KEYS[key]
    return when {
        digit != null -> {
            val next = tool.numericDelta + digit
            doc.state = doc.state.copy(activeTool = tool.copy(numericDelta = next))
            doc.liveHeadsUp = formatNumericPrompt(mode, tool.axisLock, next)
            true
        }
        axis != null -> {
            doc.state = doc.state.copy(activeTool = tool.copy(axisLock = axis))
            doc.liveHeadsUp = formatNumericPrompt(mode, axis, tool.numericDelta)
            true
        }
        key == Key.Backspace && tool.numericDelta.isNotEmpty() -> {
            val next = tool.numericDelta.dropLast(1)
            doc.state = doc.state.copy(activeTool = tool.copy(numericDelta = next))
            doc.liveHeadsUp = if (next.isEmpty() && tool.axisLock == null) "" else formatNumericPrompt(mode, tool.axisLock, next)
            true
        }
        (key == Key.Enter || key == Key.NumPadEnter) && tool.numericDelta.isNotEmpty() -> {
            val value = tool.numericDelta.toFloatOrNull()
            doc.state = doc.state.copy(activeTool = tool.copy(numericDelta = "", axisLock = null))
            doc.liveHeadsUp = ""
            if (value != null) doc.actions.applyNumericTransform(mode, tool.axisLock, value)
            true
        }
        else -> false
    }
}

private fun formatNumericPrompt(mode: GizmoMode, axis: Char?, digits: String): String {
    val axisPart = axis?.let { " $it" }.orEmpty()
    val unit = if (mode == GizmoMode.Rotate) "°" else ""
    return Labels.inputNumeric(tool = mode.toolLabel() + axisPart, value = digits.ifEmpty { "0" } + unit)
}

private fun handleEscapeStack(doc: Ditto3dDocument): Boolean {
    val hasNumeric = doc.state.activeTool.numericDelta.isNotEmpty() || doc.state.activeTool.axisLock != null
    val inSubEdit = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    return when {
        doc.interaction.cancelActiveDrag() -> true
        doc.activeActionTool != null -> true.also { doc.cancelActionTool() }
        doc.measureSession.active -> true.also { Ditto3dMeasureTool.close(doc) }
        hasNumeric -> true.also {
            doc.state = doc.state.copy(activeTool = doc.state.activeTool.copy(numericDelta = "", axisLock = null))
            doc.liveHeadsUp = ""
        }
        doc.state.gizmoMode != GizmoMode.Select -> true.also { doc.view.setGizmoMode(GizmoMode.Select) }
        inSubEdit -> true.also { doc.view.setEditContext(EditContext.Object) }
        doc.state.selectedIds.isNotEmpty() -> true.also {
            doc.state = doc.state.withSelection(emptySet())
            doc.requestRender()
        }
        else -> false
    }
}
