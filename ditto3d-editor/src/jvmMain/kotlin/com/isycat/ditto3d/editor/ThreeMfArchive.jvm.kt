package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.core.exchange.ThreeMfArchive
import com.isycat.ditto3d.core.exchange.ThreeMfImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.adaptivity.xmlutil.XmlReader
import nl.adaptivity.xmlutil.jdk.StAXReader
import toolkit.files.FilePath
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import javax.xml.stream.XMLInputFactory

internal actual suspend fun parseThreeMf(name: String, bytes: ByteArray, source: FilePath?): List<Parsed3mfMesh> =
    withContext(Dispatchers.IO) {
        val path = source?.let { Path.of(it.text) }
        if (path != null && Files.isRegularFile(path)) ThreeMfImporter.parseFile(name, path) else ThreeMfImporter.parse(name, bytes)
    }

internal fun ThreeMfImporter.parseFile(name: String, path: Path): List<Parsed3mfMesh> =
    ZipFile(path.toFile()).use { parse(name, DesktopThreeMfArchive(it)) }

internal fun ThreeMfImporter.parse(name: String, bytes: ByteArray): List<Parsed3mfMesh> {
    val file = Files.createTempFile("ditto3d-3mf-", ".3mf")
    return try {
        Files.write(file, bytes)
        parseFile(name, file)
    } finally {
        Files.deleteIfExists(file)
    }
}

private class DesktopThreeMfArchive(private val zip: ZipFile) : ThreeMfArchive {
    override val files = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
    private val factory = XMLInputFactory.newFactory().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }

    override fun readText(entry: String): String = zip.getInputStream(zip.getEntry(entry)).bufferedReader(Charsets.UTF_8).use {
        it.readText()
    }

    override fun readXml(entry: String, read: (XmlReader) -> Unit) {
        zip.getInputStream(zip.getEntry(entry)).buffered(XML_BUFFER_BYTES).use { stream ->
            val reader = StAXReader(factory.createXMLStreamReader(stream))
            try {
                read(reader)
            } finally {
                reader.close()
            }
        }
    }

    private companion object {
        const val XML_BUFFER_BYTES = 65_536
    }
}
