package com.isycat.ditto3d.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.isycat.compose.ditto.BarPlace
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.PbrChannelSolo
import toolkit.appshell.keys.chordOf
import toolkit.ui.TextFocus
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val BRUSH_RADIUS_STEP = 1.15f
private const val MIN_BRUSH_SELECT_PX = 8f
private const val MAX_BRUSH_SELECT_PX = 200f
private const val NUMBER_SIGNS = "-.,"
internal val PRINTED = 32..126

/**
 * A key in the workspace. The key of a tool on [bar] that has a menu acts as it is let go, and opens the menu when held;
 * every other key acts as it goes down.
 */
internal fun hearsViewKey(doc: Ditto3dDocument, bar: BarPlace, ev: KeyEvent): Boolean {
    // A field that is typed in has the presses, but a key pressed before it opened is still let go here.
    val forBar = ev.type == KeyEventType.KeyUp || !TextFocus.typing
    val can = { !doc.history.inGesture && !TextFocus.typing }
    return (forBar && bar.hears(ev, can) { doc.tapKey(it) }) || handleDitto3dKeyEvent(doc, ev)
}

/** Does what [press] does. The bar kept it from the host, so the keys that ditto3D leaves to the host are looked up here. */
private fun Ditto3dDocument.tapKey(press: KeyEvent) {
    if (handleDitto3dKeyEvent(this, press) || TextFocus.typing || history.inGesture) return
    val chord = chordOf(press) ?: return
    val keymap = Ditto3dHostHooks.keymap
    val action = if (keymap == null) keyActions.firstOrNull { chord in it.defaults } else keymap.action(chord, keyActions)
    action?.takeIf { it.enabled() }?.run?.invoke()
}

internal fun handleDitto3dKeyEvent(doc: Ditto3dDocument, ev: KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    // Never hijack keystrokes while any TextInput, SearchField, or inline numeric field is focused.
    if (TextFocus.typing) return false
    val ctrl = ev.isCtrlPressed
    val shift = ev.isShiftPressed
    val alt = ev.isAltPressed
    return when {
        ev.key == Key.Escape -> handleEscapeStack(doc)
        // Other shortcuts would edit the scene under the brush, or change the brush, in the middle of a stroke.
        doc.history.inGesture -> !ctrl && !alt && handleTransformKey(doc, ev)
        (ev.key == Key.Enter || ev.key == Key.NumPadEnter) && commitOpenTool(doc) -> true
        doc.listKeys?.hears(ev) == true -> true
        ctrl && alt -> handleCtrlAltShortcut(doc, ev.key)
        !ctrl && !alt && handleTransformKey(doc, ev) -> true
        ctrl -> handleCtrlShortcut(doc, ev.key, shift)
        alt -> handleAltShortcut(doc, ev.key)
        shift -> handleShiftShortcut(doc, ev.key)
        else -> handlePlainShortcut(doc, ev.key)
    }
}

/** Enter finishes the tool that is open, but ends a number that is typed for a handle first. False with none. */
private fun commitOpenTool(doc: Ditto3dDocument): Boolean = when {
    doc.constructionTool != null -> true.also { ConstructionTool.apply(doc) }
    doc.shownTransformField() != null -> true.also { doc.closeTransformField() }
    doc.retopoSession.isActive -> true.also { Ditto3dRetopoTool.end(doc) }
    doc.hasOperation -> true.also { doc.applyOperation() }
    doc.shownEditTool() != null -> true.also { doc.confirmEditTool() }
    else -> false
}

private fun handleCtrlAltShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.DirectionLeft -> true.also { doc.navigation.back() }
    Key.DirectionRight -> true.also { doc.navigation.forward() }
    Key.M -> (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Sculpt).also {
        if (it) doc.actions.setSculptMaskEnabled(!doc.state.brushPrefs.maskEnabled)
    }
    else -> false
}

private fun handleCtrlShortcut(doc: Ditto3dDocument, key: Key, shift: Boolean): Boolean = if (shift) {
    handleCtrlShiftShortcut(doc, key)
} else {
    when (key) {
        Key.C -> true.also { if (doc.state.macroMode != MacroMode.Uv) doc.actions.copyActive() }
        Key.V -> true.also { if (doc.state.macroMode != MacroMode.Uv) doc.actions.pasteClipboard() }
        Key.A -> true.also { doc.actions.selectAllInContext() }
        Key.I -> true.also {
            if (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Sculpt) {
                doc.actions.sculptMaskOp("invert")
            } else {
                doc.actions.invertSelection()
            }
        }
        Key.G -> true.also { if (doc.state.macroMode != MacroMode.Uv) Ditto3dHierarchyOps.groupSelected(doc) }
        else -> handleCtrlMeshShortcut(doc, key)
    }
}

private fun handleCtrlMeshShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.MeshEdit) return false
    return when (key) {
        Key.X -> true.also { doc.actions.dissolveActive() }
        Key.B -> true.also { doc.actions.bevelActive() }
        Key.R -> true.also { Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut) }
        Key.T -> true.also { Ditto3dMeshDispatcher.runTopologyAction(doc, "triangulate") }
        Key.Two -> true.also { doc.actions.subdivideActive() }
        else -> false
    }
}

private fun handleCtrlShiftShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.MeshEdit) return false
    return when (key) {
        Key.B -> true.also { Ditto3dMeshDispatcher.runTopologyAction(doc, "bevel-verts") }
        Key.N -> true.also { Ditto3dMeshDispatcher.runNormalAction(doc, "inside") }
        Key.S -> true.also { doc.actions.subdivideActive() }
        Key.Two -> true.also { doc.actions.smoothSubdivideActive() }
        else -> false
    }
}

private fun handleAltShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.DirectionLeft -> true.also { doc.navigation.back() }
    Key.DirectionRight -> true.also { doc.navigation.forward() }
    Key.Z -> true.also { doc.view.toggleXRay() }
    Key.J -> (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.MeshEdit).also {
        if (it) Ditto3dMeshDispatcher.runTopologyAction(doc, "tris-to-quads")
    }
    Key.S -> (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.MeshEdit).also {
        if (it) Ditto3dMeshDispatcher.runTopologyAction(doc, "shrink-fatten")
    }
    Key.M -> (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Sculpt).also {
        if (it) doc.actions.sculptMaskOp("clear")
    }
    else -> false
}

private fun handleShiftShortcut(doc: Ditto3dDocument, key: Key): Boolean = when (key) {
    Key.Tab -> true.also { Ditto3dModelingTool.toggleSnap(doc) }
    Key.Z -> true.also { doc.view.toggleWireframeOverlay() }
    Key.N -> (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.MeshEdit).also {
        if (it) Ditto3dMeshDispatcher.runNormalAction(doc, "outside")
    }
    Key.M -> true.also { Ditto3dMeasureTool.toggle(doc) }
    else -> false
}

internal fun handlePlainShortcut(doc: Ditto3dDocument, key: Key): Boolean = when {
    handleUvShortcut(doc, key) -> true
    handlePaintShortcut(doc, key) -> true
    handleSculptShortcut(doc, key) -> true
    handleBrushRadiusShortcut(doc, key) -> true
    handleEditConnectKey(doc, key) -> true
    else -> handleModelPlainShortcut(doc, key)
}

private fun handleSculptShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (doc.state.macroMode != MacroMode.Model || doc.state.toolMode != ModelToolMode.Sculpt) return false
    if (key == Key.X && doc.activeBrush == BrushKind.Mask) {
        doc.setMaskErase(!doc.state.brushPrefs.maskErase)
        return true
    }
    val brush = when (key) {
        Key.D, Key.B -> BrushKind.Draw
        Key.C -> BrushKind.Clay
        Key.G -> BrushKind.Grab
        Key.S -> BrushKind.Smooth
        Key.I -> BrushKind.Inflate
        Key.M -> BrushKind.Mask
        Key.K -> BrushKind.SnakeHook
        Key.P -> BrushKind.Pinch
        else -> null
    } ?: return false
    doc.studio.selectBrush(brush)
    return true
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
    val actionHandled = when (key) {
        Key.Delete, Key.Backspace, Key.W -> {
            doc.runUvAction("clear-seam")
            true
        }
        Key.C -> {
            doc.runUvAction("mark-seam")
            true
        }
        Key.U -> {
            doc.runUvUnwrap()
            true
        }
        Key.P -> {
            doc.runUvAction("pack")
            true
        }
        Key.One -> {
            doc.view.setEditContext(EditContext.Vertex)
            true
        }
        Key.Two -> {
            doc.view.setEditContext(EditContext.Edge)
            true
        }
        Key.Three -> {
            doc.view.setEditContext(EditContext.Face)
            true
        }
        Key.Tab -> true
        else -> false
    }
    if (actionHandled) return true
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
    }
    if (uvTool != null) doc.studio.updateUvPrefs { it.copy(activeTool = uvTool) }
    return uvTool != null
}

private fun handleBrushRadiusShortcut(doc: Ditto3dDocument, key: Key): Boolean {
    if (key != Key.LeftBracket && key != Key.RightBracket) return false
    val factor = if (key == Key.RightBracket) BRUSH_RADIUS_STEP else 1f / BRUSH_RADIUS_STEP
    return when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> true.also {
            val maxRadius = maxSculptRadiusFor(doc)
            doc.updateBrushPrefs { it.copy(radius = (it.radius * factor).coerceIn(MIN_BRUSH_RADIUS, maxRadius)) }
        }
        ModelToolMode.Paint -> true.also {
            doc.paint.updateBrush { it.copy(radius = (it.radius * factor).coerceIn(MIN_BRUSH_RADIUS, MAX_PAINT_RADIUS)) }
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
    val inMeshEdit = doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.MeshEdit
    val action: (() -> Unit)? = when (key) {
        Key.Delete -> doc.actions::deleteInContext
        Key.Tab -> doc.studio::toggleEditSculptMode
        Key.F -> doc.view::frameSelection
        Key.F2 -> doc::renameActiveObject
        else -> if (inMeshEdit) meshEditPlainAction(doc, key) else null
    }
    action?.invoke()
    return action != null
}

private fun meshEditPlainAction(doc: Ditto3dDocument, key: Key): (() -> Unit)? = when (key) {
    Key.Spacebar -> ({ cycleMeshGizmo(doc) })
    Key.Q -> ({ doc.view.setGizmoMode(GizmoMode.Select) })
    Key.W -> ({ doc.view.setGizmoMode(GizmoMode.Move) })
    Key.G -> ({ handleMoveOrSlideKey(doc) })
    Key.R -> ({ doc.view.setGizmoMode(GizmoMode.Rotate) })
    Key.S -> ({ doc.view.setGizmoMode(GizmoMode.Scale) })
    Key.K -> ({ Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Knife) })
    Key.E -> doc.actions::extrudeActive
    Key.I -> doc.actions::insetActive
    Key.M -> ({ handleMergeOrLitKey(doc) })
    Key.O -> ({ toggleProportionalEdit(doc) })
    Key.V -> ({ Ditto3dRound2Actions.runEditOp(doc, "rip") })
    Key.Y -> ({ Ditto3dMeshDispatcher.runTopologyAction(doc, "split") })
    else -> null
}

private fun cycleMeshGizmo(doc: Ditto3dDocument) {
    val cycle = listOf(GizmoMode.Select, GizmoMode.Move, GizmoMode.Rotate, GizmoMode.Scale)
    doc.view.setGizmoMode(cycle[(cycle.indexOf(doc.state.gizmoMode) + 1) % cycle.size])
}

private fun handleMoveOrSlideKey(doc: Ditto3dDocument) {
    val inSubEdit = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    if (doc.state.gizmoMode == GizmoMode.Move && inSubEdit) {
        Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
    } else {
        doc.view.setGizmoMode(GizmoMode.Move)
    }
}

private fun toggleProportionalEdit(doc: Ditto3dDocument) {
    val prop = doc.state.proportionalEdit
    doc.state = doc.state.copy(proportionalEdit = prop.copy(enabled = !prop.enabled))
}

private fun handleMergeOrLitKey(doc: Ditto3dDocument) {
    if (doc.state.toolMode == ModelToolMode.Paint) {
        doc.view.setChannelSolo(PbrChannelSolo.Lit)
    } else {
        Ditto3dMeshDispatcher.runTopologyAction(doc, "merge-center")
    }
}

private fun cyclePaintChannelSolo(doc: Ditto3dDocument) {
    val builtIn = PbrChannelSolo.entries
    val custom = doc.state.projectSettings.customChannels().map { it.name }
    val activeCustom = doc.customChannelSolo
    if (activeCustom != null) {
        val idx = custom.indexOf(activeCustom)
        if (idx >= 0 && idx + 1 < custom.size) {
            doc.view.setCustomChannelSolo(custom[idx + 1])
        } else {
            doc.view.setChannelSolo(PbrChannelSolo.Lit)
        }
        return
    }
    val curIdx = builtIn.indexOf(doc.channelSolo)
    if (curIdx + 1 < builtIn.size) {
        doc.view.setChannelSolo(builtIn[curIdx + 1])
    } else if (custom.isNotEmpty()) {
        doc.view.setCustomChannelSolo(custom.first())
    } else {
        doc.view.setChannelSolo(PbrChannelSolo.Lit)
    }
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

/** Digits go to the number beside the handle, and a letter says which axis it is of. */
private fun handleTransformKey(doc: Ditto3dDocument, event: KeyEvent): Boolean {
    val canType = doc.state.macroMode == MacroMode.Model &&
        doc.state.toolMode == ModelToolMode.MeshEdit &&
        doc.state.gizmoMode != GizmoMode.Select
    if (!canType) return false
    val part = handleOf(event.key)
    val sign = event.utf16CodePoint.takeIf { it in PRINTED }?.toChar()
    val types = sign != null && (sign.isDigit() || sign in NUMBER_SIGNS)
    if (part == null && (!types || doc.transformFieldClosed)) return false
    // A number that is typed in the middle of a drag goes on from where the drag has got to.
    doc.interaction.finishHandleDrag()
    if (part != null) {
        doc.openTransformField(part)
    } else if (doc.shownTransformField() != null || doc.openTransformField()) {
        doc.transformKeys.typed(event)
    }
    return true
}

private fun handleEscapeStack(doc: Ditto3dDocument): Boolean = when {
    doc.interaction.cancelActiveDrag() -> true
    doc.shownTransformField() != null -> true.also { doc.closeTransformField() }
    doc.constructionTool != null -> true.also { ConstructionTool.cancel(doc) }
    doc.modelingSession.isActive -> true.also { Ditto3dModelingTool.close(doc) }
    doc.retopoSession.pendingPoints.isNotEmpty() -> true.also {
        doc.retopoSession = doc.retopoSession.copy(pendingPoints = emptyList())
    }
    doc.retopoSession.isActive -> true.also { Ditto3dRetopoTool.end(doc) }
    doc.activeActionTool != null -> true.also { doc.cancelActionTool() }
    doc.shownEditTool() != null -> true.also { doc.cancelEditTool() }
    doc.weightTransfer != null -> true.also { Ditto3dWeightTransfer.cancel(doc) }
    doc.measureSession.active -> true.also { Ditto3dMeasureTool.close(doc) }
    doc.state.gizmoMode != GizmoMode.Select -> true.also { doc.view.setGizmoMode(GizmoMode.Select) }
    else -> escapeSelection(doc)
}

/** Lets go of the chosen parts, then of vertex, edge or face mode, then of the objects, one at each press. */
private fun escapeSelection(doc: Ditto3dDocument): Boolean {
    val inSubEdit = doc.state.isInMeshSubEdit
    return when {
        inSubEdit && doc.subSelectionCounts != SubSelectionCounts() -> true.also { Ditto3dSelectMenuOps.selectNoneInContext(doc) }
        inSubEdit -> true.also { doc.view.setEditContext(EditContext.Object) }
        doc.state.selectedIds.isNotEmpty() -> true.also {
            doc.state = doc.state.withSelection(emptySet())
            doc.requestRender()
        }
        doc.isIsolating -> true.also { doc.toggleIsolation() }
        else -> false
    }
}
