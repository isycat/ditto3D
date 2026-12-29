package com.isycat.dittomat

/** The graphs of an `.sbs` file, by the path that other graphs use for them. */
internal class SbsPackage(val graphs: Map<String, SbsGraph>, private val dependencies: Map<String, String>) {
    /** The graph of this file that [node] shows, or null if it belongs to another file. */
    fun graphOf(node: SbsNode): SbsGraph? = if (fileOf(node) == OWN_FILE) graphs[node.graphPath] else null

    /** The file that holds what [node] shows. */
    fun fileOf(node: SbsNode): String = dependencies[node.reference.substringAfter(DEPENDENCY, "")] ?: OWN_FILE

    companion object {
        const val OWN_FILE = "?himself"
    }
}

internal class SbsGraph(val path: String, val inputs: List<SbsInput>, val outputs: List<SbsOutput>, val nodes: List<SbsNode>) {
    val name get() = path.substringAfterLast('/')
}

/** Without a [default], it is an image. */
internal class SbsInput(val uid: String, val identifier: String, val label: String, val default: SbsParameter?)

internal class SbsOutput(val uid: String, val identifier: String, val usages: List<String>)

internal class SbsLink(val node: String, val output: String?)

internal enum class SbsNodeType { Filter, Instance, Input, Output }

internal class SbsPosition(val x: Float, val y: Float)

internal class SbsNodeSettings(
    val isGray: Boolean,
    /** Names in lower case, because Substance is not consistent. */
    val parameters: Map<String, SbsParameter>,
    /** The names of an instance's outputs by their uid. */
    val outputs: Map<String, String>,
    /** Lists such as the keys of a curve. */
    val lists: Map<String, List<Map<String, SbsParameter>>>,
)

internal class SbsNode(
    val uid: String,
    val type: SbsNodeType,
    /** The filter's name, the path of the graph that an instance shows, or the uid of the graph's input or output. */
    val reference: String,
    val position: SbsPosition,
    val links: Map<String, SbsLink>,
    private val settings: SbsNodeSettings,
) {
    val isGray get() = settings.isGray
    val parameters get() = settings.parameters
    val outputs get() = settings.outputs
    val lists get() = settings.lists
    val graphPath get() = reference.substringBefore('?').removePrefix("pkg:///")
    val name get() = graphPath.substringAfterLast('/')

    /** Tells apart nodes that show different files. */
    val label: String get() {
        val resource = parameters["bitmapresourcepath"]?.text?.substringBefore('?')?.substringAfterLast('/')
        return if (resource.isNullOrEmpty()) name else "$name $resource"
    }
}

private const val DEPENDENCY = "?dependency="
private val IMAGE_TYPES = setOf("1", "2", "3")
private const val GRAY_TYPE = "2"

internal fun readSbsPackage(text: String): SbsPackage {
    val root = readSbsXml(text)
    val graphs = LinkedHashMap<String, SbsGraph>()
    root["content"]?.let { readGraphs(it, "", graphs) }
    if (graphs.isEmpty()) throw InvalidSbsFile()
    val dependencies = root.all("dependencies", "dependency").associate {
        it.valueOf("uid").orEmpty() to it.valueOf("filename").orEmpty()
    }
    return SbsPackage(graphs, dependencies)
}

private fun readGraphs(content: SbsElement, prefix: String, graphs: MutableMap<String, SbsGraph>) {
    for (item in content.children) {
        val path = prefix + item.valueOf("identifier").orEmpty()
        when (item.name) {
            "graph" -> graphs[path] = readGraph(item, path)
            "group" -> item["content"]?.let { readGraphs(it, "$path/", graphs) }
        }
    }
}

private fun readGraph(graph: SbsElement, path: String) = SbsGraph(
    path = path,
    inputs = graph.all("paraminputs", "paraminput").map { input ->
        val identifier = input.valueOf("identifier").orEmpty()
        val isImage = input.valueOf("type") in IMAGE_TYPES
        SbsInput(
            uid = input.valueOf("uid").orEmpty(),
            identifier = identifier,
            label = input["attributes"]?.valueOf("label") ?: identifier,
            default = if (isImage) null else readSbsParameter(input["defaultValue"]),
        )
    },
    outputs = graph.all("graphOutputs", "graphoutput").map { output ->
        SbsOutput(
            uid = output.valueOf("uid").orEmpty(),
            identifier = output.valueOf("identifier").orEmpty(),
            usages = output.all("usages", "usage").mapNotNull { it.valueOf("name") },
        )
    },
    nodes = graph.all("compNodes", "compNode").mapNotNull(::readNode),
)

private fun readNode(node: SbsElement): SbsNode? {
    val implementation = node["compImplementation"]?.children?.firstOrNull() ?: return null
    val (type, reference) = when (implementation.name) {
        "compFilter" -> SbsNodeType.Filter to implementation.valueOf("filter")
        "compInstance" -> SbsNodeType.Instance to implementation.valueOf("path")
        "compInputBridge" -> SbsNodeType.Input to implementation.valueOf("entry")
        "compOutputBridge" -> SbsNodeType.Output to implementation.valueOf("output")
        else -> return null
    }
    val position = node["GUILayout"]?.valueOf("gpos").orEmpty().split(' ').mapNotNull { it.toFloatOrNull() }
    return SbsNode(
        uid = node.valueOf("uid").orEmpty(),
        type = type,
        reference = reference.orEmpty(),
        position = SbsPosition(position.getOrElse(0) { 0f }, position.getOrElse(1) { 0f }),
        links = node.all("connections", "connection").associate {
            it.valueOf("identifier").orEmpty().lowercase() to SbsLink(it.valueOf("connRef").orEmpty(), it.valueOf("connRefOutput"))
        },
        settings = readSettings(node, implementation),
    )
}

private fun readSettings(node: SbsElement, implementation: SbsElement) = SbsNodeSettings(
    isGray = node.all("compOutputs", "compOutput").firstOrNull()?.valueOf("comptype") == GRAY_TYPE,
    parameters = readParameters(implementation),
    outputs = implementation.all("outputBridgings", "outputBridging").associate {
        it.valueOf("uid").orEmpty() to it.valueOf("identifier").orEmpty()
    },
    lists = implementation.all("paramsArrays", "paramsArray").associate { list ->
        list.valueOf("name").orEmpty() to list.all("paramsArrayCells", "paramsArrayCell").map(::readParameters)
    },
)

private fun readParameters(owner: SbsElement): Map<String, SbsParameter> = owner.all("parameters", "parameter").mapNotNull { parameter ->
    readSbsParameter(parameter["paramValue"])?.let { parameter.valueOf("name").orEmpty().lowercase() to it }
}.toMap()
