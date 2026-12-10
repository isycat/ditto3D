package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.selectBox
import com.isycat.ditto3d.kernel.selectIslandAt
import com.isycat.ditto3d.kernel.transformSelected
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.UvCanvasInteractions
import com.isycat.ditto3d.viewport.UvEditorCanvas
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.toSnapshot
import kotlinx.coroutines.launch
import toolkit.ui.FieldRow
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Separator

private val UV_BAR_HEIGHT = 42.dp
private val UV_BAR_CORNER = 11.dp
private val UV_TOOL_BUTTON_SIZE = 30.dp
private val UV_TOOL_ICON_SIZE = 16.dp
private val UV_DIVIDER_HEIGHT = 20.dp
private const val UV_BAR_ALPHA = 0.86f

/**
 * Full RizomUV-grade interactive UV workspace:
 * - Left pane: Interactive 2D [UvEditorCanvas] (click/marquee island selection, Move/Rotate/Scale
 *   island dragging, pan/zoom toward cursor, checker or live painted texture backdrop) + floating
 *   bottom UV Action Bar (Select/Move/Rotate/Scale | Mark/Clear/Auto Seams | SLIM/LSCM/Smart/Project
 *   | Orient/Equalize/Pack/Relax).
 * - Right pane: Live 3D viewport in Edge Selection mode so seams can be cut directly on the 3D mesh.
 */
@Composable
internal fun UvWorkspaceContent(doc: Ditto3dDocument, leftClearance: Dp, hudInsets: ViewportHudInsets) {
    val uvPrefs = doc.state.uvPrefs
    val activeId = doc.state.activeObjectId
    val backdropTex = activeId?.let { doc.texturesByMesh[it]?.firstOrNull()?.baseColor }

    Row(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight()
                .background(LocalColors.current.window),
        ) {
            UvEditorCanvas(
                snapshot = doc.uvOverlaySnapshot,
                backdropTexture = backdropTex,
                backdropMode = uvPrefs.backdrop,
                activeTool = uvPrefs.activeTool,
                udimTiles = uvPrefs.udimTiles,
                interactions = UvCanvasInteractions(
                    onClickSelect = { u, v, add -> doc.studio.selectUvIslandAt(u, v, add) },
                    onBoxSelect = { minU, minV, maxU, maxV, add ->
                        doc.studio.selectUvBox(minU, minV, maxU, maxV, add)
                    },
                    onTransformStep = { du, dv, rot, su, sv, recordUndo ->
                        doc.studio.transformSelectedUvs(UvTransformStep(du, dv, rot, su, sv, recordUndo))
                    },
                    onTransformFinish = { doc.studio.finishUvTransform() },
                ),
                modifier = Modifier.fillMaxSize().padding(start = leftClearance, top = 44.dp, bottom = 56.dp),
            )
            UvFloatingActionBar(
                doc = doc,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = leftClearance, end = FLOATING_PANEL_GAP, bottom = FLOATING_PANEL_GAP),
            )
        }
        Separator(vertical = true)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false, hudInsets = hudInsets)
        }
    }
}

@Composable
private fun UvFloatingActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val shape = RoundedCornerShape(UV_BAR_CORNER)
    val prefs = doc.state.uvPrefs
    val hasActive = doc.state.activeObject() != null
    var projectMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .height(UV_BAR_HEIGHT)
            .clip(shape)
            .background(colors.panelRaised.copy(alpha = UV_BAR_ALPHA))
            .border(1.dp, colors.borderStrong.copy(alpha = 0.8f), shape)
            .padding(horizontal = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UvBarBtn(Ditto3dActionIcons.selectTool, Ditto3dStrings.uvToolSelect(), prefs.activeTool == UvToolKind.Select) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Select) }
        }
        UvBarBtn(Icons.Move, Ditto3dStrings.uvToolMove(), prefs.activeTool == UvToolKind.Move) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Move) }
        }
        UvBarBtn(Icons.Rotate, Ditto3dStrings.uvToolRotate(), prefs.activeTool == UvToolKind.Rotate) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Rotate) }
        }
        UvBarBtn(Icons.Scale, Ditto3dStrings.uvToolScale(), prefs.activeTool == UvToolKind.Scale) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Scale) }
        }
        UvBarDivider()
        UvBarBtn(Ditto3dActionIcons.domainEdge, Ditto3dStrings.uvMarkSeam(), enabled = hasActive) {
            doc.studio.runUvAction("mark-seam")
        }
        UvBarBtn(Ditto3dActionIcons.dissolve, Ditto3dStrings.uvClearSeam(), enabled = hasActive) {
            doc.studio.runUvAction("clear-seam")
        }
        UvBarBtn(Icons.Spline, Ditto3dStrings.uvAutoSeams(), enabled = hasActive) {
            doc.studio.runUvAction("seams")
        }
        UvBarDivider()
        UvBarBtn(Icons.Grid, Ditto3dStrings.uvUnwrap(), enabled = hasActive) {
            doc.studio.runUvAction("unwrap")
        }
        UvBarBtn(Icons.BoxCollider, Ditto3dStrings.uvSmartProject(), enabled = hasActive) {
            doc.studio.runUvAction("smart")
        }
        Box {
            UvBarBtn(Icons.Sphere, Ditto3dStrings.uvProjectBox(), selected = projectMenuOpen, enabled = hasActive) {
                projectMenuOpen = true
            }
            if (projectMenuOpen) {
                ActionBarPopupMenu(
                    onDismiss = { projectMenuOpen = false },
                    items = listOf(
                        MenuItem(Ditto3dStrings.uvUnwrap()) { doc.studio.runUvAction("unwrap") },
                        MenuItem("Unwrap (LSCM)") { doc.studio.runUvAction("lscm") },
                        MenuItem(Ditto3dStrings.uvSmartProject()) { doc.studio.runUvAction("smart") },
                        MenuItem.SEPARATOR,
                        MenuItem(Ditto3dStrings.uvProjectBox()) { doc.studio.runUvAction("box") },
                        MenuItem(Ditto3dStrings.uvProjectCyl()) { doc.studio.runUvAction("cylinder") },
                        MenuItem(Ditto3dStrings.uvProjectSph()) { doc.studio.runUvAction("sphere") },
                        MenuItem.SEPARATOR,
                        MenuItem(Ditto3dStrings.uvReset()) { doc.studio.runUvAction("reset") },
                    ),
                )
            }
        }
        UvBarDivider()
        UvBarBtn(Icons.Orbit, Ditto3dStrings.uvOrient(), enabled = hasActive) {
            doc.studio.runUvAction("orient")
        }
        UvBarBtn(Ditto3dActionIcons.subdivide, Ditto3dStrings.uvEqualize(), enabled = hasActive) {
            doc.studio.runUvAction("avg-scale")
        }
        UvBarBtn(Icons.Layers, Ditto3dStrings.uvPackUdim(), enabled = hasActive) {
            doc.studio.runUvAction("pack")
        }
        UvBarBtn(Icons.Smooth, Ditto3dStrings.uvRelax(), enabled = hasActive) {
            doc.studio.runUvAction("relax")
        }
    }
}

@Composable
private fun UvBarBtn(icon: ImageVector, tooltip: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        icon = icon,
        tooltip = tooltip,
        selected = selected,
        enabled = enabled,
        size = UV_TOOL_BUTTON_SIZE,
        iconSize = UV_TOOL_ICON_SIZE,
        onClick = onClick,
    )
}

@Composable
private fun UvBarDivider() {
    Separator(Modifier.padding(horizontal = 4.dp).height(UV_DIVIDER_HEIGHT), vertical = true)
}

/**
 * Settings-only UV Inspector shown in the right floating panel when in UV mode (zero operations).
 */
@Composable
internal fun UvInspectorSections(doc: Ditto3dDocument) {
    val prefs: UvPreferencesState = doc.state.uvPrefs
    InspectorSection(title = Ditto3dStrings.uvSectionSettings(), icon = Icons.Grid) {
        FieldRow(Ditto3dStrings.uvBackdrop()) {
            DittoDropdown(
                selected = prefs.backdrop,
                options = UvBackdropMode.entries,
                label = { mode ->
                    when (mode) {
                        UvBackdropMode.Checker -> Ditto3dStrings.uvBackdropChecker()
                        UvBackdropMode.Texture -> Ditto3dStrings.uvBackdropTexture()
                        UvBackdropMode.None -> Ditto3dStrings.uvBackdropNone()
                    }
                },
                onSelect = { mode -> doc.studio.updateUvPrefs { it.copy(backdrop = mode) } },
                modifier = Modifier.weight(1f),
            )
        }
        FieldRow(Ditto3dStrings.uvAngleLimit()) {
            DpiMatchedSlider(
                value = prefs.angleLimitDeg,
                range = 15.0..89.0,
                onChange = { v -> doc.studio.updateUvPrefs { it.copy(angleLimitDeg = v) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
                suffix = "°",
            )
        }
        FieldRow(Ditto3dStrings.uvMargin()) {
            DpiMatchedSlider(
                value = prefs.islandMargin,
                range = 0.002..0.10,
                onChange = { v -> doc.studio.updateUvPrefs { it.copy(islandMargin = v) } },
                modifier = Modifier.weight(1f),
                decimals = 3,
            )
        }
        FieldRow(Ditto3dStrings.uvRelaxIters()) {
            DpiMatchedSlider(
                value = prefs.relaxIterations.toFloat(),
                range = 1.0..24.0,
                onChange = { v -> doc.studio.updateUvPrefs { it.copy(relaxIterations = v.toInt().coerceIn(1, 24)) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
            )
        }
        FieldRow(Ditto3dStrings.uvUdimTiles()) {
            DpiMatchedSlider(
                value = prefs.udimTiles.toFloat(),
                range = 1.0..4.0,
                onChange = { v -> doc.studio.updateUvPrefs { it.copy(udimTiles = v.toInt().coerceIn(1, 4)) } },
                modifier = Modifier.weight(1f),
                decimals = 0,
            )
        }
    }
}

internal data class UvTransformStep(
    val du: Float,
    val dv: Float,
    val rotRad: Float,
    val scaleU: Float,
    val scaleV: Float,
    val recordUndo: Boolean,
)

internal fun Ditto3dStudioActions.updateUvPrefs(transform: (UvPreferencesState) -> UvPreferencesState) {
    doc.state = doc.state.copy(uvPrefs = transform(doc.state.uvPrefs))
}

internal fun Ditto3dStudioActions.selectUvIslandAt(u: Float, v: Float, additive: Boolean) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val snap = doc.actor.runOnKernel { scene ->
            scene.uv.selectIslandAt(id, u, v, additive)
            scene.surface.syncUvOverlay(id).toSnapshot()
        }
        doc.uvOverlaySnapshot = snap
    }
}

internal fun Ditto3dStudioActions.selectUvBox(minU: Float, minV: Float, maxU: Float, maxV: Float, additive: Boolean) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val snap = doc.actor.runOnKernel { scene ->
            scene.uv.selectBox(id, minU, minV, maxU, maxV, if (additive) SelectionOp.Add else SelectionOp.Replace)
            scene.surface.syncUvOverlay(id).toSnapshot()
        }
        doc.uvOverlaySnapshot = snap
    }
}

internal fun Ditto3dStudioActions.transformSelectedUvs(step: UvTransformStep) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val snap = doc.actor.runOnKernel { scene ->
            scene.uv.transformSelected(id, step.du, step.dv, step.rotRad, step.scaleU, step.scaleV, step.recordUndo)
            scene.surface.syncUvOverlay(id).toSnapshot()
        }
        doc.uvOverlaySnapshot = snap
        doc.requestRender()
    }
}

internal fun Ditto3dStudioActions.finishUvTransform() {
    val id = doc.state.activeObjectId ?: return
    doc.actions.recordKernelUndo("Transform UVs", id)
    refreshUvPreview()
    doc.requestRender()
}
