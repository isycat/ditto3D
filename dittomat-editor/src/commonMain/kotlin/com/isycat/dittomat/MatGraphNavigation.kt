package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS

internal fun DittoMatDocument.rootGraph(): DittoMatGraphData = data.graph ?: DittoMatGraphPresets.build(MatGraphPreset.Cobblestone)

/** The nested graphs on the way to the one on the canvas. */
internal fun DittoMatDocument.openGraphs(): List<MatGraphNode> {
    var graph = rootGraph()
    return graph.validPath(graphPath).map { id ->
        graph.nodes.first { it.id == id }.also { graph = it.graph ?: graph }
    }
}

internal fun DittoMatDocument.activeGraph(): DittoMatGraphData {
    val root = rootGraph()
    return root.graphAt(root.validPath(graphPath))
}

/** Replaces the graph on the canvas, wherever it is nested. */
internal fun DittoMatDocument.editGraph(label: String, updated: DittoMatGraphData, mergeKey: String? = null) {
    val root = rootGraph()
    val next = root.withGraphAt(root.validPath(graphPath), updated)
    applyDataEdit(label, data.copy(useGraph = true, graph = next), selectedLayerId, mergeKey)
}

internal fun DittoMatDocument.editNode(label: String, id: Int, mergeKey: String? = null, transform: (MatGraphNode) -> MatGraphNode) =
    editGraph(label, activeGraph().updateNode(id, transform), mergeKey?.let { "$it-$graphPath-$id" })

internal fun DittoMatDocument.openNestedGraph(nodeId: Int) {
    graphPath = openGraphs().map { it.id } + nodeId
    graphPlace.goHome()
    selectedGraphNodeId = null
}

/** Opens the nested graphs in [path] and selects the node [id] there. */
internal fun DittoMatDocument.showGraphNode(path: List<Int>, id: Int) {
    if (graphPath != path) graphPlace.goHome()
    graphPath = path
    selectedGraphNodeId = id
}

/** Goes back out, to the graph that [depth] nested graphs lead to. */
internal fun DittoMatDocument.leaveNestedGraphs(depth: Int) {
    val open = openGraphs().map { it.id }
    if (depth >= open.size) return
    selectedGraphNodeId = open[depth]
    graphPath = open.take(depth)
    graphPlace.goHome()
}

internal fun DittoMatDocument.canAddGraphInput(): Boolean = openGraphs().isNotEmpty() && activeGraph().freeInputSlot() != null

internal fun DittoMatGraphData.freeInputSlot(): Int? {
    val used = nodes.filter { it.kind == MatGraphNodeKind.GraphInput }.map { it.inputSlot }
    return (0 until MAT_GRAPH_INPUT_SLOTS).firstOrNull { it !in used }
}
