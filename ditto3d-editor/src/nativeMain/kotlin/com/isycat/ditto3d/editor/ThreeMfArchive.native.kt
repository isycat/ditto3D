package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.core.exchange.ThreeMfArchive
import com.isycat.ditto3d.core.exchange.ThreeMfImporter
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import nl.adaptivity.xmlutil.XmlReader
import nl.adaptivity.xmlutil.xmlStreaming
import toolkit.files.FilePath

internal actual suspend fun parseThreeMf(name: String, bytes: ByteArray, source: FilePath?): List<Parsed3mfMesh> =
    withContext(Dispatchers.IO) {
        val raw = if (bytes.isNotEmpty()) bytes else source?.let { systemHost.files.read(it) } ?: return@withContext emptyList()
        val zip = NativeZipReader(raw)
        ThreeMfImporter.parse(name, NativeThreeMfArchive(zip))
    }

private class NativeThreeMfArchive(private val zip: NativeZipReader) : ThreeMfArchive {
    override val files: List<String> = zip.names

    override fun readText(entry: String): String = zip.readBytes(entry).decodeToString()

    override fun readXml(entry: String, read: (XmlReader) -> Unit) {
        val reader = xmlStreaming.newReader(readText(entry))
        try {
            read(reader)
        } finally {
            reader.close()
        }
    }
}
