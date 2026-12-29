package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.MenuSetting
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.ProportionalEditState
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.kernel.FalloffCurve
import toolkit.ui.Icons
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private val BRUSH_RADII = Limits(8.0, 200.0)
private val PULL_RADII = 0.1f..4f
private val GRID_STEPS = 0.05f..2f
private val DEPTHS = 0f..MAX_HEIGHT_DEPTH
private val PIXELS_WIDTH = 96.dp

/** What a hold on the select tool opens: how it selects, and what it reaches. */
internal fun selectMenu(doc: Ditto3dDocument): List<MenuEntry> {
    val prefs = doc.state.viewportPrefs
    fun kind(tool: SelectToolKind, name: String, icon: ImageVector) = MenuItem(
        name,
        icon.takeIf { doc.state.selectTool != tool },
        checked =
        doc.state.selectTool == tool,
    ) {
        doc.view.setGizmoMode(GizmoMode.Select)
        doc.state = doc.state.copy(selectTool = tool)
    }
    return listOfNotNull(
        kind(SelectToolKind.Box, Labels.selectModeBox(), Ditto3dActionIcons.selectTool),
        kind(SelectToolKind.Circle, Labels.selectModeCircle(), Icons.Orbit),
        kind(SelectToolKind.Lasso, Labels.selectModeLasso(), Icons.Spline),
        MenuLine,
        MenuItem(Labels.selectThrough(), checked = prefs.xraySelection, about = Labels.selectThroughTip()) {
            doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(xraySelection = !prefs.xraySelection))
            doc.requestRender()
        },
        brushRadiusSetting(doc).takeIf { doc.state.selectTool == SelectToolKind.Circle },
    )
}

private fun brushRadiusSetting(doc: Ditto3dDocument) = MenuSetting(Labels.selectBrushRadius(), PIXELS_WIDTH) {
    fun set(radius: Double) {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(brushSelectRadiusPx = radius.toFloat()))
    }
    NumberField(
        doc.state.viewportPrefs.brushSelectRadiusPx.toDouble(),
        { set(it) },
        Labels.selectBrushRadius(),
        unit = Measure.Pixels,
        onLive = { set(it) },
        limits = BRUSH_RADII,
        decimals = 0,
    )
}

/** What a hold on Move opens: how what is not selected follows. */
internal fun moveMenu(doc: Ditto3dDocument): List<MenuEntry> {
    val pull = doc.state.proportionalEdit
    return listOf(
        MenuItem(Labels.editSectionProportional(), keys = "O", checked = pull.enabled, about = Labels.editPropTip()) {
            doc.changePull { it.copy(enabled = !it.enabled) }
        },
        MenuItem(Labels.editPropConnected(), checked = pull.connectedOnly, about = Labels.editPropConnectedTip()) {
            doc.changePull { it.copy(connectedOnly = !it.connectedOnly) }
        },
        MenuLine,
        lengthSetting(doc, Labels.editPropRadius(), PULL_RADII, { doc.state.proportionalEdit.radius }) { metres ->
            doc.changePull { it.copy(radius = metres) }
        },
        MenuSetting(Labels.brushFalloff()) {
            SelectField(
                options = FalloffCurve.entries.map { Option(it, it.name) },
                chosen = FalloffCurve.entries.getOrElse(doc.state.proportionalEdit.falloffOrdinal) { FalloffCurve.Smooth },
                onChoose = { curve -> doc.changePull { it.copy(falloffOrdinal = curve.ordinal) } },
                name = Labels.brushFalloff(),
            )
        },
    )
}

private fun Ditto3dDocument.changePull(change: (ProportionalEditState) -> ProportionalEditState) {
    state = state.copy(proportionalEdit = change(state.proportionalEdit))
}

/** What a hold on the magnet opens: what it snaps to. */
internal fun snapMenu(doc: Ditto3dDocument): List<MenuEntry> {
    val snap = doc.state.snapSettings
    val targets = SnapTargetKind.entries.map { target ->
        MenuItem(snapTargetLabel(target), checked = snap.enabled && snap.target == target) {
            Ditto3dModelingTool.setSnapTarget(doc, target)
        }
    }
    if (snap.target != SnapTargetKind.Grid) return targets
    return targets + MenuLine + lengthSetting(doc, Labels.snapStepLabel(), GRID_STEPS, { doc.state.snapSettings.gridStep }) { metres ->
        doc.state = doc.state.copy(snapSettings = doc.state.snapSettings.copy(gridStep = metres))
    }
}

/** How far the height map moves the surface. */
internal fun depthSetting(doc: SceneEditorDocument): MenuEntry = lengthSetting(
    doc,
    Labels.paintDisplacementDepth(),
    DEPTHS,
    { doc.state.projectSettings.heightDepth },
    doc::setHeightDepth,
)

/** How strong the wireframe over the model is in the mode in use. */
internal fun wireframeSetting(doc: SceneEditorDocument): MenuEntry =
    MenuSetting(Labels.viewWireframeOverlay()) { WireframeField(doc.state.macroMode, doc.state.toolMode) }

/** How strong the bones over the model are in the mode in use. */
internal fun bonesSetting(doc: SceneEditorDocument): MenuEntry =
    MenuSetting(Labels.viewBones()) { BonesField(doc.state.macroMode, doc.state.toolMode) }

private fun lengthSetting(
    doc: SceneEditorDocument,
    name: String,
    metres: ClosedFloatingPointRange<Float>,
    value: () -> Float,
    set: (Float) -> Unit,
) = MenuSetting(name) {
    val length = doc.sceneLength()
    NumberField(
        length.shown(value()),
        { set(length.kept(it)) },
        name,
        unit = length.measure,
        onLive = { set(length.kept(it)) },
        limits = Limits(length.shown(metres.start), length.shown(metres.endInclusive)),
        step = length.step,
        decimals = length.decimals,
    )
}
