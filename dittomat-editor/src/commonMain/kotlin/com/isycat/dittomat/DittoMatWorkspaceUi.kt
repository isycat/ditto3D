package com.isycat.dittomat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.FloatingMenus
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.core.flown
import com.isycat.ditto3d.core.turnedTo
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.viewport.CUBE_ROOM
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.FLOATING_GAP
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import com.isycat.ditto3d.viewport.FollowPanels
import com.isycat.ditto3d.viewport.GraphView
import com.isycat.ditto3d.viewport.KeptLayout
import com.isycat.ditto3d.viewport.MovableViewCube
import com.isycat.ditto3d.viewport.PANELS_CLEAR_OF_FOOT
import com.isycat.ditto3d.viewport.PanelCorners
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.ditto3d.viewport.SwapView
import com.isycat.ditto3d.viewport.TwoViewsArea
import com.isycat.ditto3d.viewport.UnderBar
import com.isycat.ditto3d.viewport.ViewStatus
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.ViewportInteractions
import com.isycat.ditto3d.viewport.choiceMenu
import com.isycat.ditto3d.viewport.clearOf
import com.isycat.ditto3d.viewport.entry
import com.isycat.ditto3d.viewport.eyeEnd
import com.isycat.ditto3d.viewport.eyePadding
import com.isycat.ditto3d.viewport.keepsPointer
import com.isycat.ditto3d.viewport.rememberCubeStand
import com.isycat.ditto3d.viewport.withEyeRoom
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Icons
import toolkit.ui.LocalColors

private val LAYERS_WIDTH = 272.dp
private val SETTINGS_WIDTH = 324.dp
private val MAT_HEADS_UP_TOP = 58.dp
private val PREVIEW_SIZE = DpSize(264.dp, 260.dp)
private val GRAPH_SIZE = DpSize(580.dp, 264.dp)
private val MAT_PANEL_MARGINS = PaddingValues(
    start = FLOATING_PANEL_GAP,
    top = FLOATING_PANEL_GAP,
    end = FLOATING_PANEL_GAP,
    bottom = PANELS_CLEAR_OF_FOOT,
)

/** The layout of every material's window. */
val materialLayout = KeptLayout("material") { saved ->
    PanelPlaces(
        left = listOf(MatPanel.Layers.name),
        right = (MatPanel.entries - MatPanel.Layers).map { it.name },
        folded = emptySet(),
        wide = mapOf(Edge.Left to LAYERS_WIDTH, Edge.Right to SETTINGS_WIDTH),
        saved = saved,
    ).withEyeRoom()
}

@Composable
internal fun DittoMatWorkspace(doc: DittoMatDocument, modifier: Modifier = Modifier) {
    val places = materialLayout.places
    val panels = matPanels(doc)
    val shown = panels.mapTo(HashSet()) { it.key }
    val end = places.clearOf(Edge.Right, shown)
    val corners = remember { PanelCorners() }
    val cube = rememberCubeStand(materialLayout).takeIf { doc.showsCube() }
    val insets = ViewportHudInsets(
        headsUpTop = MAT_HEADS_UP_TOP,
        start = places.clearOf(Edge.Left, shown),
        end = end,
        eyeEnd = corners.eyeEnd(cube?.place),
        cube = cube,
        corners = corners,
    )
    Box(modifier.fillMaxSize().background(LocalColors.current.window)) {
        if (doc.data.useGraph) {
            MaterialGraphArea(doc, insets)
        } else {
            MaterialPreview(doc, insets)
            ViewStatus(layerStatus(doc))
        }
        MaterialTopBar(doc, Modifier.fillMaxWidth().padding(top = FLOATING_PANEL_GAP), insets)
        FollowPanels(places, corners)
        MovableViewCube(
            camera = { doc.camera },
            onTurn = { facing, right -> doc.updateCamera { it.turnedTo(facing, right) } },
            insets = insets,
        )
        PanelArea(places, panels, Modifier.fillMaxSize(), MAT_PANEL_MARGINS)
    }
}

/** Whether the large view is the 3D one, which has the view cube. */
fun DittoMatDocument.showsCube(): Boolean = !data.useGraph || graphViews.swapped

internal fun matPanels(doc: DittoMatDocument): List<PanelSpec> =
    if (doc.data.useGraph) graphPanels(doc) else listOf(layerStackPanel(doc)) + layerPanels(doc)

/** The node graph and the material it makes. One fills the window, the other floats over it, and they swap. */
@Composable
private fun MaterialGraphArea(doc: DittoMatDocument, insets: ViewportHudInsets) {
    val views = doc.graphViews
    val graphName = DittoMatStrings.matModeGraph()
    val previewName = DittoMatStrings.matViewPreview()
    val secondView = views.entry(graphName, previewName)
    val secondViewEntry = MenuItem(secondView.name, checked = secondView.shown, onClick = secondView.onToggle)
    TwoViewsArea(
        views = views,
        first = SwapView(graphName, GRAPH_SIZE) { small ->
            GraphView(matGraphContent(doc), doc.graphPlace, insets, small, listOf(imageSocket())) {
                previewEntries(doc) + listOf(
                    MenuItem(DittoMatStrings.matGraphZoomReset()) { doc.graphPlace.goHome() },
                    MenuLine,
                    secondViewEntry,
                )
            }
        },
        second = SwapView(previewName, PREVIEW_SIZE) { small ->
            MaterialPreview(doc, insets, small, if (small) emptyList() else listOf(MenuLine, secondViewEntry))
        },
        insets = insets,
        status = graphStatus(doc),
    ) { if (!views.swapped) OpenGraphPath(doc, Modifier.align(Alignment.TopCenter).padding(top = MAT_HEADS_UP_TOP)) }
}

/** The material on a ball or a ring, with the menu that says which and what of it shows. */
@Composable
private fun MaterialPreview(doc: DittoMatDocument, insets: ViewportHudInsets, small: Boolean = false, more: List<MenuEntry> = emptyList()) {
    val cameraProvider = remember(doc) { { doc.camera } }
    Box(Modifier.fillMaxSize()) {
        Ditto3dViewport(
            frameBitmap = null,
            directViewport = doc.directViewport,
            cameraProvider = cameraProvider,
            hudInsets = if (small) ViewportHudInsets() else insets,
            interactions = remember(doc) { doc.previewInteractions() },
            contextMenuItems = { previewEntries(doc) + more },
            modifier = Modifier.fillMaxSize(),
            small = small,
        )
        ViewEye(Modifier.align(Alignment.BottomEnd).padding(eyePadding(insets, small)), small) {
            previewEntries(doc) + more
        }
    }
}

private fun DittoMatDocument.previewInteractions() = ViewportInteractions(
    onViewportResize = ::onPreviewResize,
    onOrbit = { dy, dp -> updateCamera { it.orbit(dy, dp) } },
    onPan = { dx, dy -> updateCamera { it.pan(dx, dy) } },
    onZoom = { f -> updateCamera { it.zoom(f) } },
    onZoomAt = { f, x, y -> updateCamera { it.zoomToward(f, x, y, previewAspect) } },
    onSpaceMouseFly = { motion, seconds, pivot, flight -> updateCamera { it.flown(motion, seconds, pivot, flight) } },
    onTurn = { facing, right -> updateCamera { it.turnedTo(facing, right) } },
)

/** What the material is shown on, and which of its channels. */
private fun previewEntries(doc: DittoMatDocument): List<MenuEntry> = listOf(
    choiceMenu(
        DittoMatStrings.matPreviewShape(),
        listOf(
            MenuItem(DittoMatStrings.matPreviewSphere(), checked = doc.previewShape == MatPreviewShape.Sphere) {
                doc.setShape(MatPreviewShape.Sphere)
            },
            MenuItem(DittoMatStrings.matPreviewTorus(), checked = doc.previewShape == MatPreviewShape.Torus) {
                doc.setShape(MatPreviewShape.Torus)
            },
        ),
    ),
    choiceMenu(DittoMatStrings.matChannel(), channelEntries(doc)),
)

private fun channelEntries(doc: DittoMatDocument): List<MenuEntry> = PbrChannelSolo.entries.map { channel ->
    MenuItem(matChannelLabel(channel), checked = doc.customSoloChannel == null && doc.channelSolo == channel) { doc.setSolo(channel) }
}

/** The switch between layers and nodes in the middle of the window, and the material's menu beside it. */
@Composable
private fun MaterialTopBar(doc: DittoMatDocument, modifier: Modifier, insets: ViewportHudInsets) {
    Layout(
        content = {
            ModeSelector(
                modes = listOf(Mode(false, DittoMatStrings.matModeLayers()), Mode(true, DittoMatStrings.matModeGraph())),
                on = doc.data.useGraph,
                onMode = { if (it != doc.data.useGraph) doc.setUseGraph(it) },
                modifier = Modifier.keepsPointer(),
            )
            MaterialMenu(doc)
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val (modes, menu) = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val left = ((constraints.maxWidth - modes.width) / 2).coerceAtLeast(0)
        val right = left + modes.width + FLOATING_GAP.roundToPx() + menu.width
        val beside = (CUBE_ROOM + FLOATING_GAP).roundToPx()
        insets.cube?.underBar = UnderBar(
            topLeft = left < insets.start.roundToPx() + beside,
            topRight = right > constraints.maxWidth - insets.end.roundToPx() - beside,
        )
        layout(constraints.maxWidth, maxOf(modes.height, menu.height)) {
            modes.placeRelative(left, 0)
            menu.placeRelative(left + modes.width + FLOATING_GAP.roundToPx(), 0)
        }
    }
}

@Composable
private fun MaterialMenu(doc: DittoMatDocument) {
    val menu = FloatingMenu(DittoMatStrings.matDocType(), Icons.Material) { materialMenu(doc) }
    FloatingMenus(listOf(menu), Modifier.keepsPointer())
}

/** Nodes are added to the graph alone, as adding one to a stack of layers would put the graph in its place. */
private fun materialMenu(doc: DittoMatDocument): List<MenuEntry> {
    val export = MenuItem(DittoMatStrings.matExportSmartGroup()) { doc.exportSelectedSmartGroup() }
    return if (doc.data.useGraph) graphMenu(doc) + listOf(MenuLine, export) else listOf(export)
}

private val previewPixels: String get() = DittoMatStrings.matStatusPixels(DittoMatEvaluator.DEFAULT_PREVIEW_SIZE)

private fun layerStatus(doc: DittoMatDocument): String {
    val layers = doc.data.layers.size
    val custom = doc.data.customChannels.size
    return listOfNotNull(
        doc.selectedLayer()?.name,
        if (layers == 1) DittoMatStrings.matStatusOneLayer() else DittoMatStrings.matStatusLayers(layers),
        DittoMatStrings.matStatusCustom(custom),
        previewPixels,
    ).joinToString(STATUS_DIVIDER)
}

/** The chosen node and how many there are, with the one that takes the result. */
private fun graphStatus(doc: DittoMatDocument): String {
    val graph = doc.activeGraph()
    val nodes = graph.nodes.size + 1
    return listOfNotNull(
        graph.nodes.firstOrNull { it.id == doc.selectedGraphNodeId }?.let { "${it.title} #${it.id}" },
        if (nodes == 1) DittoMatStrings.matStatusOneNode() else DittoMatStrings.matStatusNodes(nodes),
        previewPixels,
    ).joinToString(STATUS_DIVIDER)
}

private const val STATUS_DIVIDER = " · "

private fun matChannelLabel(solo: PbrChannelSolo): String = when (solo) {
    PbrChannelSolo.Lit -> DittoMatStrings.matChannelLit()
    PbrChannelSolo.BaseColor -> DittoMatStrings.matChannelBase()
    PbrChannelSolo.Normal -> DittoMatStrings.matChannelNormal()
    PbrChannelSolo.Roughness -> DittoMatStrings.matChannelRoughness()
    PbrChannelSolo.Metallic -> DittoMatStrings.matChannelMetallic()
    PbrChannelSolo.AmbientOcclusion -> DittoMatStrings.matChannelAo()
    PbrChannelSolo.Emissive -> DittoMatStrings.matChannelEmissive()
    PbrChannelSolo.Height -> DittoMatStrings.matChannelHeight()
    PbrChannelSolo.Opacity -> DittoMatStrings.matChannelOpacity()
}
