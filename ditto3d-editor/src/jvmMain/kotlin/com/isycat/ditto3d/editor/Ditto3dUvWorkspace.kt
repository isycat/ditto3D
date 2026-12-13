package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.UvBackdropMode
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.selectBox
import com.isycat.ditto3d.kernel.selectIslandAt
import com.isycat.ditto3d.kernel.transformSelected
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.UvCanvasInteractions
import com.isycat.ditto3d.viewport.UvEditorCanvas
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.toSnapshot
import kotlinx.coroutines.launch
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Separator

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
    val texSet = activeId?.let { doc.texturesByMesh[it]?.firstOrNull() }
    val backdropTex = texSet?.baseColor

    Box(Modifier.fillMaxSize()) {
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
                    textureRevision = doc.textureRevision,
                    texUdimCols = texSet?.udimCols ?: 1,
                    texUdimRows = texSet?.udimRows ?: 1,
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
                        onUvSculptDab = { kind, u, v, du, dv ->
                            Ditto3dRound2Actions.runUvSculptDab(doc, UvSculptDabSpec(kind, u, v, du, dv))
                        },
                    ),
                    contextMenuItems = { uvCanvasContextMenu(doc) },
                    leftClearance = leftClearance,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Separator(vertical = true)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                SharedViewportArea(doc, showHandles = false, showActionBar = false, hudInsets = hudInsets)
            }
        }
        UvFloatingActionBar(
            doc = doc,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = FLOATING_PANEL_GAP),
        )
    }
}

private fun uvCanvasContextMenu(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.actionSelectAll(), shortcut = "Ctrl+A") { doc.actions.selectAllInContext() },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvMarkSeam()) { doc.studio.runUvAction("mark-seam") },
    MenuItem(Ditto3dStrings.uvClearSeam()) { doc.studio.runUvAction("clear-seam") },
    MenuItem(Ditto3dStrings.uvAutoSeams()) { doc.studio.runUvAction("seams") },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvUnwrap()) { doc.studio.runUvAction("unwrap") },
    MenuItem(Ditto3dStrings.uvUnwrapLscm()) { doc.studio.runUvAction("lscm") },
    MenuItem(Ditto3dStrings.uvSmartProject()) { doc.studio.runUvAction("smart") },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvOrient()) { doc.studio.runUvAction("orient") },
    MenuItem(Ditto3dStrings.uvEqualize()) { doc.studio.runUvAction("avg-scale") },
    MenuItem(Ditto3dStrings.uvPackUdim()) { doc.studio.runUvAction("pack") },
    MenuItem(Ditto3dStrings.uvRelax()) { doc.studio.runUvAction("relax") },
    MenuItem.SEPARATOR,
    MenuItem(Ditto3dStrings.uvMirrorU()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
    MenuItem(Ditto3dStrings.uvMirrorV()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
)

@Composable
private fun UvFloatingActionBar(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val prefs = doc.state.uvPrefs
    val hasActive = doc.state.activeObject() != null

    FloatingActionBarRow(modifier = modifier) {
        BarIcon(Ditto3dActionIcons.selectTool, Ditto3dStrings.uvToolSelect(), prefs.activeTool == UvToolKind.Select) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Select) }
        }
        BarIcon(Icons.Move, Ditto3dStrings.uvToolMove(), prefs.activeTool == UvToolKind.Move) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Move) }
        }
        BarIcon(Icons.Rotate, Ditto3dStrings.uvToolRotate(), prefs.activeTool == UvToolKind.Rotate) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Rotate) }
        }
        BarIcon(Icons.Scale, Ditto3dStrings.uvToolScale(), prefs.activeTool == UvToolKind.Scale) {
            doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.Scale) }
        }
        val uvSculptActive = prefs.activeTool in setOf(UvToolKind.SculptGrab, UvToolKind.SculptRelax, UvToolKind.SculptPinch)
        HoldMenuBarButton(
            icon = Icons.Pen,
            tooltip = Ditto3dStrings.uvToolSculptRelax(),
            selected = uvSculptActive,
            onClick = { doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptRelax) } },
            items = {
                listOf(
                    MenuItem(Ditto3dStrings.uvToolSculptGrab(), checked = prefs.activeTool == UvToolKind.SculptGrab) {
                        doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptGrab) }
                    },
                    MenuItem(Ditto3dStrings.uvToolSculptRelax(), checked = prefs.activeTool == UvToolKind.SculptRelax) {
                        doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptRelax) }
                    },
                    MenuItem(Ditto3dStrings.uvToolSculptPinch(), checked = prefs.activeTool == UvToolKind.SculptPinch) {
                        doc.studio.updateUvPrefs { it.copy(activeTool = UvToolKind.SculptPinch) }
                    },
                )
            },
        )
        BarDivider()
        val uvDomain = doc.state.editContext.takeIf {
            it in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        } ?: EditContext.Face
        BarIcon(Ditto3dActionIcons.domainVertex, Ditto3dStrings.editDomainVertex(), selected = uvDomain == EditContext.Vertex) {
            doc.view.setEditContext(EditContext.Vertex)
        }
        BarIcon(Ditto3dActionIcons.domainEdge, Ditto3dStrings.editDomainEdge(), selected = uvDomain == EditContext.Edge) {
            doc.view.setEditContext(EditContext.Edge)
        }
        BarIcon(Ditto3dActionIcons.domainFace, Ditto3dStrings.editDomainFace(), selected = uvDomain == EditContext.Face) {
            doc.view.setEditContext(EditContext.Face)
        }
        BarDivider()
        BarIcon(Ditto3dActionIcons.domainEdge, Ditto3dStrings.uvMarkSeam(), enabled = hasActive) {
            doc.studio.runUvAction("mark-seam")
        }
        BarIcon(Ditto3dActionIcons.dissolve, Ditto3dStrings.uvClearSeam(), enabled = hasActive) {
            doc.studio.runUvAction("clear-seam")
        }
        BarIcon(Icons.Spline, Ditto3dStrings.uvAutoSeams(), enabled = hasActive) {
            doc.studio.runUvAction("seams")
        }
        BarDivider()
        HoldMenuBarButton(
            icon = Icons.Grid,
            tooltip = Ditto3dStrings.uvUnwrap(),
            selected = false,
            enabled = hasActive,
            onClick = { doc.studio.runUvAction("unwrap") },
            items = {
                listOf(
                    MenuItem(Ditto3dStrings.uvUnwrap()) { doc.studio.runUvAction("unwrap") },
                    MenuItem(Ditto3dStrings.uvUnwrapLscm()) { doc.studio.runUvAction("lscm") },
                    MenuItem(Ditto3dStrings.uvFollowQuads()) { Ditto3dRound2Actions.runEditOp(doc, "uv-follow-quads") },
                    MenuItem(Ditto3dStrings.uvSmartProject()) { doc.studio.runUvAction("smart") },
                    MenuItem.SEPARATOR,
                    MenuItem(Ditto3dStrings.uvProjectBox()) { doc.studio.runUvAction("box") },
                    MenuItem(Ditto3dStrings.uvProjectCyl()) { doc.studio.runUvAction("cylinder") },
                    MenuItem(Ditto3dStrings.uvProjectSph()) { doc.studio.runUvAction("sphere") },
                    MenuItem.SEPARATOR,
                    MenuItem(Ditto3dStrings.uvMirrorU()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
                    MenuItem(Ditto3dStrings.uvMirrorV()) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
                    MenuItem(Ditto3dStrings.uvReset()) { doc.studio.runUvAction("reset") },
                )
            },
        )
        BarIcon(Icons.BoxCollider, Ditto3dStrings.uvSmartProject(), enabled = hasActive) {
            doc.studio.runUvAction("smart")
        }
        BarDivider()
        BarIcon(Icons.Orbit, Ditto3dStrings.uvOrient(), enabled = hasActive) {
            doc.studio.runUvAction("orient")
        }
        BarIcon(Ditto3dActionIcons.subdivide, Ditto3dStrings.uvEqualize(), enabled = hasActive) {
            doc.studio.runUvAction("avg-scale")
        }
        BarIcon(Icons.Layers, Ditto3dStrings.uvPackUdim(), enabled = hasActive) {
            doc.studio.runUvAction("pack")
        }
        BarIcon(Icons.Smooth, Ditto3dStrings.uvRelax(), enabled = hasActive) {
            doc.studio.runUvAction("relax")
        }
    }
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
                        UvBackdropMode.Stretch -> Ditto3dStrings.uvBackdropStretch()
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
                onChange = { v ->
                    val nextTiles = v.toInt().coerceIn(1, 4)
                    doc.studio.updateUvPrefs { it.copy(udimTiles = nextTiles) }
                    doc.studio.syncPaintUdimGrid()
                },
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

internal fun Ditto3dStudioActions.syncPaintUdimGrid() {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val tex = doc.actor.runOnKernel { scene -> doc.paint.syncAfterUvChangeSync(scene, id) }
        if (tex != null) doc.attachMeshTexture(id, tex)
        doc.requestRender()
    }
}

internal fun Ditto3dStudioActions.selectUvIslandAt(u: Float, v: Float, additive: Boolean) {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val snap = doc.actor.runOnKernel { scene ->
            scene.uv.selectIslandAt(id, u, v, additive)
            scene.surface.syncUvOverlay(id).toSnapshot()
        }
        doc.uvOverlaySnapshot = snap
        doc.requestRender()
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
        doc.requestRender()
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
    doc.context.scope.launch {
        val tex = doc.actor.runOnKernel { scene -> doc.paint.syncAfterUvChangeSync(scene, id) }
        if (tex != null) doc.attachMeshTexture(id, tex)
        doc.actions.recordKernelUndo(Ditto3dStrings.uvTransform(), id)
        refreshUvPreview()
        doc.requestRender()
    }
}
