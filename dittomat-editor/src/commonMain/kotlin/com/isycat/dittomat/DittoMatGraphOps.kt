package com.isycat.dittomat

import androidx.compose.ui.geometry.Offset

/** Stands for the card that takes the result, among the ids of nodes. */
internal const val MAT_GRAPH_OUTPUT = -1

/** The input [slot] of the node [node], or of the result where that is [MAT_GRAPH_OUTPUT]. */
internal data class MatGraphInput(val node: Int, val slot: Int)

/** What the node [source] makes goes into [input]. */
internal data class MatGraphLink(val source: Int, val input: MatGraphInput)

private const val NEW_NODE_BASE_X = 140f
private const val NEW_NODE_BASE_Y = 90f
private const val NEW_NODE_STEP_X = 36f
private const val NEW_NODE_STEP_Y = 28f
private const val NEW_NODE_WRAP = 6

internal fun DittoMatDocument.setUseGraph(enabled: Boolean) {
    val ensuredGraph = rootGraph()
    val next = data.copy(useGraph = enabled, graph = ensuredGraph)
    if (enabled && selectedGraphNodeId == null) {
        selectedGraphNodeId = activeGraph().nodes.firstOrNull()?.id
    }
    applyDataEdit(if (enabled) "Switch to node graph" else "Switch to layer stack", next, selectedLayerId)
}

internal fun DittoMatDocument.loadGraphPreset(preset: MatGraphPreset) {
    val graph = DittoMatGraphPresets.build(preset)
    graphPath = emptyList()
    graphPlace.goHome()
    selectedGraphNodeId = graph.nodes.firstOrNull()?.id
    applyDataEdit("Load ${preset.label}", data.copy(useGraph = true, graph = graph), selectedLayerId)
}

/** Adds a node [at] a place of the graph, except for an input that the graph has no room for. */
internal fun DittoMatDocument.addGraphNode(kind: MatGraphNodeKind, at: Offset? = null) {
    val current = activeGraph()
    val idx = current.nodes.size
    val x = at?.x ?: (NEW_NODE_BASE_X + (idx % NEW_NODE_WRAP) * NEW_NODE_STEP_X)
    val y = at?.y ?: (NEW_NODE_BASE_Y + (idx / NEW_NODE_WRAP) * NEW_NODE_STEP_Y)
    val (added, id) = current.addNode(kind, x, y)
    val updated = if (kind == MatGraphNodeKind.GraphInput) {
        val slot = current.freeInputSlot() ?: return
        added.updateNode(id) { it.withParam(0, slot.toFloat()) }
    } else {
        added
    }
    selectedGraphNodeId = id
    editGraph("Add ${kind.label}", updated)
}

/** Moves the nodes [ids], and the card of the result where [MAT_GRAPH_OUTPUT] is among them. */
internal fun DittoMatDocument.moveGraphNodes(ids: Set<Int>, byX: Float, byY: Float) {
    val graph = activeGraph()
    val movesOutput = MAT_GRAPH_OUTPUT in ids
    editGraph(
        if (ids.size == 1 && movesOutput) "Move output" else "Move node",
        graph.copy(
            nodes = graph.nodes.map { if (it.id in ids) it.copy(x = it.x + byX, y = it.y + byY) else it },
            outputX = if (movesOutput) graph.outputX + byX else graph.outputX,
            outputY = if (movesOutput) graph.outputY + byY else graph.outputY,
        ),
    )
}

/** Whether what goes into [link] already depends on what comes out of it, since that has no result. */
internal fun DittoMatGraphData.makesLoop(link: MatGraphLink): Boolean =
    link.input.node != MAT_GRAPH_OUTPUT && dependsOn(link.source, link.input.node)

private fun DittoMatGraphData.wired(input: MatGraphInput, source: Int): DittoMatGraphData =
    if (input.node == MAT_GRAPH_OUTPUT) withOutput(input.slot, source) else updateNode(input.node) { it.withInput(input.slot, source) }

/** Takes the wires off [cut], then makes [link], as one undo step. A link that makes a loop is left out. */
internal fun DittoMatDocument.rewireGraph(cut: List<MatGraphInput>, link: MatGraphLink?) {
    val graph = activeGraph()
    val bare = cut.fold(graph) { next, input -> next.wired(input, -1) }
    val next = if (link == null || bare.makesLoop(link)) bare else bare.wired(link.input, link.source)
    if (next != graph) editGraph(if (link == null) "Disconnect node input" else "Connect node input", next)
}

/** Connects two nodes, or takes the wire off the input where [sourceNodeId] is negative. */
internal fun DittoMatDocument.connectGraphInput(targetNodeId: Int, slot: Int, sourceNodeId: Int) {
    val input = MatGraphInput(targetNodeId, slot)
    if (sourceNodeId < 0) rewireGraph(listOf(input), null) else rewireGraph(emptyList(), MatGraphLink(sourceNodeId, input))
}

internal fun DittoMatDocument.renameGraphNode(nodeId: Int, name: String) = editNode("Rename node", nodeId) { it.copy(name = name.trim()) }

internal fun DittoMatDocument.removeGraphNode(nodeId: Int) {
    val updated = activeGraph().removeNode(nodeId)
    if (selectedGraphNodeId == nodeId) {
        selectedGraphNodeId = updated.nodes.firstOrNull()?.id
    }
    editGraph("Delete node", updated)
}
