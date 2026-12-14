package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.layout.Layout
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
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.lookFrom
import com.isycat.ditto3d.core.spinQuarter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.DittoFloatingTopPill
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FlatMenuTab
import com.isycat.ditto3d.viewport.FlatModeTab
import com.isycat.ditto3d.viewport.FloatingPanelSide
import com.isycat.ditto3d.viewport.FocusedInputRegistry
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
import toolkit.ui.AddMenu
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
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
    LaunchedEffect(doc.state.activeObjectId) { Ditto3dFaceGroupActions.refresh(doc) }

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
                doc = doc,
                leftInset = leftInset,
                placement = Ditto3dPreferencesPages.viewportPrefs.topMenuPlacement,
                modifier = Modifier.fillMaxWidth().padding(top = FLOATING_PANEL_GAP),
            )

            PanelDockOverlay(dock = dock, panels = activePanels, rootSize = rootSize)
            Ditto3dFloatyRail(doc = doc, rightInset = rightInset)

            if (doc.state.macroMode == MacroMode.Model &&
                doc.state.toolMode == ModelToolMode.Paint &&
                doc.texture2dViewMode != Texture2dViewMode.Hidden
            ) {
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
                        .padding(bottom = 54.dp, end = rightInset + FLOATING_PANEL_GAP)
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
                    },
                    onResizeDelta = { dw, dh ->
                        tex2dWidthDp = (tex2dWidthDp + with(density) { dw.toDp() }).coerceIn(200.dp, 680.dp)
                        tex2dHeightDp = (tex2dHeightDp + with(density) { dh.toDp() }).coerceIn(180.dp, 680.dp)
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
        ModelToolMode.Paint -> listOf(
            DockablePanelSpec(PANEL_KEY_PAINT_BRUSH, Ditto3dStrings.paintSectionBrush()) {
                InspectorScrollContainer(Modifier.weight(1f).fillMaxWidth()) { PaintBrushPanelSections(doc) }
            },
            DockablePanelSpec(PANEL_KEY_PAINT_LAYERS, Ditto3dStrings.paintSectionLayers()) {
                InspectorScrollContainer(Modifier.weight(1f).fillMaxWidth()) { PaintLayersPanelSections(doc) }
            },
        )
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

// Two-pill top bar: centered 6-tab mode pill that never shifts + separate mode menus pill.
@Composable
private fun FloatingTopBarCluster(
    doc: Ditto3dDocument,
    leftInset: androidx.compose.ui.unit.Dp,
    placement: TopMenuPlacement,
    modifier: Modifier = Modifier,
) {
    val visibleMenus = visibleTopBarMenus(doc, doc.commands())
    Layout(
        modifier = modifier,
        content = {
            FloatingModeTabsPill(doc)
            if (visibleMenus.isNotEmpty()) {
                FloatingDomainMenusPill(visibleMenus)
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val modePlaceable = measurables[0].measure(loose)
        val menuPlaceable = measurables.getOrNull(1)?.measure(loose)
        val height = maxOf(modePlaceable.height, menuPlaceable?.height ?: 0)
        val modeX = ((constraints.maxWidth - modePlaceable.width) / 2).coerceAtLeast(0)
        val gapPx = FLOATING_PANEL_GAP.roundToPx()
        val leftStartPx = (leftInset + FLOATING_PANEL_GAP).roundToPx()
        layout(constraints.maxWidth, height) {
            modePlaceable.placeRelative(modeX, (height - modePlaceable.height) / 2)
            if (menuPlaceable != null) {
                val menuX = when (placement) {
                    TopMenuPlacement.NextToModePill -> (modeX + modePlaceable.width + gapPx)
                        .coerceAtMost((constraints.maxWidth - menuPlaceable.width - gapPx).coerceAtLeast(0))
                    TopMenuPlacement.TopLeftAfterHierarchy ->
                        leftStartPx
                            .coerceAtMost((modeX - menuPlaceable.width - gapPx).coerceAtLeast(leftStartPx))
                }
                menuPlaceable.placeRelative(menuX, (height - menuPlaceable.height) / 2)
            }
        }
    }
}

@Composable
private fun FloatingModeTabsPill(doc: Ditto3dDocument) {
    val inModel = doc.state.macroMode == MacroMode.Model
    DittoFloatingTopPill {
        FlatModeTab(
            label = Ditto3dStrings.toolModeEdit(),
            selected = inModel && doc.state.toolMode == ModelToolMode.MeshEdit,
            onClick = { doc.studio.setToolMode(ModelToolMode.MeshEdit) },
        )
        FlatModeTab(
            label = Ditto3dStrings.toolModeSculpt(),
            selected = inModel && doc.state.toolMode == ModelToolMode.Sculpt,
            onClick = { doc.studio.setToolMode(ModelToolMode.Sculpt) },
        )
        FlatModeTab(
            label = Ditto3dStrings.toolModePaint(),
            selected = inModel && doc.state.toolMode == ModelToolMode.Paint,
            onClick = { doc.studio.setToolMode(ModelToolMode.Paint) },
        )
        FlatModeTab(
            label = Ditto3dStrings.macroUv(),
            selected = doc.state.macroMode == MacroMode.Uv,
            onClick = { doc.studio.setMacroMode(MacroMode.Uv) },
        )
        FlatModeTab(
            label = Ditto3dStrings.macroRig(),
            selected = doc.state.macroMode == MacroMode.Rig,
            onClick = { doc.studio.setMacroMode(MacroMode.Rig) },
        )
    }
}

@Composable
private fun FloatingDomainMenusPill(visibleMenus: List<Pair<String, List<MenuItem>>>) {
    var openMenuLabel by remember { mutableStateOf<String?>(null) }
    DittoFloatingTopPill {
        for ((menuLabel, menuChildren) in visibleMenus) {
            val isOpen = openMenuLabel == menuLabel
            Box {
                FlatMenuTab(
                    label = menuLabel,
                    open = isOpen,
                    onClick = { openMenuLabel = if (isOpen) null else menuLabel },
                )
                if (isOpen) {
                    ActionBarPopupMenu(
                        items = menuChildren,
                        onDismiss = { openMenuLabel = null },
                        preferAbove = false,
                    )
                }
            }
        }
    }
}

private fun visibleTopBarMenus(doc: Ditto3dDocument, menus: List<MenuItem>): List<Pair<String, List<MenuItem>>> {
    val macro = doc.state.macroMode
    val tool = doc.state.toolMode
    val inMeshEdit = macro == MacroMode.Model && tool == ModelToolMode.MeshEdit
    val allowed = when (macro) {
        MacroMode.Model -> if (inMeshEdit) {
            setOf(Ditto3dStrings.actionMenuAdd(), "Select", Ditto3dStrings.actionMenuMesh(), "Boolean")
        } else {
            setOf(Ditto3dStrings.actionMenuMesh())
        }
        MacroMode.Uv -> setOf("Select", Ditto3dStrings.actionMenuMesh(), Ditto3dStrings.macroUv())
        MacroMode.Rig -> setOf(Ditto3dStrings.macroRig())
        MacroMode.Nodes -> emptySet()
    }
    return menus.mapNotNull { menu ->
        val lbl = menu.label
        val kids = menu.children
        if (lbl != null && lbl in allowed && !kids.isNullOrEmpty()) lbl to kids else null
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
    val prefs = doc.state.viewportPrefs
    val leftDragMode = when {
        doc.state.macroMode == MacroMode.Uv -> LeftDragMode.BoxSelect
        doc.state.macroMode == MacroMode.Rig && doc.rigSubMode == RigSubMode.WeightPaint -> LeftDragMode.SculptOrOrbit
        doc.state.macroMode != MacroMode.Model -> LeftDragMode.Orbit
        doc.state.toolMode == ModelToolMode.Sculpt || doc.state.toolMode == ModelToolMode.Paint -> LeftDragMode.SculptOrOrbit
        doc.state.toolMode == ModelToolMode.MeshEdit -> when (doc.state.selectTool) {
            SelectToolKind.Circle -> LeftDragMode.CircleSelect
            SelectToolKind.Lasso -> LeftDragMode.LassoSelect
            SelectToolKind.Box -> LeftDragMode.BoxSelect
        }
        else -> LeftDragMode.Orbit
    }
    val statsHud = formatViewportStatsHud(doc)

    val viewportInteractions = remember(doc) {
        ViewportInteractions(
            onViewportResize = doc::onViewportResize,
            onOrbitStart = doc.interaction.camera::beginOrbit,
            onOrbit = doc.interaction.camera::continueOrbit,
            onPanStart = doc.interaction.camera::beginPan,
            onPan = { dx, dy -> doc.view.updateCamera { it.pan(dx, dy) } },
            onPanPixels = doc.interaction.camera::continuePanPixels,
            onViewDragEnd = doc.interaction.camera::endViewDrag,
            onZoom = { factor -> doc.view.updateCamera { it.zoom(factor) } },
            onZoomAt = doc.interaction.camera::zoomAtCursor,
            onSpaceMouseFly = { motion, seconds, pivot, flight ->
                doc.view.updateCamera { it.flown(motion, seconds, pivot, flight) }
            },
            findSpaceMousePivot = doc.interaction.camera::spaceMousePivot,
            onLookFrom = { cubeView ->
                doc.view.updateCamera { it.lookFrom(cubeView.x.toFloat(), cubeView.y.toFloat(), cubeView.z.toFloat()) }
            },
            onSpinQuarter = { quarters -> doc.view.updateCamera { it.spinQuarter(quarters) } },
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

    val cameraProvider = remember(doc) { { doc.camera } }
    val viewMenuLabels = remember(doc) { buildViewMenuLabels(doc) }
    val inPaint = doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint
    val viewMenuActions = remember(
        prefs,
        doc.state.macroMode,
        doc.state.toolMode,
        doc.channelSolo,
        doc.texture2dViewMode,
        onResetLayout,
        viewMenuLabels,
    ) {
        ViewMenuActions(
            projection = prefs.projection,
            orthoWhenFaceOn = prefs.orthoWhenFaceOn,
            orbitAbout = prefs.orbitAbout,
            shading = prefs.shadingFor(doc.state.macroMode, doc.state.toolMode),
            channelSolo = doc.channelSolo,
            showGrid = prefs.showGridFor(doc.state.macroMode, doc.state.toolMode),
            showWireframeOverlay = prefs.showWireframeOverlay,
            bloom = prefs.bloom,
            show2dTextureView = if (inPaint) doc.texture2dViewMode != Texture2dViewMode.Hidden else null,
            labels = viewMenuLabels,
            onSetProjection = doc.view::setProjection,
            onToggleOrthoWhenFaceOn = doc.view::toggleOrthoWhenFaceOn,
            onSetOrbitAbout = doc.view::setOrbitAbout,
            onSetShading = doc.view::updateShading,
            onSetChannelSolo = doc.view::setChannelSolo,
            onToggleGrid = doc.view::toggleGrid,
            onToggleWireframeOverlay = doc.view::toggleWireframeOverlay,
            onToggleBloom = doc::toggleViewportBloom,
            onToggle2dTextureView = if (inPaint) {
                {
                    doc.texture2dViewMode = if (doc.texture2dViewMode == Texture2dViewMode.Hidden) {
                        Texture2dViewMode.Docked
                    } else {
                        Texture2dViewMode.Hidden
                    }
                }
            } else {
                null
            },
            onResetLayout = onResetLayout,
            onResetView = doc.view::frameSelection,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Ditto3dViewport(
            frameBitmap = doc.frameBitmap,
            directViewport = doc.directViewport,
            cameraProvider = cameraProvider,
            leftDragMode = leftDragMode,
            brushSelectRadiusPx = prefs.brushSelectRadiusPx,
            headsUpText = doc.liveHeadsUp,
            headsUpNote = doc.liveHeadsUpNote,
            announcement = doc.announcement,
            onAnnouncementEnded = { ended -> if (doc.announcement == ended) doc.announcement = null },
            viewportStats = statsHud,
            showFps = prefs.showFps,
            gizmoMode = if (showHandles) doc.state.gizmoMode else GizmoMode.Select,
            gizmoOrigin = if (showHandles) doc.activeGizmoOrigin() else null,
            gizmoLitPart = if (showHandles) doc.gizmoLitPart else null,
            gizmoRotatePreview = if (showHandles) doc.gizmoRotatePreview else null,
            viewMenu = viewMenuActions,
            contextMenuItems = { viewportContextMenu(doc) },
            hudInsets = hudInsets,
            interactions = viewportInteractions,
            modifier = Modifier.fillMaxSize(),
        )
        if (showActionBar) {
            ViewportActionBar(
                doc = doc,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = FLOATING_PANEL_GAP).graphicsLayer(),
            )
        }
    }
}

private fun buildViewMenuLabels(doc: Ditto3dDocument): ViewMenuLabels = ViewMenuLabels(
    viewTooltip = Ditto3dStrings.viewTitle(),
    orthographic = Ditto3dStrings.viewOrthographic(),
    perspective = Ditto3dStrings.viewPerspective(),
    perspWithOrthoFaces = Ditto3dStrings.viewPerspOrthoFaces(),
    orthoWhenFaceOn = Ditto3dStrings.viewOrthoFaceOn(),
    orbitSelection = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitSelection()}",
    orbitCursor = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitCursor()}",
    orbitView = "${Ditto3dStrings.viewOrbitAround()}: ${Ditto3dStrings.viewOrbitView()}",
    shadingStudio = Ditto3dStrings.shadingStudio(),
    shadingMatCap = Ditto3dStrings.shadingMatcap(),
    shadingWireframe = Ditto3dStrings.shadingWireframe(),
    shadingXRay = Ditto3dStrings.shadingXray(),
    grid = Ditto3dStrings.viewGrid(),
    wireframeOverlay = Ditto3dStrings.viewWireframeOverlay(),
    channelLabels = PbrChannelSolo.entries.associateWith(::pbrChannelSoloLabel),
    resetView = Ditto3dStrings.viewReset(),
    resetShortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
)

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

private fun formatViewportStatsHud(doc: Ditto3dDocument): String {
    if (doc.state.macroMode == MacroMode.Uv) return ""
    val active = doc.state.activeObject()
    val inSubEdit = doc.state.macroMode == MacroMode.Model &&
        doc.state.toolMode == ModelToolMode.MeshEdit &&
        doc.state.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
    if (active != null && inSubEdit) {
        val sel = doc.subSelectionCounts
        return when (doc.state.editContext) {
            EditContext.Vertex -> "${NumberFormatter.count(sel.vertices)} / ${NumberFormatter.count(active.vertexCount)} v · " +
                "${NumberFormatter.count(active.triangleCount)} t"
            EditContext.Edge -> "${NumberFormatter.count(sel.edges)} / ${NumberFormatter.count(active.edgeCount)} e · " +
                "${NumberFormatter.count(active.vertexCount)} v"
            else -> "${NumberFormatter.count(sel.faces)} / ${NumberFormatter.count(active.triangleCount)} f · " +
                "${NumberFormatter.count(active.vertexCount)} v"
        }
    }
    val selectedObjs = doc.state.selectedIds.mapNotNull { doc.state.objectById(it) }
    return when {
        selectedObjs.size > 1 -> {
            val verts = selectedObjs.sumOf { it.vertexCount }
            val tris = selectedObjs.sumOf { it.triangleCount }
            "${selectedObjs.size} obj · ${NumberFormatter.count(verts)} v · ${NumberFormatter.count(tris)} t"
        }
        active != null -> "${NumberFormatter.count(active.vertexCount)} v · ${NumberFormatter.count(active.triangleCount)} t"
        doc.state.stats.objectCount > 0 -> "Scene: ${NumberFormatter.count(doc.state.stats.totalVertices)} v · " +
            "${NumberFormatter.count(doc.state.stats.totalTriangles)} t"
        else -> ""
    }
}

private fun sculptContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val canEdit = doc.state.activeObject()?.let { !it.locked } == true
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        add(Ditto3dModeMenus.sculptMaskMenu(doc))
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.brushMaskClear(), enabled = canEdit) { doc.actions.sculptMaskOp("clear") })
        add(MenuItem(Ditto3dStrings.brushMaskInvert(), enabled = canEdit) { doc.actions.sculptMaskOp("invert") })
        add(MenuItem.SEPARATOR)
        add(MenuItem(Ditto3dStrings.toolModeEdit(), shortcut = "Tab") { doc.studio.setToolMode(ModelToolMode.MeshEdit) })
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
        add(MenuItem(Ditto3dStrings.materialBakeMaps()) { doc.studio.bakeMaterialMaps() })
        add(MenuItem(Ditto3dStrings.paintEditMaterial()) { doc.studio.openActiveMaterialInEditor() })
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
            add(MenuItem(Ditto3dStrings.actionCopy(), shortcut = "Ctrl+C") { doc.actions.copyActive() })
            add(MenuItem(Ditto3dStrings.actionPaste(), shortcut = "Ctrl+V") { doc.actions.pasteClipboard() })
            add(
                MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDuplicate()), shortcut = "Ctrl+D") {
                    doc.actions.duplicateActive()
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
