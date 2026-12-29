package com.isycat.ditto3d.editor

import com.isycat.editormodule.host.systemHost
import kotlinx.serialization.json.Json
import toolkit.files.FileKind
import toolkit.files.FilePath

private val SettingsFile.path get() = FilePath.of("/ditto3d/settings/$fileName.json")

internal actual suspend fun readSavedSettings(file: SettingsFile): Map<String, String> {
    if (systemHost.files.kind(file.path) != FileKind.FILE) return emptyMap()
    return Json.decodeFromString(systemHost.files.read(file.path).decodeToString())
}

internal actual suspend fun writeSavedSettings(file: SettingsFile, properties: Map<String, String>) {
    systemHost.files.write(file.path, Json.encodeToString(properties).encodeToByteArray())
}
