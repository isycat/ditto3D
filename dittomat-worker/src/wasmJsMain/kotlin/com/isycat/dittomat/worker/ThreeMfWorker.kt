@file:OptIn(ExperimentalWasmJsInterop::class, kotlin.js.ExperimentalJsExport::class)

package com.isycat.dittomat.worker

import com.isycat.ditto3d.core.exchange.ThreeMfArchive
import com.isycat.ditto3d.core.exchange.ThreeMfImporter
import com.isycat.ditto3d.core.toJsFloats
import com.isycat.ditto3d.core.toJsInts
import nl.adaptivity.xmlutil.XmlReader
import nl.adaptivity.xmlutil.xmlStreaming

@JsExport
fun readsThreeMfEntry(path: String): Boolean = ThreeMfImporter.reads(path)

@JsExport
fun parseThreeMfArchive(name: String, entries: JsArray<JsString>, readEntry: (String) -> String): JsArray<JsAny> {
    val result = JsArray<JsAny>()
    ThreeMfImporter.parse(name, WorkerArchive(entries, readEntry)).forEachIndexed { index, mesh ->
        result[index] = meshData(mesh.name, mesh.positionsXyz.toJsFloats(), mesh.triIndices.toJsInts(), mesh.vertexColorsRgba?.toJsFloats())
    }
    return result
}

private class WorkerArchive(entries: JsArray<JsString>, private val readEntry: (String) -> String) : ThreeMfArchive {
    override val files = List(entries.length) { checkNotNull(entries[it]).toString() }
    override fun readText(entry: String): String = readEntry(entry)
    override fun readXml(entry: String, read: (XmlReader) -> Unit) {
        val reader = xmlStreaming.newGenericReader(readText(entry), expandEntities = false)
        try {
            read(reader)
        } finally {
            reader.close()
        }
    }
}

private fun meshData(name: String, positions: JsAny, indices: JsAny, colors: JsAny?): JsAny = js("({name, positions, indices, colors})")
