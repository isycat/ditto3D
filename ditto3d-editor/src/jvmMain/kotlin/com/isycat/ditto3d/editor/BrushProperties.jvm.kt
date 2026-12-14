package com.isycat.ditto3d.editor

import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.filePath
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.Properties

private val brushFile = Path.of(System.getProperty("user.home", "."), ".ditto3d", "brushes.properties").filePath

internal actual suspend fun readBrushProperties(): Map<String, String> = withContext(Dispatchers.IO) {
    if (systemHost.files.kind(brushFile) != FileKind.FILE) return@withContext emptyMap()
    val props = Properties().apply { systemHost.files.read(brushFile).inputStream().use(::load) }
    props.stringPropertyNames().associateWith(props::getProperty)
}

internal actual suspend fun writeBrushProperties(properties: Map<String, String>) = withContext(Dispatchers.IO) {
    val output = ByteArrayOutputStream()
    Properties().apply { putAll(properties) }.store(output, "ditto3D saved brush presets")
    systemHost.files.write(brushFile, output.toByteArray())
}
