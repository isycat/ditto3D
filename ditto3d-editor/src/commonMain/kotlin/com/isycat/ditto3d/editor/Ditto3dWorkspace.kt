package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.Folds
import com.isycat.compose.ditto.HeldList
import com.isycat.compose.ditto.LocalFolds
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.turnedTo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.CUBE_ROOM
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FocusedPlace
import com.isycat.ditto3d.viewport.FollowPanels
import com.isycat.ditto3d.viewport.MovableViewCube
import com.isycat.ditto3d.viewport.PanelCorners
import com.isycat.ditto3d.viewport.SecondViewEntry
import com.isycat.ditto3d.viewport.TypingWatch
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.aboveCube
import com.isycat.ditto3d.viewport.clearOf
import com.isycat.ditto3d.viewport.eyeEnd
import com.isycat.ditto3d.viewport.holdsFocused
import com.isycat.ditto3d.viewport.onInitialPress
import com.isycat.ditto3d.viewport.onNavigationSideButtons
import com.isycat.ditto3d.viewport.onSecondaryClick
import com.isycat.ditto3d.viewport.rememberCubeStand
import toolkit.ui.Icon
import toolkit.ui.LocalColors
import toolkit.ui.LocalTextFocus
import toolkit.ui.MenuItem
import toolkit.ui.TextFocus

internal val HEADS_UP_BELOW_PILL = 58.dp

/**
 * Primary workspace inside [Ditto3dDocument] matching `dittoCAD`'s visual architecture:
 * - Full-bleed 3D viewport filling 100% of the canvas under the native title bar
 * - Panels that dock, fold, float and share a place, each for one thing, with one-off tools on top of the right-hand column
 * - Static top-center 6-tab mode pill (`Edit | Sculpt | Paint | UV | Rig | Nodes`) that never shifts width
 * - Icon-only floating ActionBar at bottom-center, ViewCube + ViewMenu inset clear of docked panels; the cube is dragged to any corner, or the middle of the top or bottom
 */
@Composable
internal fun Ditto3dWorkspace(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current
    val typing = LocalTextFocus.current
    val focusedPlace = remember { FocusedPlace() }
    val backToView = remember(doc, focusManager) { BackToView(doc, focusManager, focusRequester) }
    var hasKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    LaunchedEffect(doc, doc.state.activeObjectId) {
        doc.history.unrecorded {
            doc.refreshMeshPanels()
            doc.state.activeObject()?.takeIf { it.isMesh }?.let { doc.interaction.sculptSetup.sendMaskSwitch(it.id) }
        }
    }

    val places = sceneLayout.places
    val barPlace = sceneLayout.bar
    val resetLayout = {
        sceneLayout.reset()
        doc.uvViews.reset()
        doc.nodeViews.reset()
    }
    if (doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Sculpt) AutoMaskSync(doc)
    if (doc.state.macroMode == MacroMode.Rig) ShapeKeySync(doc)
    var rootSize by remember { mutableStateOf(IntSize(960, 600)) }

    val panels = workspacePanels(doc)
    val oneOff = doc.oneOffPanel()
    LaunchedEffect(oneOff == null) {
        // The panel had the keyboard, and it goes to nothing when the panel closes.
        withFrameNanos { }
        if (oneOff == null && !hasKeyboard && !TextFocus.typing) runCatching { focusRequester.requestFocus() }
    }
    val panelKeys = panels.mapTo(HashSet()) { it.key }
    val leftInset = places.clearOf(Edge.Left, panelKeys)
    val rightInset = places.clearOf(Edge.Right, panelKeys, oneOffOpen = oneOff != null)
    val cube = rememberCubeStand(sceneLayout)
    val corners = remember { PanelCorners() }
    val hudInsets = ViewportHudInsets(
        headsUpTop = HEADS_UP_BELOW_PILL,
        start = leftInset,
        end = rightInset,
        eyeEnd = corners.eyeEnd(cube.place.takeIf { doc.showsCube() }),
        cube = cube.takeIf { doc.showsCube() },
        button = if (doc.state.macroMode == MacroMode.Model) SYMMETRY_BUTTON else 0.dp,
        corners = corners,
    )

    TypingWatch {
        CompositionLocalProvider(LocalFocusManager provides backToView) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .background(colors.window)
                    .onSizeChanged {
                        rootSize = it
                        sceneColumns.fitTo(with(density) { it.width.toDp() })
                    }
                    .onNavigationSideButtons(onBack = doc.navigation::back, onForward = doc.navigation::forward)
                    .onInitialPress { x, y ->
                        val inField = typing?.typing == true && focusedPlace.contains(x, y)
                        if (!inField) {
                            // Leaving the field first keeps what is typed in it.
                            focusManager.clearFocus(force = true)
                            doc.closeTransformField()
                            runCatching { focusRequester.requestFocus() }
                        }
                    }
                    .onFocusChanged { hasKeyboard = it.hasFocus }
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { ev -> hearsViewKey(doc, barPlace, ev) }
                    .holdsFocused(focusedPlace),
            ) {
                when (doc.state.macroMode) {
                    MacroMode.Model -> SharedViewportArea(
                        doc,
                        showHandles = true,
                        hudInsets = hudInsets,
                        onResetLayout = resetLayout,
                    ) { ModelActionBar(doc, barPlace, hudInsets) }
                    MacroMode.Rig -> SharedViewportArea(
                        doc,
                        showHandles = false,
                        hudInsets = hudInsets,
                        onResetLayout = resetLayout,
                    ) { ModeActionBar(rigTools(doc), barPlace, hudInsets) }
                    MacroMode.Uv -> UvWorkspaceContent(doc, barPlace, hudInsets, resetLayout)
                    MacroMode.Nodes -> NodesWorkspaceContent(doc, hudInsets, resetLayout)
                }

                FloatingTopBarCluster(
                    doc = doc,
                    menus = doc.commands(),
                    nodesMenu = { geoNodesMenu(doc) },
                    setToolMode = doc::setSceneToolMode,
                    setMacroMode = doc::setSceneMacroMode,
                    leftInset = leftInset,
                    rightInset = rightInset,
                    // Kept free also in the modes without them, for the bar to stand in the same place in every mode.
                    cubeRoom = CUBE_ROOM + FLOATING_GAP,
                    cubeAt = cube.place,
                    buttonRoom = SYMMETRY_BUTTON + FLOATING_GAP,
                    placement = Ditto3dPreferencesPages.viewportPrefs.topMenuPlacement,
                    modifier = Modifier.fillMaxWidth().padding(top = FLOATING_PANEL_GAP),
                    onUnderBar = { cube.underBar = it },
                )

                FollowPanels(places, corners)
                MovableViewCube(
                    camera = { doc.camera },
                    onTurn = { facing, right -> doc.view.updateCamera { it.turnedTo(facing, right) } },
                    insets = hudInsets,
                )
                CompositionLocalProvider(LocalFolds provides sceneLayout.folds) {
                    PanelArea(places, panels, Modifier.fillMaxSize(), PANEL_MARGINS, oneOff)
                }
                SymmetryButton(doc, hudInsets) { places.show(PanelKey.Symmetry.name) }

                Texture2dPlacement(doc = doc, insets = hudInsets, rootSize = rootSize)
                if (doc.measureSession.active) {
                    MeasureHudPill(
                        doc = doc,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = hudInsets.aboveCube(CubePlace.Bottom, MEASURE_ABOVE_BAR)),
                    )
                }
                Announcements(doc, hudInsets)
                EditorDialogs(doc)
            }
        }
    }
}

/** What fields are left with, by Escape for one: the view has the keyboard then, where nothing would have it otherwise. */
private class BackToView(private val doc: Ditto3dDocument, private val focus: FocusManager, private val view: FocusRequester) :
    FocusManager by focus {
    override fun clearFocus(force: Boolean) {
        focus.clearFocus(force)
        doc.closeTransformField()
        view.requestFocus()
    }
}

internal fun workspacePanels(doc: Ditto3dDocument): List<PanelSpec> = listOf(hierarchyPanel(doc)) + when (doc.state.macroMode) {
    MacroMode.Uv -> uvPanels(doc)
    MacroMode.Rig -> rigPanels(doc)
    MacroMode.Nodes -> nodesPanels(doc)
    MacroMode.Model -> listOfNotNull(symmetryPanel(doc)) + when (doc.state.toolMode) {
        ModelToolMode.MeshEdit -> meshEditPanels(doc)
        ModelToolMode.Sculpt -> sculptPanels(doc)
        ModelToolMode.Paint -> paintPanels(doc)
    }
}

@Composable
internal fun SharedViewportArea(
    doc: Ditto3dDocument,
    showHandles: Boolean,
    hudInsets: ViewportHudInsets,
    onResetLayout: (() -> Unit)? = null,
    small: Boolean = false,
    secondView: SecondViewEntry? = null,
    actionBar: @Composable BoxScope.() -> Unit = {},
) {
    val viewportInteractions = remember(doc) {
        doc.viewportCameraInteractions().copy(
            onPrimaryPick = doc.interaction::onPrimaryClick,
            onPrimaryPress = doc.interaction::onPrimaryPress,
            onPrimaryDrag = doc.interaction::onPrimaryDrag,
            onPrimaryRelease = { _, _, wasDrag -> doc.interaction.onPrimaryRelease(wasDrag) },
            onPrimaryGiveUp = { doc.interaction.giveUpPress() },
            onPrimaryHold = doc.interaction.underPress::hold,
            onPrimaryHoldEnd = doc.interaction.underPress::endHold,
            isPrimaryToolDragActive = doc.interaction::isPrimaryToolDragActive,
            pressedOnNothing = { doc.interaction.emptySpace.pressed },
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
        }, onResetLayout, small, secondView) {
            WorkOnModel(doc, Modifier.fillMaxSize())
            if (doc.measureSession.active) MeasureOnModel(doc, Modifier.fillMaxSize())
        }
        HeldList(doc.interaction.underPress.list)
        if (showHandles) TransformFieldOnView(doc, hudInsets)
        doc.brushReadout?.let { BrushReadout(doc, it) }
        sculptPaintViewportWarning(doc.state)?.let { notice ->
            CenteredViewportWarning(
                notice = notice,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(start = hudInsets.start, end = hudInsets.end),
            )
        }
        actionBar()
    }
}

@Composable
private fun ModelActionBar(doc: Ditto3dDocument, place: BarPlace, hudInsets: ViewportHudInsets) {
    when (doc.state.toolMode) {
        ModelToolMode.MeshEdit -> {
            val selection = if (barHoldsSelectionTools) listOf(selectionTools(doc, Ditto.colors.error)) else emptyList()
            ModeActionBar(meshEditTools(doc) + selection, place, hudInsets)
        }
        ModelToolMode.Paint -> ModeActionBar(paintTools(doc), place, hudInsets)
        ModelToolMode.Sculpt -> SculptActionBar(doc, place, hudInsets)
    }
}

private fun viewportContextMenu(doc: Ditto3dDocument): List<MenuItem> = when (doc.state.macroMode) {
    MacroMode.Rig -> rigContextMenu(doc)
    MacroMode.Model -> when (doc.state.toolMode) {
        ModelToolMode.Sculpt -> sculptContextMenu(doc)
        ModelToolMode.Paint -> paintContextMenu(doc)
        ModelToolMode.MeshEdit -> Ditto3dContextMenu.meshEditMenu(doc)
    }
    else -> {
        val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
        val extras = Ditto3dModeMenus.contextMenuExtras(doc)
        val resetItem = MenuItem(Ditto3dStrings.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
            doc.view.frameSelection()
        }.takeIf { basic.isEnabled(BasicQuickAction.ResetView) }
        extras + listOfNotNull(
            MenuItem.SEPARATOR.takeIf { extras.isNotEmpty() && resetItem != null },
            resetItem,
        )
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

/** Whether the large view is the 3D one, which has the view cube beside the menus. */
internal fun Ditto3dDocument.showsCube(): Boolean = when (state.macroMode) {
    MacroMode.Uv -> uvViews.swapped
    MacroMode.Nodes -> nodeViews.swapped
    MacroMode.Model, MacroMode.Rig -> true
}
