package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.GraphActions
import com.isycat.compose.ditto.GraphNode
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.NodeRow
import com.isycat.compose.ditto.NodeWork
import com.isycat.compose.ditto.Socket
import com.isycat.compose.ditto.SocketKind
import com.isycat.compose.ditto.SocketShape
import com.isycat.compose.ditto.Wire
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.GRAPH_NODE_WIDTH
import com.isycat.ditto3d.viewport.GraphChoice
import com.isycat.ditto3d.viewport.GraphContent
import com.isycat.ditto3d.viewport.nodeEntry
import toolkit.ui.Icons

private const val OUTPUT_ROW = "out"
private const val SECOND_INPUT = 1
private val MESH_COLOUR = Color(0xFF39D98A)
private val CURVE_COLOUR = Color(0xFFF5B041)
private val POINTS_COLOUR = Color(0xFF38BDF8)
private val GEOMETRY_COLOUR = Color(0xFFA78BFA)

private fun meshSocket() = SocketKind(Ditto3dStrings.geoSockMesh(), MESH_COLOUR, SocketShape.Square)
private fun curveSocket() = SocketKind(Ditto3dStrings.geoSockCurve(), CURVE_COLOUR, SocketShape.Square)
private fun pointsSocket() = SocketKind(Ditto3dStrings.geoSockPoints(), POINTS_COLOUR, SocketShape.Square)
private fun geometrySocket() = SocketKind(Ditto3dStrings.geoSockGeometry(), GEOMETRY_COLOUR, SocketShape.Square)

/** What flows in geometry nodes, for the legend. */
internal fun geoSocketKinds(): List<SocketKind> = listOf(meshSocket(), curveSocket(), pointsSocket(), geometrySocket())

private fun GeoSocketType.socket(): SocketKind = when (this) {
    GeoSocketType.Mesh -> meshSocket()
    GeoSocketType.Curve -> curveSocket()
    GeoSocketType.Points -> pointsSocket()
    GeoSocketType.Any -> geometrySocket()
}

/** Joined and scattered meshes are drawn as geometry, though they go wherever a mesh goes. */
private fun GeoNodeKind.outputSocket(): SocketKind =
    if (this == GeoNodeKind.JoinGeometry || this == GeoNodeKind.InstanceOnPoints) geometrySocket() else output.socket()

private val GeoNodeCategory.work: NodeWork
    get() = when (this) {
        GeoNodeCategory.Primitives -> NodeWork.Makes
        GeoNodeCategory.Curves -> NodeWork.Shapes
        GeoNodeCategory.MeshOps -> NodeWork.Changes
        GeoNodeCategory.Combine -> NodeWork.Joins
    }

private fun GeoNodeKind.icon(): ImageVector = when {
    this == GeoNodeKind.Icosphere || this == GeoNodeKind.UvSphere -> Icons.Sphere
    this == GeoNodeKind.Grid -> Icons.Grid
    this == GeoNodeKind.Torus || this == GeoNodeKind.CurveCircle -> Icons.Orbit
    category == GeoNodeCategory.Curves -> Icons.Spline
    category == GeoNodeCategory.Combine -> Ditto3dActionIcons.booleanVenn
    else -> Ditto3dActionIcons.meshCube
}

private fun GeoNodesGraphState.graphNodes(): List<GraphNode> = nodes.map { graphNode(it) } + GraphNode(
    key = GEO_GROUP_OUTPUT,
    name = Ditto3dStrings.geoOutput(),
    at = Offset(outputX, outputY),
    work = NodeWork.Result,
    rows = listOf(NodeRow.Input(0, Ditto3dStrings.geoSockGeometry(), geometrySocket())),
    icon = Ditto3dActionIcons.meshCube,
    width = GRAPH_NODE_WIDTH,
)

private fun GeoNodesGraphState.graphNode(node: GeoNodeItem): GraphNode {
    // An input takes the colour of what is wired to it.
    fun input(slot: Int, type: GeoSocketType?, source: Int?) = type?.let {
        NodeRow.Input(slot, node.kind.inputLabel(slot), source?.let(::nodeById)?.kind?.outputSocket() ?: type.socket())
    }
    val output = node.kind.outputSocket()
    return GraphNode(
        key = node.id,
        name = node.kind.localizedLabel(),
        at = Offset(node.x, node.y),
        work = node.kind.category.work,
        rows = listOfNotNull(
            NodeRow.Output(OUTPUT_ROW, output.name, output),
            input(0, node.kind.input0, node.in0),
            input(SECOND_INPUT, node.kind.input1, node.in1),
        ),
        icon = node.kind.icon(),
        width = GRAPH_NODE_WIDTH,
    )
}

private fun GeoNodesGraphState.graphWires(): List<Wire> = nodes.flatMap { node ->
    listOfNotNull(node.in0?.let { wire(it, node.id, 0) }, node.in1?.let { wire(it, node.id, SECOND_INPUT) })
} + listOfNotNull(outputNodeId?.let { wire(it, GEO_GROUP_OUTPUT, 0) })

private fun wire(source: Int, target: Int, slot: Int) = Wire(Socket(source, OUTPUT_ROW), Socket(target, slot))

private val Wire.source get() = from.node as Int
private val Wire.input get() = GeoInput(to.node as Int, to.row as Int)

/** The document's geometry nodes for the shared canvas. */
@Composable
internal fun geoGraphContent(doc: Ditto3dDocument): GraphContent {
    val graph = doc.geoGraphState
    val choice = remember(doc) { GraphChoice(GEO_GROUP_OUTPUT) }
    val actions = remember(doc) { GeoGraphActions(doc, choice) }
    val nodes = remember(graph) { graph.graphNodes() }
    val wires = remember(graph) { graph.graphWires() }
    return GraphContent(nodes, wires, choice.with(graph.selectedNodeId), actions) { at, node -> geoCanvasMenu(doc, at, node) }
}

private class GeoGraphActions(private val doc: Ditto3dDocument, private val choice: GraphChoice) : GraphActions {
    override fun onChoose(nodes: Set<Any>) {
        val graph = doc.geoGraphState
        doc.geoGraphState = graph.copy(selectedNodeId = choice.choose(nodes, graph.selectedNodeId) as Int?)
    }

    override fun onMove(nodes: Set<Any>, by: Offset) = doc.moveGeoNodes(nodes.mapTo(HashSet()) { it as Int }, by.x, by.y)

    override fun onWire(wire: Wire, instead: Wire?) = doc.rewireGeoNodes(listOfNotNull(instead?.input), GeoLink(wire.source, wire.input))

    override fun onCut(wires: List<Wire>) = doc.rewireGeoNodes(wires.map { it.input }, null)

    override fun refuses(from: Socket, to: Socket): String? {
        val graph = doc.geoGraphState
        val link = GeoLink(from.node as Int, GeoInput(to.node as Int, to.row as Int))
        return when (graph.refusalOf(link)) {
            null -> null
            GeoRefusal.Loop -> Ditto3dStrings.geoRefusesLoop()
            GeoRefusal.Kind -> {
                val given = graph.nodeById(link.source)?.kind?.output ?: GeoSocketType.Any
                Ditto3dStrings.geoRefusesKind(given.socket().name, (graph.inputType(link.input) ?: GeoSocketType.Any).socket().name)
            }
        }
    }
}

/** What a right press on the canvas offers, or on the node [on]. */
private fun geoCanvasMenu(doc: Ditto3dDocument, at: Offset, on: Any?): List<MenuEntry> {
    val node = (on as? Int)?.let(doc.geoGraphState::nodeById) ?: return geoNodesMenu(doc, at)
    return listOf(
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete()), Icons.Trash, deletes = true) { doc.removeGeoNode(node.id) },
    )
}

/** The menu of Nodes mode. A node added from the canvas stands where the canvas was pressed, [at]. */
internal fun geoNodesMenu(doc: Ditto3dDocument, at: Offset? = null): List<MenuEntry> = listOf(
    MenuItem(Ditto3dStrings.geoAddNode(), Icons.Plus, submenu = { addNodeMenu(doc, at) }),
    MenuItem(Ditto3dStrings.geoPresets(), submenu = { presetMenu(doc) }),
    MenuItem(Ditto3dStrings.geoAutoLayout()) {
        doc.setGeoGraph(doc.geoGraphState.autoLayout())
        doc.nodePlace.goHome()
    },
    MenuLine,
    MenuItem(Ditto3dStrings.geoLive(), checked = doc.geoGraphState.autoEvaluate) { doc.setGeoLive(!doc.geoGraphState.autoEvaluate) },
    MenuItem(Ditto3dStrings.geoBakeNew()) { doc.evaluateGeoNodesGraph(spawnNew = true) },
)

private fun addNodeMenu(doc: Ditto3dDocument, at: Offset?): List<MenuEntry> = GeoNodeCategory.entries.map { category ->
    MenuItem(category.localizedLabel(), submenu = {
        GeoNodeKind.entries.filter { it.category == category }
            .map { kind -> nodeEntry(kind.localizedLabel(), category.work) { doc.addGeoNode(kind, at?.x, at?.y) } }
    })
}

private fun presetMenu(doc: Ditto3dDocument): List<MenuEntry> = listOf(
    "noise" to Ditto3dStrings.geoPresetNoise(),
    "helix" to Ditto3dStrings.geoPresetHelix(),
    "scatter" to Ditto3dStrings.geoPresetScatter(),
    "boolean" to Ditto3dStrings.geoPresetBoolean(),
    "dual" to Ditto3dStrings.geoPresetDual(),
).map { (preset, name) ->
    MenuItem(name) {
        doc.loadGeoNodesPreset(preset)
        doc.nodePlace.goHome()
    }
}

private fun GeoNodeCategory.localizedLabel(): String = when (this) {
    GeoNodeCategory.Primitives -> Ditto3dStrings.geoGroupPrimitives()
    GeoNodeCategory.Curves -> Ditto3dStrings.geoGroupCurves()
    GeoNodeCategory.MeshOps -> Ditto3dStrings.geoSockMesh()
    GeoNodeCategory.Combine -> Ditto3dStrings.geoGroupCombine()
}
