package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.FocusedInputRegistry
import com.isycat.ditto3d.viewport.HeadsUpOverlay
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.LeftDragMode
import com.isycat.ditto3d.viewport.LocalFocusedInputRegistry
import com.isycat.ditto3d.viewport.LocalTooltipDismissBus
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.TooltipDismissBus
import com.isycat.ditto3d.viewport.ViewMenuActions
import com.isycat.ditto3d.viewport.ViewMenuLabels
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.ditto3d.viewport.onInitialPress
import com.isycat.ditto3d.viewport.onNavigationSideButtons
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.Separator

private val HEADS_UP_BELOW_PILL = 54.dp

/**
 * Primary workspace inside [Ditto3dDocument] matching `dittoCAD`'s visual architecture:
 * - Full-bleed 3D viewport filling 100% of the canvas under the native title bar
 * - Draggable, dockable, floatable translucent panels (Hierarchy, Inspector, and split Brush + Layers in Paint mode)
 * - Static top-center 6-tab mode pill (`Edit | Sculpt | Paint | UV | Rig | Nodes`) that never shifts width
 * - Icon-only floating ActionBar at bottom-center, ViewCube + ViewMenu inset clear of docked panels
 */
@Composable
internal fun Ditto3dWorkspace(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val focusedInputs = remember { FocusedInputRegistry() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    LaunchedEffect(doc.state.activeObjectId) { doc.refreshFaceGroups() }

    val dock = remember { createDefaultPanelDock() }
    val tooltipBus = remember { TooltipDismissBus() }
    var rootSize by remember { mutableStateOf(IntSize(960, 600)) }
    val density = LocalDensity.current
    var tex2dOffsetX by remember { mutableStateOf(0f) }
    var tex2dOffsetY by remember { mutableStateOf(0f) }
    var tex2dWidthDp by remember { mutableStateOf(280.dp) }
    var tex2dHeightDp by remember { mutableStateOf(280.dp) }

    val activePanels = buildWorkspacePanels(doc)
    val leftInset = dockedEdgeInset(dock, activePanels, FloatingPanelSide.Left)
    val rightInset = dockedEdgeInset(dock, activePanels, FloatingPanelSide.Right)
    val hudInsets = ViewportHudInsets(
        headsUpTop = HEADS_UP_BELOW_PILL,
        topEnd = rightInset,
        bottomStart = leftInset,
        bottomEnd = rightInset,
    )

    CompositionLocalProvider(
        LocalFocusedInputRegistry provides focusedInputs,
        LocalTooltipDismissBus provides tooltipBus,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.window)
                .onSizeChanged { rootSize = it }
                .onNavigationSideButtons(onBack = doc.navigation::back, onForward = doc.navigation::forward)
                .onInitialPress { x, y ->
                    tooltipBus.dismissAll()
                    if (!focusedInputs.contains(x, y)) {
                        doc.transformDialog = null
                        focusManager.clearFocus(force = true)
                        runCatching { focusRequester.requestFocus() }
                    }
                }
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev -> handleDitto3dKeyEvent(doc, ev) },
        ) {
            when (doc.state.macroMode) {
                MacroMode.Model -> SharedViewportArea(
                    doc,
                    showHandles = true,
                    showActionBar = true,
                    hudInsets = hudInsets,
                    onResetLayout = dock::resetAll,
                )
                MacroMode.Rig -> Box(Modifier.fillMaxSize()) {
                    SharedViewportArea(
                        doc,
                        showHandles = false,
                        showActionBar = false,
                        hudInsets = hudInsets,
                        onResetLayout = dock::resetAll,
                    )
                    RigFloatingActionBar(
                        doc = doc,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = FLOATING_PANEL_GAP),
                    )
                }
                MacroMode.Uv -> UvWorkspaceContent(doc, leftInset, hudInsets.copy(bottomStart = FLOATING_PANEL_GAP))
                MacroMode.Nodes -> NodesSplitContent(doc, leftInset, hudInsets.copy(bottomStart = FLOATING_PANEL_GAP))
            }

            FloatingTopBarCluster(
                state = doc.state,
                menus = doc.commands(),
                setToolMode = doc::setSceneToolMode,
                setMacroMode = doc::setSceneMacroMode,
                leftInset = leftInset,
                placement = Ditto3dPreferencesPages.viewportPrefs.topMenuPlacement,
                modifier = Modifier.fillMaxWidth().padding(top = FLOATING_PANEL_GAP),
            )

            HeadsUpOverlay(
                liveReadout = doc.liveHeadsUp,
                liveNote = doc.liveHeadsUpNote,
                announcement = doc.announcement,
                onAnnouncementEnded = { ended -> if (doc.announcement == ended) doc.announcement = null },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = HEADS_UP_BELOW_PILL),
            )

            PanelDockOverlay(dock = dock, panels = activePanels, rootSize = rootSize)
            Ditto3dFloatyRail(doc = doc, rightInset = rightInset)

            if (doc.state.macroMode == MacroMode.Model &&
                doc.state.toolMode == ModelToolMode.Paint &&
                doc.texture2dViewMode != Texture2dViewMode.Hidden
            ) {
                val paneBottomPad = 54.dp
                val paneEndPad = rightInset + FLOATING_PANEL_GAP
                fun clampTex2dOffsets() {
                    with(density) {
                        val wPx = tex2dWidthDp.toPx()
                        val hPx = tex2dHeightDp.toPx()
                        val minX = (leftInset + FLOATING_PANEL_GAP).toPx() + wPx + paneEndPad.toPx() - rootSize.width
                        val maxX = paneEndPad.toPx() - FLOATING_PANEL_GAP.toPx()
                        val minY = HEADS_UP_BELOW_PILL.toPx() + hPx + paneBottomPad.toPx() - rootSize.height
                        val maxY = paneBottomPad.toPx() - FLOATING_PANEL_GAP.toPx()
                        tex2dOffsetX = tex2dOffsetX.coerceIn(minOf(minX, maxX), maxX)
                        tex2dOffsetY = tex2dOffsetY.coerceIn(minOf(minY, maxY), maxY)
                    }
                }
                val isExpanded = doc.texture2dViewMode == Texture2dViewMode.Expanded
                val paneMod = if (isExpanded) {
                    Modifier
                        .fillMaxSize()
                        .padding(
                            start = leftInset + FLOATING_PANEL_GAP,
                            end = rightInset + FLOATING_PANEL_GAP,
                            top = HEADS_UP_BELOW_PILL,
                            bottom = 68.dp,
                        )
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = paneBottomPad, end = paneEndPad)
                        .offset { IntOffset(tex2dOffsetX.toInt(), tex2dOffsetY.toInt()) }
                        .size(width = tex2dWidthDp, height = tex2dHeightDp)
                }
                Texture2dFloatingPane(
                    doc = doc,
                    expanded = isExpanded,
                    modifier = paneMod,
                    onMoveDelta = { dx, dy ->
                        tex2dOffsetX += dx
                        tex2dOffsetY += dy
                        clampTex2dOffsets()
                    },
                    onResizeDelta = { dw, dh ->
                        val oldW = tex2dWidthDp
                        val oldH = tex2dHeightDp
                        tex2dWidthDp = (tex2dWidthDp + with(density) { dw.toDp() }).coerceIn(200.dp, 680.dp)
                        tex2dHeightDp = (tex2dHeightDp + with(density) { dh.toDp() }).coerceIn(180.dp, 680.dp)
                        with(density) {
                            tex2dOffsetX += (tex2dWidthDp - oldW).toPx()
                            tex2dOffsetY += (tex2dHeightDp - oldH).toPx()
                        }
                        clampTex2dOffsets()
                    },
                )
            }
            doc.transformDialog?.let { dlg ->
                TransformNumericDialogPill(
                    doc = doc,
                    dialog = dlg,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp),
                )
            }
            if (doc.measureSession.active) {
                MeasureHudPill(
                    doc = doc,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp),
                )
            }
            Ditto3dModalDialogsOverlay(doc = doc)
        }
    }
}

private fun buildWorkspacePanels(doc: Ditto3dDocument): List<DockablePanelSpec> = listOf(
    DockablePanelSpec(
        key = PANEL_KEY_HIERARCHY,
        title = Ditto3dStrings.panelHierarchy(),
    ) { LeftSceneBody(doc, Modifier.weight(1f).fillMaxWidth()) },
) + modeSpecificPanels(doc)

private fun modeSpecificPanels(doc: Ditto3dDocument): List<DockablePanelSpec> {
    if (doc.state.macroMode in setOf(MacroMode.Uv, MacroMode.Rig)) {
        return listOf(inspectorPanelSpec(doc, PANEL_KEY_INSPECTOR, Ditto3dStrings.panelInspector()))
    }
    if (doc.state.macroMode != MacroMode.Model) return emptyList()
    return when (doc.state.toolMode) {
        ModelToolMode.Paint -> {
            val selectedLayer = doc.materialLayers.firstOrNull { it.id == doc.activePaintLayerId }
            val isFillSelected = selectedLayer != null && selectedLayer.kind == "Fill"
            listOf(
                DockablePanelSpec(
                    key = PANEL_KEY_PAINT_BRUSH,
                    title = if (isFillSelected) Ditto3dStrings.paintFillProperties() else Ditto3dStrings.paintSectionBrush(),
                ) {
                    InspectorScrollContainer(Modifier.weight(1f).fillMaxWidth()) {
                        if (isFillSelected) {
                            FillLayerPropertiesSection(doc, selectedLayer.id)
                        } else {
                            PaintBrushPanelSections(doc)
                        }
                    }
                },
                DockablePanelSpec(PANEL_KEY_PAINT_LAYERS, Ditto3dStrings.paintSectionLayers()) {
                    InspectorScrollContainer(Modifier.weight(1f).fillMaxWidth()) { PaintLayersPanelSections(doc) }
                },
            )
        }
        ModelToolMode.MeshEdit -> listOf(
            inspectorPanelSpec(doc, PANEL_KEY_INSPECTOR, Ditto3dStrings.panelInspector()),
            DockablePanelSpec(PANEL_KEY_TOOL, "Tool") {
                InspectorScrollContainer(Modifier.weight(1f).fillMaxWidth()) { MeshEditToolSections(doc) }
            },
        )
        ModelToolMode.Sculpt -> listOf(inspectorPanelSpec(doc, PANEL_KEY_TOOL, "Brush"))
    }
}

private fun inspectorPanelSpec(doc: Ditto3dDocument, key: String, title: String): DockablePanelSpec =
    DockablePanelSpec(key, title) { InspectorContent(doc, Modifier.weight(1f).fillMaxWidth()) }

@Composable
private fun LeftSceneBody(doc: Ditto3dDocument, modifier: Modifier) {
    Column(modifier) {
        SceneHierarchyContent(doc, Modifier.weight(1f).fillMaxWidth())
        if (doc.state.macroMode == MacroMode.Rig) {
            Separator()
            SkeletonBonesPanel(doc, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun SkeletonBonesPanel(doc: Ditto3dDocument, modifier: Modifier) {
    val colors = LocalColors.current
    val bones = doc.skeletonBones
    Column(modifier) {
        if (bones.isEmpty()) {
            EmptyMessage(Ditto3dStrings.timelineEmpty(), Modifier.fillMaxSize().padding(16.dp))
        } else {
            HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                for ((idx, bone) in bones.withIndex()) {
                    val selected = idx == doc.selectedBoneIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Metrics.rowHeight)
                            .background(if (selected) colors.selection else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { Ditto3dRigWeightOps.selectBone(doc, idx) }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Animation, size = 13.dp, tint = if (selected) colors.accent else colors.textMuted)
                        Spacer(Modifier.width(8.dp))
                        Label(bone.name, color = if (selected) colors.text else colors.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun NodesSplitContent(doc: Ditto3dDocument, leftClearance: androidx.compose.ui.unit.Dp, hudInsets: ViewportHudInsets) {
    Row(Modifier.fillMaxSize()) {
        NodesWorkspacePane(
            doc = doc,
            leftClearance = leftClearance,
            modifier = Modifier.weight(0.95f),
        )
        Separator(vertical = true)
        Box(Modifier.weight(1.25f).fillMaxHeight()) {
            SharedViewportArea(doc, showHandles = false, showActionBar = false, hudInsets = hudInsets)
        }
    }
}

@Composable
internal fun SharedViewportArea(
    doc: Ditto3dDocument,
    showHandles: Boolean,
    showActionBar: Boolean,
    hudInsets: ViewportHudInsets,
    onResetLayout: (() -> Unit)? = null,
) {
    val viewportInteractions = remember(doc) {
        doc.viewportCameraInteractions().copy(
            onPrimaryPick = doc.interaction::onPrimaryClick,
            onPrimaryPress = doc.interaction::onPrimaryPress,
            onPrimaryDrag = doc.interaction::onPrimaryDrag,
            onPrimaryRelease = { _, _, wasDrag -> doc.interaction.onPrimaryRelease(wasDrag) },
            isPrimaryToolDragActive = doc.interaction::isPrimaryToolDragActive,
            onBoxSelect = { sx, sy, ex, ey, shift, ctrl ->
                doc.interaction.boxSelect(BoxSelectRect(sx, sy, ex, ey, shift, ctrl))
            },
            onCircleSelect = { nx, ny, radiusNdc, shift, ctrl ->
                doc.interaction.circleSelect(CircleSelectSpec(nx, ny, radiusNdc, shift, ctrl))
            },
            onLassoSelect = { polyNormXY, shift, ctrl ->
                doc.interaction.lassoSelect(polyNormXY, shift, ctrl)
            },
            onHover = doc.interaction::onHover,
            onHoverExit = doc.interaction::onHoverExit,
            onSecondaryClick = doc.interaction::onSecondaryClick,
            matchesBrushGesture = { p, s, c, a, sh ->
                Ditto3dBrushGesture.matches(doc, BrushGestureInput(p, s, c, a, sh))
            },
            onBrushAdjust = { dx, dy -> Ditto3dBrushGesture.applyDrag(doc, dx, dy) },
            onBrushAdjustEnd = { Ditto3dBrushGesture.endDrag(doc) },
        )
    }

    Box(Modifier.fillMaxSize()) {
        SceneViewport(doc, doc.viewportPresentation, viewportInteractions, showHandles, hudInsets, {
            viewportContextMenu(doc)
        }, onResetLayout)
        sculptPaintViewportWarning(doc.state)?.let { notice ->
            CenteredViewportWarning(
                notice = notice,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(start = hudInsets.bottomStart, end = hudInsets.bottomEnd),
            )
        }
        if (showActionBar) {
            ViewportActionBar(
                doc = doc,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = FLOATING_PANEL_GAP).graphicsLayer(),
            )
        }
    }
}

private fun viewportContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    if (doc.state.macroMode != MacroMode.Model) {
        val extras = Ditto3dModeMenus.contextMenuExtras(doc)
        val resetItem = MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
            doc.view.frameSelection()
        }.takeIf { basic.isEnabled(BasicQuickAction.ResetView) }
        return extras + listOfNotNull(
            MenuItem.SEPARATOR.takeIf { extras.isNotEmpty() && resetItem != null },
            resetItem,
        )
    }
    return when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> sculptContextMenu(doc)
        ModelToolMode.Paint -> paintContextMenu(doc)
        ModelToolMode.MeshEdit -> meshEditContextMenu(doc)
    }
}

private fun sculptContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val canEdit = doc.state.activeObject()?.let { !it.locked } == true
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        add(Ditto3dModeMenus.sculptMaskMenu(doc))
        add(Ditto3dModeMenus.sculptMultiresMenu(doc))
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.brushMaskClear(), enabled = canEdit) { doc.actions.sculptMaskOp("clear") })
        add(MenuItem(Ditto3dStrings.brushMaskInvert(), enabled = canEdit) { doc.actions.sculptMaskOp("invert") })
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.toolModeEdit(), shortcut = "Tab") { doc.setSceneToolMode(ModelToolMode.MeshEdit) })
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(
                MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}

private fun paintContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        add(MenuItem(Ditto3dStrings.materialBakeMaps()) { doc.bakeMapsDialogOpen = true })
        add(MenuItem(Ditto3dStrings.paintEditMaterial()) { doc.paint.openActiveMaterialInEditor() })
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(MenuItem.SEPARATOR)
            add(
                MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}

private fun meshEditContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val hasActive = doc.state.activeObject() != null
    val inSubEdit = doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        if (hasActive && inSubEdit) {
            add(MenuItem(Ditto3dStrings.actionExtrude(), shortcut = doc.shortcutHint(Ditto3dKeys.extrude)) { doc.actions.extrudeActive() })
            add(MenuItem(Ditto3dStrings.actionInset(), shortcut = doc.shortcutHint(Ditto3dKeys.inset)) { doc.actions.insetActive() })
            add(MenuItem(Ditto3dStrings.actionBevel(), shortcut = doc.shortcutHint(Ditto3dKeys.bevel)) { doc.actions.bevelActive() })
            add(MenuItem.SEPARATOR)
            if (basic.isEnabled(BasicQuickAction.Dissolve)) {
                add(MenuItem(Ditto3dStrings.actionDissolve(), shortcut = "Ctrl+X") { doc.actions.dissolveActive() })
            }
            if (basic.isEnabled(BasicQuickAction.Delete)) {
                add(
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") {
                        doc.actions.deleteInContext()
                    },
                )
            }
            add(MenuItem(Ditto3dStrings.actionSelectInvert(), shortcut = "Ctrl+I") { doc.actions.invertSelection() })
            add(MenuItem.SEPARATOR)
        } else if (hasActive) {
            add(MenuItem(Ditto3dStrings.actionCopy(), shortcut = "Ctrl+C") { doc.copyActive() })
            add(MenuItem(Ditto3dStrings.actionPaste(), shortcut = "Ctrl+V") { doc.pasteClipboard() })
            add(
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                    doc.duplicateActive()
                },
            )
            if (basic.isEnabled(BasicQuickAction.Delete)) {
                add(
                    MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), shortcut = "Del") {
                        doc.actions.deleteInContext()
                    },
                )
            }
            add(MenuItem.SEPARATOR)
        }
        if (hasActive) {
            addAll(meshContextSubmenus(doc))
            add(MenuItem.SEPARATOR)
        }
        add(addPrimitivesSubmenu(doc))
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(
                MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}
