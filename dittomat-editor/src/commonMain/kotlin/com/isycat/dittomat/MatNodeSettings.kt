package com.isycat.dittomat

internal fun DittoMatDocument.updateGraphParam(nodeId: Int, paramIndex: Int, value: Float) =
    editNode("Edit node parameter", nodeId, "param-$paramIndex") { it.withParam(paramIndex, value) }

/** Changes a parameter of a node inside a nested graph, from outside. */
internal fun DittoMatDocument.updateExposedParam(nestedId: Int, param: MatExposedParam, value: Float) =
    editNode("Edit node parameter", nestedId, "exposed-${param.nodeId}-${param.def.index}") { nested ->
        nested.copy(graph = nested.graph?.updateNode(param.nodeId) { it.withParam(param.def.index, value) })
    }

internal fun DittoMatDocument.setParamExposed(nodeId: Int, paramIndex: Int, exposed: Boolean) =
    editNode(if (exposed) "Expose parameter" else "Hide parameter", nodeId) {
        it.copy(exposed = if (exposed) (it.exposed + paramIndex).distinct() else it.exposed - paramIndex)
    }

internal fun DittoMatDocument.setFormula(nodeId: Int, formula: String) = editNode("Edit formula", nodeId) {
    it.copy(formula = formula.trim())
}

internal fun DittoMatDocument.saveNodePreset(node: MatGraphNode, name: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    val kept = data.nodePresets.filterNot { it.node.kind == node.kind && it.name == trimmed }
    val preset = MatNodePreset(trimmed, node.copy(inputs = emptyList(), exposed = emptyList()))
    applyDataEdit("Save parameter preset", data.copy(nodePresets = kept + preset), selectedLayerId)
}

internal fun DittoMatDocument.deleteNodePreset(preset: MatNodePreset) =
    applyDataEdit("Delete parameter preset", data.copy(nodePresets = data.nodePresets - preset), selectedLayerId)

/** Takes over the settings of [preset] and leaves the node's place, name and connections alone. */
internal fun DittoMatDocument.applyNodePreset(nodeId: Int, preset: MatNodePreset) = editNode("Apply ${preset.name}", nodeId) {
    it.copy(params = preset.node.params, formula = preset.node.formula, graph = preset.node.graph)
}
