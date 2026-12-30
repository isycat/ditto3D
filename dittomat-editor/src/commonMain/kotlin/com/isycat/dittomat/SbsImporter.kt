package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_OUTPUT_SLOTS

private const val UNCONNECTED = -1
private const val POSITION_SCALE = 1.5f
private const val MARGIN = 40f
private const val PART_DISTANCE = 30f

/** Graphs in graphs multiply, so that a small file can describe more nodes than any computer can hold. */
private const val MAX_NODES = 5000
private const val MAX_NESTING = 16
private const val COLOR_VALUES = 4

/** What every graph can read in its calculations. They are about an image 1024 pixels wide. */
private val SYSTEM_VARIABLES = mapOf("\$size" to listOf(1024f, 1024f), "\$sizelog2" to listOf(10f, 10f))

/**
 * Turns the text of an `.sbs` file into a material that can be edited. Nodes that have no counterpart stay visible
 * under their name, and the notes list them.
 */
internal fun importSbs(text: String, name: String): MatImport {
    val source = readSbsPackage(text)
    val shown = source.graphs.values.flatMap { it.nodes }.mapNotNull { source.graphOf(it)?.path }.toSet()
    val roots = source.graphs.values.filter { it.path !in shown }.ifEmpty { source.graphs.values.toList() }
    val main = roots.maxWith(compareBy({ it.materialSlots }, { if (it.outputs.isEmpty()) 0 else 1 }))
    val importer = SbsImporter(source)
    val converted = importer.convert(main, SYSTEM_VARIABLES + main.defaults(), Place(main.images))
    val notes = importer.notes
    val connected = connectMaterial(converted.data, main.outputs, converted.sources, notes)
    val graph = importer.addOthers(connected, roots - main)
    val merged = notes.groupBy { Triple(it.issue, it.name, it.detail) }.values.map { same -> same.first().copy(count = same.size) }
    return MatImport(DittoMatData(name, emptyList(), useGraph = true, graph = graph), merged.sortedBy { it.issue })
}

/** Where a graph is: the nested graphs that lead to it, and their names in the file. */
private class Place(
    /** The images that the graph can be given. A nested graph has room for the first ones. */
    val images: List<SbsInput>,
    val path: List<Int> = emptyList(),
    val graphs: List<String> = emptyList(),
) {
    val isNested get() = path.isNotEmpty()

    /** [connected] are the inputs of the nested graph that are in use. */
    fun inside(node: Int, graph: SbsGraph, connected: Set<String>) =
        Place(graph.images.filter { it.identifier.lowercase() in connected }, path + node, graphs + graph.path)
}

private val SbsGraph.images get() = inputs.filter { it.default == null }

/** [sources] are the nodes behind the graph's outputs, by the uid of the output. */
private class ConvertedGraph(val data: DittoMatGraphData, val sources: Map<String, Int>)

private fun SbsGraph.defaults(): Map<String, List<Float>> =
    inputs.mapNotNull { input -> input.default?.value(SYSTEM_VARIABLES)?.let { input.identifier to it } }.toMap()

private class SbsImporter(private val source: SbsPackage) {
    val notes = ArrayList<MatImportNote>()
    private val usedOutputsByGraph = HashMap<String, Map<String, Set<String?>>>()
    private var nodeCount = 0

    private fun usedOutputs(graph: SbsGraph, nodeUid: String): Set<String?> {
        val byNode = usedOutputsByGraph.getOrPut(graph.path) {
            val map = HashMap<String, MutableSet<String?>>()
            for (node in graph.nodes) {
                for (link in node.links.values) {
                    map.getOrPut(link.node) { HashSet() }.add(link.output)
                }
            }
            map
        }
        return byNode[nodeUid].orEmpty()
    }

    fun convert(graph: SbsGraph, variables: Map<String, List<Float>>, place: Place): ConvertedGraph {
        val left = graph.nodes.minOfOrNull { it.position.x } ?: 0f
        val top = graph.nodes.minOfOrNull { it.position.y } ?: 0f
        val drafts = LinkedHashMap<String, Pair<SbsDraft, Int>>()
        var nextId = 1
        for (node in graph.nodes.filter { it.type != SbsNodeType.Output }) {
            val draft = SbsDraft(node, variables)
            fill(draft, graph, variables, place, nextId)
            drafts[node.uid] = draft to nextId
            nextId += draft.nodes.size
            nodeCount += draft.nodes.size
        }
        val links = SbsLinks(drafts)
        val nodes = drafts.values.flatMap { (draft, firstId) ->
            draft.nodes.mapIndexed { index, node ->
                links.connected(draft, firstId, index).copy(
                    id = firstId + index,
                    x = MARGIN + (draft.source.position.x - left) * POSITION_SCALE + index * PART_DISTANCE,
                    y = MARGIN + (draft.source.position.y - top) * POSITION_SCALE + index * PART_DISTANCE,
                    exposed = if (place.isNested) node.exposed else emptyList(),
                )
            }
        }
        val sources = graph.nodes.filter { it.type == SbsNodeType.Output }.associate { node ->
            node.reference to links.source(node.links.values.firstOrNull())
        }
        val data = DittoMatGraphData(
            nodes = nodes,
            outputX = (nodes.maxOfOrNull { it.x } ?: MARGIN) + OUTPUT_DISTANCE,
            outputY = nodes.minOfOrNull { it.y } ?: MARGIN,
            nextId = nextId,
        )
        return ConvertedGraph(data, sources)
    }

    private fun fill(draft: SbsDraft, graph: SbsGraph, variables: Map<String, List<Float>>, place: Place, firstId: Int) {
        val node = draft.source
        val nested = if (node.type == SbsNodeType.Instance) source.graphOf(node) else null
        val conversion = when (node.type) {
            SbsNodeType.Filter -> SBS_FILTERS[node.reference]
            SbsNodeType.Instance -> if (source.fileOf(node) == SbsPackage.OWN_FILE) null else SBS_LIBRARY[node.name]
            else -> null
        }
        when {
            nodeCount > MAX_NODES -> addPlaceholder(draft, node.label, place, firstId)
            node.type == SbsNodeType.Input -> addGraphInput(draft, graph, variables, place, firstId)
            nested != null && nested.path !in place.graphs && place.path.size < MAX_NESTING ->
                addNested(draft, graph, nested, place, firstId)
            conversion != null -> {
                draft.conversion()
                noteDifferences(draft, place, firstId)
            }
            else -> addPlaceholder(draft, node.label, place, firstId)
        }
    }

    private fun addGraphInput(draft: SbsDraft, graph: SbsGraph, variables: Map<String, List<Float>>, place: Place, firstId: Int) {
        val input = graph.inputs.firstOrNull { it.uid == draft.source.reference }
        val label = input?.label.orEmpty()
        val slot = place.images.indexOf(input)
        val value = input?.let { variables[it.identifier] }
        when {
            value != null -> {
                val color = if (value.size > 2) value.take(COLOR_VALUES) else List(3) { value.first() }
                draft.add(MatGraphNodeKind.UniformColor, color.map { it.coerceIn(0f, 1f) }, label)
            }
            !place.isNested -> addPlaceholder(draft, label, place, firstId)
            slot in 0 until MAT_GRAPH_INPUT_SLOTS -> draft.add(MatGraphNodeKind.GraphInput, slot.toFloat(), name = label)
            else -> {
                // Black, like an image that is not connected.
                draft.add(MatGraphNodeKind.UniformColor, 0f, 0f, 0f, name = label)
                if (slot >= 0) notes += MatImportNote(MatImportIssue.TooMany, label, "", place.path, firstId)
            }
        }
    }

    /** Keeps the place of a node that has no counterpart, so that it is easy to find and to replace. */
    private fun addPlaceholder(draft: SbsDraft, name: String, place: Place, firstId: Int) {
        val main = listOf("input1", "input", "source", "destination").firstOrNull { it in draft.source.links }
            ?: draft.source.links.keys.firstOrNull()
        if (main == null) {
            draft.add(MatGraphNodeKind.UniformColor, name = name)
        } else {
            draft.add(MatGraphNodeKind.Blend, 0f, 0f, name = name)
            draft.input(main)
        }
        val issue = if (main == null) MatImportIssue.Replaced else MatImportIssue.Skipped
        notes += MatImportNote(issue, name, "", place.path, firstId)
    }

    private fun addNested(draft: SbsDraft, graph: SbsGraph, nested: SbsGraph, place: Place, firstId: Int) {
        val overrides = draft.source.parameters.keys.mapNotNull { key -> draft.numbers(key)?.let { key to it } }.toMap()
        val variables = SYSTEM_VARIABLES + nested.defaults().mapValues { (name, value) -> overrides[name.lowercase()] ?: value }
        val inside = place.inside(firstId, nested, draft.source.links.keys)
        val inner = convert(nested, variables, inside)
        val used = usedOutputs(graph, draft.source.uid)
        val slots = nestedSlots(nested)
        val data = slots.entries.fold(inner.data) { data, (output, slot) ->
            data.withOutput(slot, inner.sources[output.uid] ?: UNCONNECTED)
        }
        for (name in draft.source.outputs.filterKeys { it in used }.values.toSet().ifEmpty { setOf("") }) {
            val output = nested.outputs.firstOrNull { it.identifier == name }
            val slot = slots[output]
            if (output != null && slot == null) notes += MatImportNote(MatImportIssue.TooMany, name, "", place.path, firstId)
            draft.outputs[name.lowercase()] = draft.add(MatGraphNodeKind.NestedGraph, (slot ?: 0).toFloat(), name = nested.name)
            draft.edit { it.copy(graph = data) }
            inside.images.take(MAT_GRAPH_INPUT_SLOTS).forEachIndexed { index, input ->
                draft.input(input.identifier.lowercase(), index)
            }
        }
        if (draft.uncalculated.isNotEmpty()) noteDifferences(draft, place, firstId)
    }

    private fun nestedSlots(nested: SbsGraph): Map<SbsOutput, Int> {
        val slots = LinkedHashMap<SbsOutput, Int>()
        for (output in nested.outputs) output.materialSlot?.takeIf { it !in slots.values }?.let { slots[output] = it }
        val free = (0 until MAT_GRAPH_OUTPUT_SLOTS).filter { it !in slots.values }
        nested.outputs.filter { it !in slots }.zip(free).forEach { (output, slot) -> slots[output] = slot }
        return slots
    }

    private fun noteDifferences(draft: SbsDraft, place: Place, firstId: Int) {
        val node = draft.source
        val nodeId = firstId.takeIf { draft.nodes.isNotEmpty() }
        val isPartial = node.links.keys.any { it !in draft.sockets } && draft.sockets.size != 1 && draft.passes == null
        if (draft.similar || isPartial) {
            val kind = draft.nodes.getOrNull(draft.result)?.kind?.label.orEmpty()
            notes += MatImportNote(MatImportIssue.Similar, node.name, kind, place.path, nodeId)
        }
        if (draft.uncalculated.isNotEmpty()) {
            val parameters = draft.uncalculated.joinToString()
            notes += MatImportNote(MatImportIssue.Uncalculated, node.name, parameters, place.path, nodeId)
        }
    }

    /** The graphs that the main one does not use, as nodes below it that are not connected to anything. */
    fun addOthers(main: DittoMatGraphData, others: List<SbsGraph>): DittoMatGraphData {
        val below = (main.nodes.maxOfOrNull { it.y } ?: MARGIN) + OUTPUT_DISTANCE
        return others.filter { it.nodes.isNotEmpty() }.foldIndexed(main) { index, data, graph ->
            if (nodeCount > MAX_NODES) return@foldIndexed data
            val inner = convert(graph, SYSTEM_VARIABLES + graph.defaults(), Place(graph.images, listOf(data.nextId), listOf(graph.path)))
            val slots = nestedSlots(graph)
            val content = slots.entries.fold(inner.data) { nested, (output, slot) ->
                nested.withOutput(slot, inner.sources[output.uid] ?: UNCONNECTED)
            }
            val (added, id) = data.addNode(MatGraphNodeKind.NestedGraph, MARGIN + index * OUTPUT_DISTANCE, below)
            added.updateNode(id) { it.copy(name = graph.name, graph = content) }
        }
    }
}

/** Finds the nodes that the links of a Substance graph lead to. The drafts come with the id of their first node. */
private class SbsLinks(private val drafts: Map<String, Pair<SbsDraft, Int>>) {
    fun source(link: SbsLink?, seen: Set<String> = emptySet()): Int {
        val (draft, firstId) = drafts[link?.node] ?: return UNCONNECTED
        val passes = draft.passes
        if (passes != null) {
            val uid = draft.source.uid
            val next = draft.source.links[passes] ?: draft.source.links.values.singleOrNull()
            return if (uid in seen) UNCONNECTED else source(next, seen + uid)
        }
        val output = draft.source.outputs[link?.output]?.lowercase()
        return firstId + (draft.outputs[output] ?: draft.result)
    }

    /** The node [index] of [draft] with its inputs connected. */
    fun connected(draft: SbsDraft, firstId: Int, index: Int): MatGraphNode {
        val node = draft.nodes[index]
        var connected = node.copy(inputs = node.inputs.map { if (it >= 0) firstId + it else UNCONNECTED })
        val links = draft.source.links
        for ((name, sockets) in draft.sockets) {
            // The names of library inputs differ between versions, but a single one is always the same.
            val link = links[name] ?: links.values.singleOrNull()?.takeIf { draft.sockets.size == 1 }
            for (socket in sockets.filter { it.node == index }) connected = connected.withInput(socket.slot, source(link))
        }
        return connected
    }
}
