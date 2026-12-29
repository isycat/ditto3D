package com.isycat.ditto3d.editor

import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.filePath
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.Properties

private val SettingsFile.path get() = Path.of(System.getProperty("user.home", "."), ".ditto3d", "$fileName.properties").filePath

internal actual suspend fun readSavedSettings(file: SettingsFile): Map<String, String> = withContext(Dispatchers.IO) {
    if (systemHost.files.kind(file.path) != FileKind.FILE) return@withContext emptyMap()
    val props = Properties().apply { systemHost.files.read(file.path).inputStream().use(::load) }
    props.stringPropertyNames().associateWith(props::getProperty)
}

internal actual suspend fun writeSavedSettings(file: SettingsFile, properties: Map<String, String>) = withContext(Dispatchers.IO) {
    val output = ByteArrayOutputStream()
    Properties().apply { putAll(properties) }.store(output, "ditto3D saved settings")
    systemHost.files.write(file.path, output.toByteArray())
}
