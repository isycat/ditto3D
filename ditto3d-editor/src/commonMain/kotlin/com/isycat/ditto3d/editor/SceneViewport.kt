package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
import com.isycat.ditto3d.viewport.CursorMenuOverlay
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.LeftDragMode
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.ViewMenuActions
import com.isycat.ditto3d.viewport.ViewMenuLabels
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.ditto3d.viewport.ViewportPresentation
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

    val cameraProvider = remember(doc) { { doc.camera } }
    val viewMenuLabels = remember(doc) { buildViewMenuLabels(doc) }
    val inPaint = doc.state.macroMode == MacroMode.Model && doc.state.toolMode == ModelToolMode.Paint
    val customChannels = doc.state.projectSettings.customChannels().map { it.name }
    val viewMenuActions = remember(
        prefs,
        doc.state.macroMode,
        doc.state.toolMode,
        doc.channelSolo,
        doc.customChannelSolo,
        customChannels,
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
            customChannelSolo = doc.customChannelSolo,
            customChannels = customChannels,
            showGrid = prefs.showGridFor(doc.state.macroMode, doc.state.toolMode),
            showWireframeOverlay = prefs.showWireframeOverlay,
            bloom = prefs.bloom,
            heightDisplacement = prefs.heightDisplacementEnabled,
            heightDisplacementScale = prefs.heightDisplacementScale,
            show2dTextureView = if (inPaint) doc.texture2dViewMode != Texture2dViewMode.Hidden else null,
            labels = viewMenuLabels,
            onSetProjection = doc.view::setProjection,
            onToggleOrthoWhenFaceOn = doc.view::toggleOrthoWhenFaceOn,
            onSetOrbitAbout = doc.view::setOrbitAbout,
            onSetShading = doc.view::updateShading,
            onSetChannelSolo = doc.view::setChannelSolo,
            onSetCustomChannelSolo = { doc.view.setCustomChannelSolo(it) },
            onToggleGrid = doc.view::toggleGrid,
            onToggleWireframeOverlay = doc.view::toggleWireframeOverlay,
            onToggleBloom = doc::toggleViewportBloom,
            onToggleHeightDisplacement = doc::toggleViewportHeightDisplacement,
            onSetHeightDisplacementScale = doc::setViewportHeightDisplacementScale,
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
            directViewport = presentation,
            cameraProvider = cameraProvider,
            leftDragMode = leftDragMode,
            brushSelectRadiusPx = prefs.brushSelectRadiusPx,
            headsUpText = "",
            headsUpNote = null,
            announcement = null,
            viewportStats = statsHud,
            showFps = prefs.showFps,
            gizmoMode = if (showHandles) doc.state.gizmoMode else GizmoMode.Select,
            gizmoOrigin = if (showHandles) doc.activeGizmoOrigin() else null,
            gizmoLitPart = if (showHandles) doc.gizmoLitPart else null,
            gizmoRotatePreview = if (showHandles) doc.gizmoRotatePreview else null,
            viewMenu = viewMenuActions,
            contextMenuItems = contextMenu,
            cursorMenu = doc.cursorPopupMenu?.let { CursorMenuOverlay(it) { doc.cursorPopupMenu = null } },
            hudInsets = hudInsets,
            interactions = interactions,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun buildViewMenuLabels(doc: SceneEditorDocument): ViewMenuLabels = ViewMenuLabels(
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

private fun formatViewportStatsHud(doc: SceneEditorDocument): String {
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

fun SceneEditorDocument.tipWithShortcut(label: String, declaration: KeyDeclaration): String {
    val hint = shortcutHint(declaration)
    return if (hint != null) "$label  $hint" else label
}

internal fun SceneEditorDocument.toggleViewportBloom() {
    state = state.copy(viewportPrefs = state.viewportPrefs.copy(bloom = !state.viewportPrefs.bloom))
    requestFastRender()
}

internal fun SceneEditorDocument.toggleViewportHeightDisplacement() {
    setViewportHeightDisplacementEnabled(!state.viewportPrefs.heightDisplacementEnabled)
}

internal fun SceneEditorDocument.setViewportHeightDisplacementEnabled(enabled: Boolean) {
    state = state.copy(viewportPrefs = state.viewportPrefs.copy(heightDisplacementEnabled = enabled))
    requestFastRender()
}

internal fun SceneEditorDocument.setViewportHeightDisplacementScale(scale: Float) {
    val clamped = scale.coerceIn(0f, MAX_HEIGHT_DISPLACEMENT_SCALE)
    state = state.copy(viewportPrefs = state.viewportPrefs.copy(heightDisplacementScale = clamped))
    requestFastRender()
}

private const val MAX_HEIGHT_DISPLACEMENT_SCALE = 0.25f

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
    onLookFrom = { cubeView ->
        view.updateCamera { it.lookFrom(cubeView.x.toFloat(), cubeView.y.toFloat(), cubeView.z.toFloat()) }
    },
    onSpinQuarter = { quarters -> view.updateCamera { it.spinQuarter(quarters) } },
)
