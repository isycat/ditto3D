package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** An input that a node offers on the canvas. */
data class MatGraphSocket(val slot: Int, val label: String)

/** A parameter of a node inside a nested graph that can be changed from outside. */
data class MatExposedParam(val nodeId: Int, val def: MatGraphParamDef, val label: String, val value: Float)

/** Saved settings of one kind of node, kept with the material. */
@Serializable
data class MatNodePreset(val name: String, val node: MatGraphNode)

/** Which input of the surrounding node a graph input stands for. */
internal val MatGraphNode.inputSlot: Int get() = paramValue(0, 0f).roundToInt().coerceIn(0, MAT_GRAPH_INPUT_SLOTS - 1)

val MatGraphNode.title: String get() = name.ifBlank { kind.label }

val MatGraphNode.sockets: List<MatGraphSocket>
    get() = if (kind == MatGraphNodeKind.NestedGraph) {
        graph?.nodes.orEmpty()
            .filter { it.kind == MatGraphNodeKind.GraphInput }
            .sortedBy { it.inputSlot }
            .distinctBy { it.inputSlot }
            .map { MatGraphSocket(it.inputSlot, it.name.ifBlank { "Input ${it.inputSlot + 1}" }) }
    } else {
        kind.inputs.mapIndexed(::MatGraphSocket)
    }

val MatGraphNode.exposedParams: List<MatExposedParam>
    get() = graph?.nodes.orEmpty().flatMap { inner ->
        inner.kind.params.filter { it.index in inner.exposed }.map { def ->
            val label = def.label.replaceFirstChar { it.lowercase() }
            MatExposedParam(inner.id, def, "${inner.title} $label", inner.paramValue(def.index, def.defaultVal))
        }
    }

/** The deepest nested graph that [path] still leads to, which shortens when a node on the way was removed. */
internal fun DittoMatGraphData.validPath(path: List<Int>): List<Int> {
    var graph = this
    return path.takeWhile { id ->
        val nested = graph.nodes.firstOrNull { it.id == id }?.graph
        if (nested != null) graph = nested
        nested != null
    }
}

internal fun DittoMatGraphData.graphAt(path: List<Int>): DittoMatGraphData =
    path.fold(this) { graph, id -> graph.nodes.first { it.id == id }.graph ?: graph }

internal fun DittoMatGraphData.withGraphAt(path: List<Int>, replacement: DittoMatGraphData): DittoMatGraphData {
    val id = path.firstOrNull() ?: return replacement
    return updateNode(id) { it.copy(graph = it.graph?.withGraphAt(path.drop(1), replacement)) }
}

/** Whether the result of [nodeId] depends on [sourceId], directly or through other nodes. */
internal fun DittoMatGraphData.dependsOn(nodeId: Int, sourceId: Int): Boolean {
    val byId = nodes.associateBy { it.id }
    val seen = HashSet<Int>()
    val open = ArrayDeque(listOf(nodeId))
    while (open.isNotEmpty()) {
        val id = open.removeLast()
        if (id == sourceId) return true
        if (seen.add(id)) byId[id]?.inputs?.let(open::addAll)
    }
    return false
}

/** What a new nested graph contains: its first input, connected to its first output. */
internal fun newNestedGraph(): DittoMatGraphData {
    val (graph, input) = DittoMatGraphData(outputX = NESTED_OUTPUT_X).addNode(MatGraphNodeKind.GraphInput, NESTED_INPUT_X, NESTED_Y)
    return graph.withOutput(0, input)
}

private const val NESTED_INPUT_X = 60f
private const val NESTED_OUTPUT_X = 420f
private const val NESTED_Y = 140f
