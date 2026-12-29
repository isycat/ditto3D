package com.isycat.dittomat

internal class SbsSocket(val node: Int, val slot: Int)

/**
 * The nodes that take the place of one Substance node, while they are put together.
 * They refer to each other by their position in [nodes].
 */
internal class SbsDraft(val source: SbsNode, private val variables: Map<String, List<Float>>) {
    val nodes = ArrayList<MatGraphNode>()

    /** What each input of the Substance node connects to. */
    val sockets = LinkedHashMap<String, MutableList<SbsSocket>>()

    /** The nodes behind the outputs of an instance that has several. All others end at [result]. */
    val outputs = HashMap<String, Int>()

    /** The input that comes out unchanged, for nodes that only pass something on. */
    var passes: String? = null
    var result = 0
        private set

    /** The node does the same job, but its result does not look exactly the same. */
    var similar = false

    /** Parameters whose calculation is not possible here, so that they have their usual value instead. */
    val uncalculated = LinkedHashSet<String>()

    fun add(kind: MatGraphNodeKind, vararg params: Float, name: String = ""): Int = add(kind, params.asList(), name)

    fun add(kind: MatGraphNodeKind, params: List<Float>, name: String = ""): Int {
        val node = MatGraphNode.defaultFor(nodes.size, kind, 0f, 0f).copy(name = name)
        nodes += params.foldIndexed(node) { index, target, value -> target.withParam(index, value) }
        result = nodes.lastIndex
        return result
    }

    /** Connects the input [name] of the Substance node. */
    fun input(name: String, slot: Int = 0, node: Int = result) {
        sockets.getOrPut(name) { ArrayList() } += SbsSocket(node, slot)
    }

    fun connect(from: Int, node: Int, slot: Int) {
        nodes[node] = nodes[node].withInput(slot, from)
    }

    fun edit(node: Int = result, change: (MatGraphNode) -> MatGraphNode) {
        nodes[node] = change(nodes[node])
    }

    fun numbers(name: String): List<Float>? {
        val parameter = source.parameters[name] ?: return null
        return parameter.value(variables).also { if (it == null) uncalculated += name }
    }

    fun number(name: String, usual: Float): Float = numbers(name)?.firstOrNull() ?: usual

    /**
     * Gives the last node the value of [name] as its parameter [index]. If the graph around the node decides that
     * value, the parameter can be changed from outside here too.
     */
    fun param(index: Int, name: String, usual: Float) = edit { node ->
        val def = node.kind.params.first { it.index == index }
        val value = number(name, usual)
        if (value !in def.min..def.max) similar = true
        val changed = node.withParam(index, value.coerceIn(def.min, def.max))
        if (source.parameters[name]?.variable != null) changed.copy(exposed = changed.exposed + index) else changed
    }
}
