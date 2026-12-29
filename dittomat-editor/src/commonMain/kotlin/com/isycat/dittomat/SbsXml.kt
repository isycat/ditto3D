package com.isycat.dittomat

import nl.adaptivity.xmlutil.EventType
import nl.adaptivity.xmlutil.XmlException
import nl.adaptivity.xmlutil.xmlStreaming

/** The file is no `.sbs` graph, or it was damaged. */
internal class InvalidSbsFile(cause: Throwable? = null) : Exception(cause)

/** An XML element. Substance writes nearly every value to an attribute called `v`. */
internal class SbsElement(val name: String, val value: String?) {
    val children = ArrayList<SbsElement>()

    operator fun get(name: String): SbsElement? = children.firstOrNull { it.name == name }

    fun all(list: String, item: String): List<SbsElement> = this[list]?.children.orEmpty().filter { it.name == item }

    fun valueOf(name: String): String? = this[name]?.let { it.value ?: it["value"]?.value }
}

private const val MAX_DEPTH = 256
private const val MAX_ELEMENTS = 4_000_000

/** What only matters to the user interface of Substance. */
private val IGNORED = setOf("GUIObjects", "options", "baseParameters", "defaultWidget", "icon")

internal fun readSbsXml(text: String): SbsElement {
    val root = try {
        if (text.isBlank()) null else SbsTree().read(text.removePrefix("\uFEFF"))
    } catch (failure: XmlException) {
        throw InvalidSbsFile(failure)
    }
    return root?.takeIf { it.name == "package" } ?: throw InvalidSbsFile()
}

private class SbsTree {
    private val open = ArrayList<SbsElement>()
    private var root: SbsElement? = null
    private var ignoredDepth = 0
    private var count = 0

    fun read(text: String): SbsElement? {
        val reader = xmlStreaming.newGenericReader(text)
        while (reader.hasNext()) {
            when (reader.next()) {
                // Entities could expand to more than any computer can hold, and Substance never writes them.
                EventType.DOCDECL -> throw InvalidSbsFile()
                EventType.START_ELEMENT -> start(reader.localName, reader.getAttributeValue(null, "v"))
                EventType.END_ELEMENT -> if (ignoredDepth > 0) ignoredDepth-- else open.removeLast()
                else -> Unit
            }
        }
        return root
    }

    private fun start(name: String, value: String?) {
        if (ignoredDepth > 0 || name in IGNORED) {
            ignoredDepth++
            return
        }
        val element = SbsElement(name, value)
        if (open.isEmpty()) root = element else open.last().children += element
        open += element
        if (open.size > MAX_DEPTH || ++count > MAX_ELEMENTS) throw InvalidSbsFile()
    }
}
