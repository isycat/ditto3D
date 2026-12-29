package com.isycat.dittomat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Breadcrumbs
import com.isycat.compose.ditto.Crumb
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.GraphActions
import com.isycat.compose.ditto.GraphNode
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NodeRow
import com.isycat.compose.ditto.NodeWork
import com.isycat.compose.ditto.Socket
import com.isycat.compose.ditto.SocketKind
import com.isycat.compose.ditto.Wire
import com.isycat.ditto3d.viewport.GRAPH_NODE_WIDTH
import com.isycat.ditto3d.viewport.GraphChoice
import com.isycat.ditto3d.viewport.GraphContent
import com.isycat.ditto3d.viewport.nodeEntry
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Icons

private const val OUTPUT_ROW = "out"
private val IMAGE_COLOUR = Color(0xFF6FA8FF)

/** Materials keep the places of their nodes for smaller cards than the canvas draws, so it spreads them this much. */
private const val SPREAD = 1.2f

/** What flows between nodes of a material. */
internal fun imageSocket() = SocketKind(DittoMatStrings.matSocketImage(), IMAGE_COLOUR)

private val MatGraphCategory.work: NodeWork
    get() = when (this) {
        MatGraphCategory.Generators -> NodeWork.Makes
        MatGraphCategory.FloodFill -> NodeWork.Reads
        MatGraphCategory.Adjustments -> NodeWork.Shapes
        MatGraphCategory.BlursAndWarps -> NodeWork.Changes
        MatGraphCategory.Surface, MatGraphCategory.Graphs -> NodeWork.Maths
    }

/** What a node does to the images. Those that make one image of several look alike, whatever group they are added from. */
private val MatGraphNodeKind.work: NodeWork
    get() = when (this) {
        MatGraphNodeKind.Blend, MatGraphNodeKind.HeightBlend, MatGraphNodeKind.NormalCombine, MatGraphNodeKind.RgbaMerge -> NodeWork.Joins
        MatGraphNodeKind.HeightToNormal -> NodeWork.Changes
        else -> category.work
    }

private val MatGraphNodeKind.icon: ImageVector
    get() = when {
        work == NodeWork.Joins -> DittoIcons.JoinInner
        category == MatGraphCategory.Generators -> Icons.Grid
        category == MatGraphCategory.FloodFill -> Icons.Paint
        category == MatGraphCategory.Adjustments -> Icons.Spline
        category == MatGraphCategory.BlursAndWarps -> Icons.Smooth
        category == MatGraphCategory.Graphs -> DittoIcons.AccountTree
        else -> Icons.Model
    }

private fun DittoMatGraphData.graphNodes(): List<GraphNode> {
    val image = imageSocket()
    return nodes.map { node ->
        GraphNode(
            key = node.id,
            name = node.title,
            at = Offset(node.x, node.y) * SPREAD,
            work = node.kind.work,
            rows = listOf(NodeRow.Output(OUTPUT_ROW, image.name, image)) + node.sockets.map { NodeRow.Input(it.slot, it.label, image) },
            icon = node.kind.icon,
            width = GRAPH_NODE_WIDTH,
        )
    } + GraphNode(
        key = MAT_GRAPH_OUTPUT,
        name = DittoMatStrings.matGraphOutput(),
        at = Offset(outputX, outputY) * SPREAD,
        work = NodeWork.Result,
        rows = MAT_GRAPH_OUTPUT_LABELS.mapIndexed { slot, label -> NodeRow.Input(slot, label, image) },
        icon = Icons.Material,
        width = GRAPH_NODE_WIDTH,
    )
}

private fun DittoMatGraphData.graphWires(): List<Wire> {
    val known = nodes.mapTo(HashSet()) { it.id }
    val inner = nodes.flatMap { node ->
        node.sockets.mapNotNull { (slot) -> node.inputs.getOrNull(slot)?.takeIf { it in known }?.let { wire(it, node.id, slot) } }
    }
    return inner + MAT_GRAPH_OUTPUT_LABELS.indices.mapNotNull { slot ->
        outputs.getOrNull(slot)?.takeIf { it in known }?.let { wire(it, MAT_GRAPH_OUTPUT, slot) }
    }
}

private fun wire(source: Int, target: Int, slot: Int) = Wire(Socket(source, OUTPUT_ROW), Socket(target, slot))

private val Wire.input get() = MatGraphInput(to.node as Int, to.row as Int)
private val Wire.link get() = MatGraphLink(from.node as Int, input)

/** The graph on the canvas, for the shared one. */
@Composable
internal fun matGraphContent(doc: DittoMatDocument): GraphContent {
    val graph = doc.activeGraph()
    val choice = remember(doc) { GraphChoice(MAT_GRAPH_OUTPUT) }
    val actions = remember(doc) { MatGraphActions(doc, choice) }
    val nodes = remember(graph) { graph.graphNodes() }
    val wires = remember(graph) { graph.graphWires() }
    return GraphContent(
        nodes = nodes,
        wires = wires,
        chosen = choice.with(doc.selectedGraphNodeId),
        actions = actions,
        menu = { at, node -> canvasMenu(doc, at, node) },
        onOpen = { key -> if (doc.isNested(key)) doc.openNestedGraph(key as Int) },
    )
}

private fun DittoMatDocument.isNested(key: Any?): Boolean =
    activeGraph().nodes.any { it.id == key && it.kind == MatGraphNodeKind.NestedGraph }

private class MatGraphActions(private val doc: DittoMatDocument, private val choice: GraphChoice) : GraphActions {
    override fun onChoose(nodes: Set<Any>) {
        doc.selectedGraphNodeId = choice.choose(nodes, doc.selectedGraphNodeId) as Int?
    }

    override fun onMove(nodes: Set<Any>, by: Offset) =
        doc.moveGraphNodes(nodes.mapTo(HashSet()) { it as Int }, by.x / SPREAD, by.y / SPREAD)

    override fun onWire(wire: Wire, instead: Wire?) = doc.rewireGraph(listOfNotNull(instead?.input), wire.link)

    override fun onCut(wires: List<Wire>) = doc.rewireGraph(wires.map { it.input }, null)

    override fun refuses(from: Socket, to: Socket): String? =
        if (doc.activeGraph().makesLoop(Wire(from, to).link)) DittoMatStrings.matGraphRefusesLoop() else null
}

/** What a right press on the canvas offers, or on the node [on]. */
private fun canvasMenu(doc: DittoMatDocument, at: Offset, on: Any?): List<MenuEntry> {
    val id = on as? Int
    if (id == null || id == MAT_GRAPH_OUTPUT) return graphMenu(doc, at)
    val open = MenuItem(DittoMatStrings.matGraphOpen(), DittoIcons.AccountTree) { doc.openNestedGraph(id) }
    val delete = MenuItem(DittoMatStrings.matGraphDeleteNode(), Icons.Trash, deletes = true) { doc.removeGraphNode(id) }
    return listOfNotNull(open.takeIf { doc.isNested(id) }, delete)
}

/** Adds a node, where the canvas was pressed at [at], or loads a ready-made graph. */
internal fun graphMenu(doc: DittoMatDocument, at: Offset? = null): List<MenuEntry> = listOf(
    MenuItem(DittoMatStrings.matGraphAddNode(), Icons.Plus, submenu = { addNodeMenu(doc, at) }),
    MenuItem(
        DittoMatStrings.matGraphPreset(),
        submenu = { MatGraphPreset.entries.map { preset -> MenuItem(preset.label) { doc.loadGraphPreset(preset) } } },
    ),
)

private fun addNodeMenu(doc: DittoMatDocument, at: Offset?): List<MenuEntry> = MatGraphCategory.entries.map { category ->
    MenuItem(category.title, submenu = {
        MatGraphNodeKind.entries
            .filter { it.category == category && (it != MatGraphNodeKind.GraphInput || doc.canAddGraphInput()) }
            .map { kind -> nodeEntry(kind.label, category.work) { doc.addGraphNode(kind, at?.div(SPREAD)) } }
    })
}

/** The way from the material to the nested graph on the canvas. Each step goes back to that graph. */
@Composable
internal fun OpenGraphPath(doc: DittoMatDocument, modifier: Modifier) {
    val steps = listOf(doc.data.name) + doc.openGraphs().map { it.title }
    Breadcrumbs(steps.mapIndexed { depth, title -> Crumb(title) { doc.leaveNestedGraphs(depth) } }, modifier)
}
