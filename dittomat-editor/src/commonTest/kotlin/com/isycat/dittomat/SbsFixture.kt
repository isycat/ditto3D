package com.isycat.dittomat

/** Writes small `.sbs` files. Everything in them was made for these tests. */
internal class SbsFixture {
    private val graphs = StringBuilder()
    private val dependencies = StringBuilder("""<dependency><filename v="?himself"/><uid v="1"/></dependency>""")

    fun library(uid: Int, file: String) = apply {
        dependencies.append("""<dependency><filename v="sbs://$file"/><uid v="$uid"/></dependency>""")
    }

    fun graph(name: String, build: Graph.() -> Unit) = apply { graphs.append(Graph(name).apply(build).text()) }

    fun text() = """<?xml version="1.0" encoding="UTF-8"?><package><formatVersion v="1.1.0.202001"/>""" +
        "<dependencies>$dependencies</dependencies><content>$graphs</content></package>"

    class Graph(private val name: String) {
        private val inputs = StringBuilder()
        private val outputs = StringBuilder()
        private val nodes = StringBuilder()
        private var uid = 0

        fun image(id: Int, name: String) {
            inputs.append("""<paraminput><identifier v="$name"/><uid v="$id"/><type v="2"/></paraminput>""")
            node("<compInputBridge><entry v=\"$id\"/></compInputBridge>")
        }

        fun value(name: String, value: Float) {
            inputs.append("""<paraminput><identifier v="$name"/><uid v="v$name"/><type v="256"/>""")
            inputs.append("""<defaultValue><constantValueFloat1 v="$value"/></defaultValue></paraminput>""")
        }

        /** Returns the uid of the node, which is also the uid of its output. Links are pairs of an input and a node. */
        fun filter(filter: String, vararg links: Pair<String, Int>, gray: Boolean = true, extra: String = "", parameters: String = "") =
            node("<compFilter><filter v=\"$filter\"/><parameters>$parameters</parameters>$extra</compFilter>", links.toList(), gray)

        fun instance(path: String, dependency: Int, vararg links: Pair<String, Int>, parameters: String = ""): Int = node(
            "<compInstance><path v=\"pkg:///$path?dependency=$dependency\"/><parameters>$parameters</parameters>" +
                "<outputBridgings><outputBridging><uid v=\"${uid + 1}\"/><identifier v=\"output\"/></outputBridging></outputBridgings>" +
                "</compInstance>",
            links.toList(),
        )

        fun output(name: String, usage: String?, source: Int) {
            val usages = usage?.let { "<usages><usage><components v=\"RGBA\"/><name v=\"$it\"/></usage></usages>" }.orEmpty()
            outputs.append("""<graphoutput><identifier v="$name"/><uid v="o$name"/>$usages</graphoutput>""")
            node("<compOutputBridge><output v=\"o$name\"/></compOutputBridge>", listOf("inputNodeOutput" to source))
        }

        fun float(name: String, vararg values: Float) = parameter(name, constant("Float${values.size}", values.joinToString(" ")))

        fun int(name: String, value: Int) = parameter(name, constant("Int32", "$value"))

        /** A parameter that takes the value of the graph's input [variable], times [factor]. */
        fun calculated(name: String, variable: String, factor: Float) = parameter(
            name,
            "<dynamicValue><rootnode v=\"3\"/><paramNodes>" +
                step(1, "get_float1", constant("String", variable)) + step(2, "const_float1", constant("Float1", "$factor")) +
                "<paramNode><uid v=\"3\"/><function v=\"mul\"/><connections>" + link("a", 1) + link("b", 2) +
                "</connections></paramNode></paramNodes></dynamicValue>",
        )

        fun variable(name: String, variable: String) = parameter(
            name,
            "<dynamicValue><rootnode v=\"1\"/><paramNodes>" + step(1, "get_float1", constant("String", variable)) +
                "</paramNodes></dynamicValue>",
        )

        fun cells(list: String, vararg cells: String) = "<paramsArrays><paramsArray><name v=\"$list\"/><paramsArrayCells>" +
            cells.joinToString("") { "<paramsArrayCell><parameters>$it</parameters></paramsArrayCell>" } +
            "</paramsArrayCells></paramsArray></paramsArrays>"

        fun text() = "<graph><identifier v=\"$name\"/><paraminputs>$inputs</paraminputs><graphOutputs>$outputs</graphOutputs>" +
            "<compNodes>$nodes</compNodes></graph>"

        private fun node(implementation: String, links: List<Pair<String, Int>> = emptyList(), gray: Boolean = true): Int {
            val id = ++uid
            nodes.append("<compNode><uid v=\"$id\"/><GUILayout><gpos v=\"${id * 96} 0 0\"/></GUILayout><compOutputs><compOutput>")
            nodes.append("<uid v=\"$id\"/><comptype v=\"${if (gray) 2 else 1}\"/></compOutput></compOutputs><connections>")
            links.forEach { (input, source) -> nodes.append(link(input, source)) }
            nodes.append("</connections><compImplementation>$implementation</compImplementation></compNode>")
            return id
        }

        private fun step(id: Int, function: String, constant: String) =
            "<paramNode><uid v=\"$id\"/><function v=\"$function\"/><funcDatas><funcData><constantValue>$constant</constantValue>" +
                "</funcData></funcDatas></paramNode>"

        private fun link(input: String, source: Int) =
            "<connection><identifier v=\"$input\"/><connRef v=\"$source\"/><connRefOutput v=\"$source\"/></connection>"

        private fun constant(type: String, value: String) = "<constantValue$type v=\"$value\"/>"

        private fun parameter(name: String, value: String) = "<parameter><name v=\"$name\"/><paramValue>$value</paramValue></parameter>"
    }
}
