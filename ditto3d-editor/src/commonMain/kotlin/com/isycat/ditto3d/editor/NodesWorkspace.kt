package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.GraphView
import com.isycat.ditto3d.viewport.SwapView
import com.isycat.ditto3d.viewport.TwoViewsArea
import com.isycat.ditto3d.viewport.ViewportHudInsets
import com.isycat.ditto3d.viewport.entry

private val MODEL_VIEW_SIZE = DpSize(264.dp, 260.dp)
private val GRAPH_VIEW_SIZE = DpSize(476.dp, 294.dp)

/** Nodes mode: the geometry nodes and the model they make. One fills the window, the other floats over it, and they swap. */
@Composable
internal fun NodesWorkspaceContent(doc: Ditto3dDocument, hudInsets: ViewportHudInsets, onResetLayout: () -> Unit) {
    val views = doc.nodeViews
    val graphName = Ditto3dStrings.viewGeometryNodes()
    val modelName = Ditto3dStrings.viewModel()
    val secondView = views.entry(graphName, modelName)
    TwoViewsArea(
        views = views,
        first = SwapView(graphName, GRAPH_VIEW_SIZE) { small ->
            GraphView(geoGraphContent(doc), doc.nodePlace, hudInsets, small, geoSocketKinds()) {
                listOf(
                    MenuItem(Ditto3dStrings.viewResetZoom()) { doc.nodePlace.goHome() },
                    MenuItem(secondView.name, checked = secondView.shown, onClick = secondView.onToggle),
                    MenuLine,
                    MenuItem(Ditto3dStrings.viewResetLayout(), onClick = onResetLayout),
                )
            }
        },
        second = SwapView(modelName, MODEL_VIEW_SIZE) { small ->
            SharedViewportArea(
                doc,
                showHandles = false,
                hudInsets = if (small) ViewportHudInsets() else hudInsets,
                onResetLayout = onResetLayout.takeUnless { small },
                small = small,
                secondView = secondView.takeUnless { small },
            )
        },
        insets = hudInsets,
        status = doc.justDone ?: geoStatus(doc.geoGraphState),
    )
}

/** The chosen node and how many there are, with the one that takes the result. */
private fun geoStatus(graph: GeoNodesGraphState): String {
    val nodes = graph.nodes.size + 1
    val count = if (nodes == 1) Ditto3dStrings.geoOneNode() else Ditto3dStrings.geoNodeCount(NumberFormatter.count(nodes))
    val chosen = graph.selectedNodeId?.let(graph::nodeById) ?: return count
    return "${chosen.kind.localizedLabel()} · $count"
}
