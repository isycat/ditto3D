package com.isycat.ditto3d.web

import com.isycat.ditto3d.editor.WebPlatformFileBridge
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemHost
import toolkit.files.FilePath
import toolkit.files.FileStore
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The host opens the selected bytes through its normal document type and downloads explicit document saves. */
internal class BrowserDocumentFiles :
    HostDialogs,
    HostPlatform by systemHost {
    private val documents = FilePath.of("/ditto3d/documents")
    private val storage = systemHost.files

    override val files = object : FileStore by storage {
        override suspend fun write(file: FilePath, bytes: ByteArray) {
            storage.write(file, bytes)
            if (file.startsWith(documents)) WebPlatformFileBridge.saveExportFile(file.name, bytes)
        }
    }

    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? {
        val extensions = if ("*" in patterns || "*.*" in patterns) emptyList() else patterns.map { it.removePrefix("*.") }
        val (name, bytes) = WebPlatformFileBridge.pickImportFile(extensions) ?: return null
        return keep(name, bytes)
    }

    /** Keeps a file of the person's computer, so that it can be opened. */
    suspend fun keep(name: String, bytes: ByteArray): FilePath = documentPath(name).also { storage.write(it, bytes) }

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String) =
        documentPath(suggested.name)

    @OptIn(ExperimentalUuidApi::class)
    private fun documentPath(name: String): FilePath = documents.resolve(Uuid.random().toString()).resolve(FilePath.of(name).name)
}
