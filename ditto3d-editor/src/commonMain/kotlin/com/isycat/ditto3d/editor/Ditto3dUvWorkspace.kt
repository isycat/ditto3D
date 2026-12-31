package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.PANELS_CLEAR_OF_FOOT
import com.isycat.ditto3d.viewport.SecondViewEntry
import com.isycat.ditto3d.viewport.SwapView
import com.isycat.ditto3d.viewport.TwoViewsArea
import com.isycat.ditto3d.viewport.UvCanvasInteractions
import com.isycat.ditto3d.viewport.UvEditorCanvas
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.choiceMenu
import com.isycat.ditto3d.viewport.entry
import com.isycat.ditto3d.viewport.eyePadding
import com.isycat.ditto3d.viewport.islandCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.ui.Icons
import kotlin.math.roundToInt
import toolkit.ui.MenuItem as BarMenuItem

private val UV_VIEW_SIZE = DpSize(264.dp, 260.dp)
private val UV_CLEAR_OF_BARS = PaddingValues(top = HEADS_UP_BELOW_PILL + FLOATING_GAP, bottom = PANELS_CLEAR_OF_FOOT + FLOATING_GAP)
private val UV_CLEAR_IN_SMALL_VIEW = 12.dp
private val UV_LABEL_WIDTH = 116.dp

/**
 * UV mode: the flat view, where islands are chosen, moved, turned and scaled, and the model, on whose edges seams are cut.
 * One fills the window and the other floats over it, and they swap.
 */
@Composable
internal fun UvWorkspaceContent(doc: Ditto3dDocument, barPlace: BarPlace, hudInsets: ViewportHudInsets, onResetLayout: () -> Unit) {
    val views = doc.uvViews
    val flatName = Ditto3dStrings.viewUvEditor()
    val modelName = Ditto3dStrings.viewModel()
    val entry = views.entry(flatName, modelName)
    TwoViewsArea(
        views = views,
        first = SwapView(flatName, UV_VIEW_SIZE) { small -> UvFlatView(doc, hudInsets, small, entry, onResetLayout) },
        second = SwapView(modelName, UV_VIEW_SIZE) { small ->
            SharedViewportArea(
                doc,
                showHandles = false,
                hudInsets = if (small) ViewportHudInsets() else hudInsets,
                onResetLayout = onResetLayout.takeUnless { small },
                small = small,
                secondView = entry.takeUnless { small },
            )
        },
        insets = hudInsets,
        status = doc.justDone ?: uvStatus(doc),
        bar = barPlace,
    ) { ModeActionBar(uvTools(doc), barPlace, hudInsets) }
}

@Composable
private fun UvFlatView(
    doc: Ditto3dDocument,
    hudInsets: ViewportHudInsets,
    small: Boolean,
    secondView: SecondViewEntry,
    onResetLayout: () -> Unit,
) {
    val uvPrefs = doc.state.uvPrefs
    val texSet = doc.activePaintSet?.let(doc.paint::texturesOf)
    val interactions = remember(doc) {
        UvCanvasInteractions(
            onClickSelect = { u, v, add -> doc.selectUvIslandAt(u, v, add) },
            onBoxSelect = { minU, minV, maxU, maxV, add ->
                doc.selectUvBox(minU, minV, maxU, maxV, add)
            },
            onTransformStep = { du, dv, rot, su, sv, recordUndo ->
                doc.transformSelectedUvs(UvTransformStep(du, dv, rot, su, sv, recordUndo))
            },
            onTransformFinish = { doc.finishUvTransform() },
            onTransformCancel = { doc.cancelUvTransform() },
            onUvSculptDab = { kind, u, v, du, dv ->
                doc.runUvSculptDab(UvSculptDabSpec(kind, u, v, du, dv))
            },
        )
    }
    val contextMenuProvider = remember(doc) { { uvCanvasContextMenu(doc) } }
    val clear = if (small) {
        PaddingValues(UV_CLEAR_IN_SMALL_VIEW)
    } else {
        PaddingValues(
            start = hudInsets.start,
            top = UV_CLEAR_OF_BARS.calculateTopPadding(),
            end = hudInsets.end,
            bottom = UV_CLEAR_OF_BARS.calculateBottomPadding(),
        )
    }
    Box(Modifier.fillMaxSize()) {
        UvEditorCanvas(
            snapshot = doc.uvOverlaySnapshot,
            backdropTexture = texSet?.baseColor,
            textureRevision = doc.textureRevision,
            texUdimCols = texSet?.udimCols ?: 1,
            texUdimRows = texSet?.udimRows ?: 1,
            backdropMode = uvPrefs.backdrop,
            activeTool = uvPrefs.activeTool,
            udimTiles = uvPrefs.udimTiles,
            interactions = interactions,
            contextMenuItems = contextMenuProvider,
            clear = clear,
            gridOpacity = Ditto3dPreferencesPages.viewportPrefs.gridOpacity,
        )
        ViewEye(Modifier.align(Alignment.BottomEnd).padding(eyePadding(hudInsets, small)), small) {
            uvViewEntries(doc, secondView.takeUnless { small }, onResetLayout)
        }
    }
}

/** What the flat view shows behind the islands, and what stands beside it. */
private fun uvViewEntries(doc: Ditto3dDocument, secondView: SecondViewEntry?, onResetLayout: () -> Unit): List<MenuEntry> = buildList {
    val backdrops = UvBackdropMode.entries.map { mode ->
        MenuItem(uvBackdropLabel(mode), checked = doc.state.uvPrefs.backdrop == mode) {
            doc.updateUvPrefs { it.copy(backdrop = mode) }
        }
    }
    if (secondView == null) {
        addAll(backdrops)
    } else {
        add(choiceMenu(Ditto3dStrings.uvBackdrop(), backdrops))
        add(MenuLine)
        add(MenuItem(secondView.name, checked = secondView.shown, onClick = secondView.onToggle))
        add(MenuLine)
        add(MenuItem(Ditto3dStrings.viewResetLayout(), onClick = onResetLayout))
    }
}

@Composable
private fun uvStatus(doc: Ditto3dDocument): String {
    val active = doc.state.activeObject() ?: return ""
    val snapshot = doc.uvOverlaySnapshot
    val counted by produceState<Int?>(null, snapshot) {
        value = snapshot?.let { withContext(Dispatchers.Default) { it.islandCount() } } ?: 0
    }
    val islands = counted ?: return ""
    val triangles = NumberFormatter.count(active.triangleCount)
    return if (islands == 1) {
        Ditto3dStrings.uvStatusOneIsland(active.name, triangles)
    } else {
        Ditto3dStrings.uvStatus(active.name, NumberFormatter.count(islands), triangles)
    }
}

private fun uvUnwrapMenuItems(doc: Ditto3dDocument): List<BarMenuItem> {
    val active = doc.state.uvPrefs.unwrapMethod
    return listOf(
        BarMenuItem(Ditto3dStrings.uvUnwrapPelt(), checked = active == UvUnwrapMethod.Pelt) {
            doc.runUvUnwrap(UvUnwrapMethod.Pelt)
        },
        BarMenuItem(Ditto3dStrings.uvUnwrapSlim(), checked = active == UvUnwrapMethod.MinimumStretch) {
            doc.runUvUnwrap(UvUnwrapMethod.MinimumStretch)
        },
        BarMenuItem(Ditto3dStrings.uvUnwrapLscm(), checked = active == UvUnwrapMethod.AngleBased) {
            doc.runUvUnwrap(UvUnwrapMethod.AngleBased)
        },
        BarMenuItem(Ditto3dStrings.uvSmartProject(), checked = active == UvUnwrapMethod.SmartProject) {
            doc.runUvUnwrap(UvUnwrapMethod.SmartProject)
        },
        BarMenuItem(Ditto3dStrings.uvFollowQuads(), checked = active == UvUnwrapMethod.FollowActiveQuads) {
            doc.runUvUnwrap(UvUnwrapMethod.FollowActiveQuads)
        },
        BarMenuItem.SEPARATOR,
        BarMenuItem(Ditto3dStrings.uvProjectBox(), checked = active == UvUnwrapMethod.Cube) {
            doc.runUvUnwrap(UvUnwrapMethod.Cube)
        },
        BarMenuItem(Ditto3dStrings.uvProjectCyl(), checked = active == UvUnwrapMethod.Cylinder) {
            doc.runUvUnwrap(UvUnwrapMethod.Cylinder)
        },
        BarMenuItem(Ditto3dStrings.uvProjectSph(), checked = active == UvUnwrapMethod.Sphere) {
            doc.runUvUnwrap(UvUnwrapMethod.Sphere)
        },
        BarMenuItem.SEPARATOR,
        BarMenuItem(Ditto3dStrings.uvMirrorU()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
        BarMenuItem(Ditto3dStrings.uvMirrorV()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
        BarMenuItem(Ditto3dStrings.uvReset()) { doc.runUvAction("reset") },
    )
}

private fun uvCanvasContextMenu(doc: Ditto3dDocument): List<BarMenuItem> = listOf(
    BarMenuItem(Ditto3dStrings.actionSelectAll(), shortcut = "Ctrl+A") { doc.actions.selectAllInContext() },
    BarMenuItem.SEPARATOR,
    BarMenuItem(Ditto3dStrings.uvMarkSeam(), shortcut = "C") { doc.runUvAction("mark-seam") },
    BarMenuItem(Ditto3dStrings.uvClearSeam(), shortcut = "Del") { doc.runUvAction("clear-seam") },
    BarMenuItem(Ditto3dStrings.uvAutoSeams()) { doc.runUvAction("seams") },
    BarMenuItem.SEPARATOR,
    BarMenuItem("${Ditto3dStrings.uvUnwrap()} (${uvUnwrapMethodLabel(doc.state.uvPrefs.unwrapMethod)})", shortcut = "U") {
        doc.runUvUnwrap()
    },
    BarMenuItem(label = Ditto3dStrings.uvUnwrapMethod(), children = uvUnwrapMenuItems(doc)),
    BarMenuItem.SEPARATOR,
    BarMenuItem(Ditto3dStrings.uvOrient()) { doc.runUvAction("orient") },
    BarMenuItem(Ditto3dStrings.uvEqualize()) { doc.runUvAction("avg-scale") },
    BarMenuItem(Ditto3dStrings.uvPackUdim(), shortcut = "P") { doc.runUvAction("pack") },
    BarMenuItem(Ditto3dStrings.uvRelax()) { doc.runUvAction("relax") },
)

/** UV mode's panels hold settings alone. What is done stands on the tool bar and in the menus. */
internal fun uvPanels(doc: Ditto3dDocument): List<PanelSpec> = listOf(uvSettingsPanel(doc))

private fun uvSettingsPanel(doc: Ditto3dDocument): PanelSpec =
    workspacePanel(PanelKey.UvSettings, Ditto3dStrings.uvSectionSettings(), Icons.Grid) { UvSettingsPanelRows(doc) }

@Composable
private fun UvSettingsPanelRows(doc: Ditto3dDocument) {
    val prefs: UvPreferencesState = doc.state.uvPrefs
    PropertyRows(column = remember { LabelColumn(UV_LABEL_WIDTH) }) {
        UvChoiceRow(
            Ditto3dStrings.uvUnwrapMethod(),
            UvUnwrapMethod.entries,
            prefs.unwrapMethod,
            USUAL_UV.unwrapMethod,
            ::uvUnwrapMethodLabel,
        ) { method ->
            doc.updateUvPrefs { it.copy(unwrapMethod = method) }
        }
        if (prefs.unwrapMethod == UvUnwrapMethod.Pelt) {
            UvNumberRow(
                Ditto3dStrings.uvPeltTension(),
                prefs.peltTension * PERCENT,
                USUAL_UV.peltTension * PERCENT,
                PELT_TENSION,
                unit = Measure.Percent,
            ) { v ->
                doc.updateUvPrefs { it.copy(peltTension = (v / PERCENT).toFloat()) }
            }
        }
        UvChoiceRow(Ditto3dStrings.uvBackdrop(), UvBackdropMode.entries, prefs.backdrop, USUAL_UV.backdrop, ::uvBackdropLabel) { mode ->
            doc.updateUvPrefs { it.copy(backdrop = mode) }
        }
        UvNumberRow(
            Ditto3dStrings.uvAngleLimit(),
            prefs.angleLimitDeg.toDouble(),
            USUAL_UV.angleLimitDeg.toDouble(),
            ANGLE_LIMIT,
            unit = Measure.Degrees,
        ) { v ->
            doc.updateUvPrefs { it.copy(angleLimitDeg = v.toFloat()) }
        }
        UvNumberRow(
            Ditto3dStrings.uvMargin(),
            prefs.islandMargin.toDouble(),
            USUAL_UV.islandMargin.toDouble(),
            MARGIN,
            decimals = 3,
            step = 0.001,
        ) { v ->
            doc.updateUvPrefs { it.copy(islandMargin = v.toFloat()) }
        }
        UvNumberRow(
            Ditto3dStrings.uvRelaxIters(),
            prefs.relaxIterations.toDouble(),
            USUAL_UV.relaxIterations.toDouble(),
            RELAX_ITERATIONS,
        ) { v ->
            doc.updateUvPrefs { it.copy(relaxIterations = v.roundToInt()) }
        }
        UvNumberRow(Ditto3dStrings.uvUdimTiles(), prefs.udimTiles.toDouble(), USUAL_UV.udimTiles.toDouble(), UDIM_TILES) { v ->
            if (v.roundToInt() != doc.state.uvPrefs.udimTiles) {
                doc.updateUvPrefs { it.copy(udimTiles = v.roundToInt()) }
                doc.syncPaintUdimGrid()
            }
        }
    }
}

@Composable
private fun <T> UvChoiceRow(name: String, options: List<T>, chosen: T, usual: T, label: (T) -> String, onChoose: (T) -> Unit) {
    PropertyRow(name, changed = changedFrom(chosen, usual), onBack = { onChoose(usual) }) {
        SelectField(options.map { Option(it, label(it)) }, chosen, onChoose, name, Modifier.weight(1f))
    }
}

@Composable
private fun UvNumberRow(
    name: String,
    value: Double,
    usual: Double,
    limits: Limits,
    unit: Measure? = null,
    decimals: Int = 0,
    step: Double = 1.0,
    onChange: (Double) -> Unit,
) {
    PropertyRow(name, changed = changedFrom(value, usual), onBack = { onChange(usual) }) {
        NumberField(value, onChange, name, Modifier.weight(1f), unit, onChange, limits, step, decimals)
    }
}

private const val PERCENT = 100.0
private val USUAL_UV = UvPreferencesState()
private val PELT_TENSION = Limits(0.0, PERCENT)
private val ANGLE_LIMIT = Limits(15.0, 89.0)
private val MARGIN = Limits(0.002, 0.10)
private val RELAX_ITERATIONS = Limits(1.0, 24.0)
private val UDIM_TILES = Limits(1.0, 4.0, fills = false)

internal fun uvBackdropLabel(mode: UvBackdropMode): String = when (mode) {
    UvBackdropMode.Checker -> Ditto3dStrings.uvBackdropChecker()
    UvBackdropMode.Texture -> Ditto3dStrings.uvBackdropTexture()
    UvBackdropMode.Stretch -> Ditto3dStrings.uvBackdropStretch()
    UvBackdropMode.None -> Ditto3dStrings.uvBackdropNone()
}

internal fun uvUnwrapMethodLabel(method: UvUnwrapMethod): String = when (method) {
    UvUnwrapMethod.Pelt -> Ditto3dStrings.uvUnwrapPelt()
    UvUnwrapMethod.MinimumStretch -> Ditto3dStrings.uvUnwrapSlim()
    UvUnwrapMethod.AngleBased -> Ditto3dStrings.uvUnwrapLscm()
    UvUnwrapMethod.SmartProject -> Ditto3dStrings.uvSmartProject()
    UvUnwrapMethod.FollowActiveQuads -> Ditto3dStrings.uvFollowQuads()
    UvUnwrapMethod.Cube -> Ditto3dStrings.uvProjectBox()
    UvUnwrapMethod.Cylinder -> Ditto3dStrings.uvProjectCyl()
    UvUnwrapMethod.Sphere -> Ditto3dStrings.uvProjectSph()
}
