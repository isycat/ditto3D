package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_OUTPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_PARAM_SLOTS
import com.isycat.ditto3d.kernel.MatGraphNodeSpec
import kotlin.math.roundToInt

private const val UNCONNECTED = -1

/**
 * Turns a graph into the kernel's flat node list. Nested graphs are expanded in place, formulas become
 * programs, and nodes that no output needs are left out.
 */
internal class MatGraphCompiler {
    val nodes = ArrayList<MatGraphNodeSpec>()
    private val code = ArrayList<Float>()
    val programs: FloatArray get() = code.toFloatArray()

    fun outputs(graph: DittoMatGraphData): IntArray {
        val scope = Scope(graph) { UNCONNECTED }
        return IntArray(MAT_GRAPH_OUTPUT_SLOTS) { slot -> resolve(scope, graph.outputs.getOrElse(slot) { UNCONNECTED }) }
    }

    /** One graph while it is expanded. [input] finds what is connected to an input of the node that holds it. */
    private class Scope(graph: DittoMatGraphData, val input: (Int) -> Int) {
        val byId = graph.nodes.associateBy { it.id }
        val resolved = HashMap<Int, Int>()
    }

    private fun resolve(scope: Scope, id: Int): Int {
        val node = scope.byId[id] ?: return UNCONNECTED
        scope.resolved[id]?.let { return it }
        // Until the node has its index, a connection back to it counts as unconnected.
        scope.resolved[id] = UNCONNECTED
        val index = expand(scope, node)
        scope.resolved[id] = index
        return index
    }

    private fun expand(scope: Scope, node: MatGraphNode): Int {
        fun source(slot: Int) = resolve(scope, node.inputs.getOrElse(slot) { UNCONNECTED })
        return when (node.kind) {
            MatGraphNodeKind.GraphInput -> scope.input(node.inputSlot)
            MatGraphNodeKind.NestedGraph -> {
                val nested = node.graph ?: return UNCONNECTED
                val output = node.paramValue(0, 0f).roundToInt()
                resolve(Scope(nested, ::source), nested.outputs.getOrElse(output) { UNCONNECTED })
            }
            else -> {
                val inputs = IntArray(MAT_GRAPH_INPUT_SLOTS, ::source)
                nodes += MatGraphNodeSpec(node.kind.code, inputs, kernelParams(node))
                nodes.lastIndex
            }
        }
    }

    private fun kernelParams(node: MatGraphNode): FloatArray {
        val params = FloatArray(MAT_GRAPH_PARAM_SLOTS) { node.params.getOrElse(it) { 0f } }
        if (node.kind != MatGraphNodeKind.Function) return params
        val program = (node.compileFormula() as? MatFormulaResult.Program)?.code ?: FloatArray(0)
        val start = code.size
        program.forEach(code::add)
        return FloatArray(MAT_GRAPH_PARAM_SLOTS).also {
            it[0] = start.toFloat()
            it[1] = program.size.toFloat()
        }
    }
}

internal fun MatGraphNode.compileFormula(): MatFormulaResult =
    compileMatFormula(formula, params.drop(FORMULA_VALUE_START).take(FORMULA_VALUE_COUNT))
