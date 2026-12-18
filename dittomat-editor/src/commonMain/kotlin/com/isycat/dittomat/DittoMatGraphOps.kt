package com.isycat.dittomat

private const val NEW_NODE_BASE_X = 140f
private const val NEW_NODE_BASE_Y = 90f
private const val NEW_NODE_STEP_X = 36f
private const val NEW_NODE_STEP_Y = 28f
private const val NEW_NODE_WRAP = 6

internal fun DittoMatDocument.activeGraph(): DittoMatGraphData = data.graph ?: DittoMatGraphPresets.build(MatGraphPreset.Cobblestone)

internal fun DittoMatDocument.setUseGraph(enabled: Boolean) {
    val ensuredGraph = data.graph ?: DittoMatGraphPresets.build(MatGraphPreset.Cobblestone)
    val next = data.copy(useGraph = enabled, graph = ensuredGraph)
    if (enabled && selectedGraphNodeId == null) {
        selectedGraphNodeId = ensuredGraph.nodes.firstOrNull()?.id
    }
    applyDataEdit(if (enabled) "Switch to Node Graph" else "Switch to Layer Stack", next, selectedLayerId)
}

internal fun DittoMatDocument.loadGraphPreset(preset: MatGraphPreset) {
    val graph = DittoMatGraphPresets.build(preset)
    selectedGraphNodeId = graph.nodes.firstOrNull()?.id
    applyDataEdit("Load ${preset.label}", data.copy(useGraph = true, graph = graph), selectedLayerId)
}

internal fun DittoMatDocument.addGraphNode(kind: MatGraphNodeKind) {
    val current = activeGraph()
    val idx = current.nodes.size
    val x = NEW_NODE_BASE_X + (idx % NEW_NODE_WRAP) * NEW_NODE_STEP_X
    val y = NEW_NODE_BASE_Y + (idx / NEW_NODE_WRAP) * NEW_NODE_STEP_Y
    val (updated, id) = current.addNode(kind, x, y)
    selectedGraphNodeId = id
    applyDataEdit("Add ${kind.label}", data.copy(useGraph = true, graph = updated), selectedLayerId)
}

internal fun DittoMatDocument.moveGraphNode(id: Int, x: Float, y: Float) {
    val current = data.graph ?: return
    data = data.copy(graph = current.updateNode(id) { it.copy(x = x, y = y) })
}

internal fun DittoMatDocument.moveGraphOutput(x: Float, y: Float) {
    val current = data.graph ?: return
    data = data.copy(graph = current.copy(outputX = x, outputY = y))
}

internal fun DittoMatDocument.connectGraphInput(targetNodeId: Int, slot: Int, sourceNodeId: Int) {
    if (targetNodeId == sourceNodeId) return
    val current = activeGraph()
    val updated = current.updateNode(targetNodeId) { it.withInput(slot, sourceNodeId) }
    applyDataEdit("Connect Node Input", data.copy(useGraph = true, graph = updated), selectedLayerId)
}

internal fun DittoMatDocument.connectGraphOutput(outputSlot: Int, sourceNodeId: Int) {
    val current = activeGraph()
    val updated = current.withOutput(outputSlot, sourceNodeId)
    applyDataEdit("Connect Material Output", data.copy(useGraph = true, graph = updated), selectedLayerId)
}

internal fun DittoMatDocument.updateGraphParam(nodeId: Int, paramIndex: Int, value: Float) {
    val current = data.graph ?: return
    val updated = current.updateNode(nodeId) { it.withParam(paramIndex, value) }
    applyDataEdit("Edit Node Parameter", data.copy(graph = updated), selectedLayerId)
}

internal fun DittoMatDocument.removeGraphNode(nodeId: Int) {
    val current = data.graph ?: return
    val updated = current.removeNode(nodeId)
    if (selectedGraphNodeId == nodeId) {
        selectedGraphNodeId = updated.nodes.firstOrNull()?.id
    }
    applyDataEdit("Delete Node", data.copy(graph = updated), selectedLayerId)
}
