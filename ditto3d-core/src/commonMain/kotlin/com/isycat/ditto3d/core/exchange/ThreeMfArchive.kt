package com.isycat.ditto3d.core.exchange

import nl.adaptivity.xmlutil.EventType
import nl.adaptivity.xmlutil.XmlReader

/** File access supplied by the ZIP reader on the platform doing the import. */
interface ThreeMfArchive {
    val files: List<String>
    fun readText(entry: String): String
    fun readXml(entry: String, read: (XmlReader) -> Unit)
}

internal fun ThreeMfArchive.readElements(entry: String, start: (XmlReader) -> Unit, end: (String) -> Unit) {
    readXml(entry) { reader ->
        while (reader.hasNext()) {
            when (reader.next()) {
                EventType.START_ELEMENT -> start(reader)
                EventType.END_ELEMENT -> end(reader.localName)
                else -> Unit
            }
        }
    }
}

internal fun XmlReader.attribute(localName: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeLocalName(i).equals(localName, ignoreCase = true)) return getAttributeValue(i)
    }
    return null
}
