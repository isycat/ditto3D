package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.Texture2dViewMode
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.showPaintFor
import com.isycat.ditto3d.core.turnedTo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.CursorMenuOverlay
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.LeftDragMode
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.SecondViewEntry
import com.isycat.ditto3d.viewport.ViewMenuActions
import com.isycat.ditto3d.viewport.ViewMenuLabels
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.menuEntries
import toolkit.appshell.keys.KeyDeclaration
import toolkit.ui.MenuItem

@Composable
internal fun SceneViewport(
    doc: SceneEditorDocument,
    presentation: ViewportPresentation?,
    interactions: ViewportInteractions,
    showHandles: Boolean,
    hudInsets: ViewportHudInsets,
    contextMenu: () -> List<MenuItem>,
    onResetLayout: (() -> Unit)?,
    small: Boolean = false,
    secondView: SecondViewEntry? = null,
    onModel: @Composable () -> Unit = {},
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
    val density = LocalDensity.current.density
    SideEffect { doc.viewportDensity = density }

    val dynamicGrid = Ditto3dPreferencesPages.viewportPrefs.dynamicGrid
    val preferredBackground = Ditto3dPreferencesPages.viewportPrefs.showBackground
    // The scale of the screen sets how far apart the grid's lines are.
    val drawn = listOf(dynamicGrid, preferredBackground, Ditto3dPreferencesPages.viewportPrefs.gridOpacity, density)
    LaunchedEffect(doc.faceGroupLight.followsBrush) { doc.faceGroupLight.brushChanged() }
    LaunchedEffect(doc, drawn) {
        if (doc.drawnPreferences != null && doc.drawnPreferences != drawn) doc.requestFastRender()
        doc.drawnPreferences = drawn
    }

    val wireframe = doc.state.wireframeShare()
    LaunchedEffect(doc, wireframe) {
        if (doc.drawnWireframe != null && doc.drawnWireframe != wireframe) doc.requestRender()
        doc.drawnWireframe = wireframe
    }
    SideEffect {
        Ditto3dPreferencesPages.macroMode = doc.state.macroMode
        Ditto3dPreferencesPages.toolMode = doc.state.toolMode
    }

    val cameraProvider = remember(doc) { { doc.camera } }
    val viewMenuLabels = remember(doc) { buildViewMenuLabels(doc) }
    val inPaint = doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint
    val customChannels = doc.state.projectSettings.customChannels().map { it.name }
    val viewMenuActions = remember(
        prefs,
        preferredBackground,
        doc.state.macroMode,
        doc.state.toolMode,
        doc.channelSolo,
        doc.customChannelSolo,
        customChannels,
        doc.texture2dViewMode,
        doc.state.projectSettings.heightMovesSurface,
        onResetLayout,
        secondView?.name,
        secondView?.shown,
        viewMenuLabels,
    ) {
        ViewMenuActions(
            projection = prefs.projection,
            orthoWhenFaceOn = prefs.orthoWhenFaceOn,
            orbitAbout = prefs.orbitAbout,
            shading = prefs.shadingFor(doc.state.macroMode, doc.state.toolMode),
            channelSolo = doc.channelSolo,
            customChannelSolo = doc.customChannelSolo,
            customChannels = customChannels,
            showPaint = if (inPaint) null else prefs.showPaintFor(doc.state.macroMode, doc.state.toolMode),
            showGrid = prefs.showGridFor(doc.state.macroMode, doc.state.toolMode),
            showBackground = prefs.showBackgroundFor(doc.state.macroMode, doc.state.toolMode, preferredBackground),
            wireframe = wireframeSetting(doc),
            bones = bonesSetting(doc),
            bloom = prefs.bloom,
            heightDisplacement = doc.state.projectSettings.heightMovesSurface,
            show2dTextureView = if (inPaint) doc.texture2dViewMode != Texture2dViewMode.Hidden else null,
            labels = viewMenuLabels,
            onSetProjection = doc.view::setProjection,
            onToggleOrthoWhenFaceOn = doc.view::toggleOrthoWhenFaceOn,
            onSetOrbitAbout = doc.view::setOrbitAbout,
            onSetShading = doc.view::updateShading,
            onSetChannelSolo = doc.view::setChannelSolo,
            onSetCustomChannelSolo = { doc.view.setCustomChannelSolo(it) },
            onTogglePaint = doc.view::togglePaint,
            onToggleGrid = doc.view::toggleGrid,
            onToggleBackground = doc.view::toggleBackground,
            onToggleBloom = doc::toggleViewportBloom,
            onToggleHeightDisplacement = doc::toggleViewportHeightDisplacement,
            depth = depthSetting(doc).takeIf { doc.state.projectSettings.heightMovesSurface },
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
            secondView = secondView,
            onResetLayout = onResetLayout,
            onResetView = doc.view::frameSelection,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Ditto3dViewport(
            frameBitmap = doc.frameBitmap,
            directViewport = presentation,
            cameraProvider = cameraProvider,
            leftDragMode = leftDragMode,
            brushSelectRadiusPx = prefs.brushSelectRadiusPx,
            status = sceneStatus(doc),
            showFps = Ditto3dHostHooks.showFps,
            gizmoMode = if (showHandles) doc.state.gizmoMode else GizmoMode.Select,
            gizmoOrigin = if (showHandles) doc.shownGizmoOrigin() else null,
            gizmoLitPart = if (showHandles) doc.gizmoLitPart else null,
            gizmoRotatePreview = if (showHandles) doc.gizmoRotatePreview else null,
            viewMenu = viewMenuActions,
            contextMenuItems = { contextMenu().menuEntries { doc.whyMenusAreOff() } },
            cursorMenu = doc.cursorPopupMenu?.let { CursorMenuOverlay(it) { doc.cursorPopupMenu = null } },
            brushRing = { doc.sculptCursor },
            hudInsets = hudInsets,
            small = small,
            interactions = interactions,
            modifier = Modifier.fillMaxSize(),
            onModel = onModel,
        )
    }
}

private fun buildViewMenuLabels(doc: SceneEditorDocument): ViewMenuLabels = ViewMenuLabels(
    projectionTitle = Ditto3dStrings.viewProjection(),
    orthographic = Ditto3dStrings.viewOrthographic(),
    perspective = Ditto3dStrings.viewPerspective(),
    perspWithOrthoFaces = Ditto3dStrings.viewPerspOrthoFaces(),
    orthoWhenFaceOn = Ditto3dStrings.viewOrthoFaceOn(),
    orbitTitle = Ditto3dStrings.viewOrbitAround(),
    orbitSelection = Ditto3dStrings.viewOrbitSelection(),
    orbitCursor = Ditto3dStrings.viewOrbitCursor(),
    orbitView = Ditto3dStrings.viewOrbitView(),
    shadingTitle = Ditto3dStrings.viewShading(),
    shadingStudio = Ditto3dStrings.shadingStudio(),
    shadingSculptClay = Ditto3dStrings.shadingClay(),
    shadingSolidSimple = Ditto3dStrings.shadingSolid(),
    shadingMatCap = Ditto3dStrings.shadingMatcap(),
    shadingWireframe = Ditto3dStrings.shadingWireframe(),
    shadingXRay = Ditto3dStrings.shadingXray(),
    paint = Ditto3dStrings.viewPaint(),
    grid = Ditto3dStrings.viewGrid(),
    background = Ditto3dStrings.viewBackground(),
    bloom = Ditto3dStrings.viewBloom(),
    heightDisplacement = Ditto3dStrings.viewHeightDisplacement(),
    texture2dView = Ditto3dStrings.viewTexture2d(),
    channelTitle = Ditto3dStrings.viewChannel(),
    channelLabels = PbrChannelSolo.entries.associateWith(::pbrChannelSoloLabel),
    resetLayout = Ditto3dStrings.viewResetLayout(),
    resetView = Ditto3dStrings.viewReset(),
    resetShortcut = doc.shortcutHint(Ditto3dKeys.frameSelection),
)

internal fun pbrChannelSoloLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> Ditto3dStrings.channelLit()
    PbrChannelSolo.BaseColor -> Ditto3dStrings.channelBaseColor()
    PbrChannelSolo.Normal -> Ditto3dStrings.channelNormal()
    PbrChannelSolo.Roughness -> Ditto3dStrings.channelRoughness()
    PbrChannelSolo.Metallic -> Ditto3dStrings.channelMetallic()
    PbrChannelSolo.AmbientOcclusion -> Ditto3dStrings.channelAo()
    PbrChannelSolo.Emissive -> Ditto3dStrings.channelEmissive()
    PbrChannelSolo.Height -> Ditto3dStrings.channelHeight()
    PbrChannelSolo.Opacity -> Ditto3dStrings.paintOpacity()
}

fun SceneEditorDocument.shortcutHint(declaration: KeyDeclaration): String? = Ditto3dKeys.formatShortcut(declaration)

internal fun SceneEditorDocument.toggleViewportBloom() {
    state = state.copy(viewportPrefs = state.viewportPrefs.copy(bloom = !state.viewportPrefs.bloom))
    requestFastRender()
}

internal fun SceneEditorDocument.toggleViewportHeightDisplacement() {
    setHeightMovesSurface(!state.projectSettings.heightMovesSurface)
}

internal fun SceneEditorDocument.setHeightMovesSurface(moves: Boolean) {
    state = state.copy(projectSettings = state.projectSettings.copy(heightMovesSurface = moves))
    changedOutsideHistory()
    requestFastRender()
}

internal fun SceneEditorDocument.setHeightDepth(depth: Float) {
    val clamped = depth.coerceIn(0f, MAX_HEIGHT_DEPTH)
    state = state.copy(projectSettings = state.projectSettings.copy(heightDepth = clamped))
    changedOutsideHistory()
    requestFastRender()
}

internal const val MAX_HEIGHT_DEPTH = 0.25f

internal fun SceneEditorDocument.viewportCameraInteractions() = ViewportInteractions(
    onViewportResize = this::onViewportResize,
    onOrbitStart = cameraController::beginOrbit,
    onOrbit = cameraController::continueOrbit,
    onPanStart = cameraController::beginPan,
    onPan = { dx, dy -> view.updateCamera { it.pan(dx, dy) } },
    onPanPixels = cameraController::continuePanPixels,
    onViewDragEnd = cameraController::endViewDrag,
    onZoom = { factor -> view.updateCamera { it.zoom(factor) } },
    onZoomAt = cameraController::zoomAtCursor,
    onSpaceMouseFly = { motion, seconds, pivot, flight ->
        view.updateCamera { it.flown(motion, seconds, pivot, flight) }
    },
    findSpaceMousePivot = cameraController::spaceMousePivot,
    onTurn = { facing, right -> view.updateCamera { it.turnedTo(facing, right) } },
)
