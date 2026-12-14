package com.isycat.ditto3d.editor

import com.isycat.editormodule.host.systemHost
import kotlinx.serialization.json.Json
import toolkit.files.FileKind
import toolkit.files.FilePath

private val brushFile = FilePath.of("/ditto3d/settings/brushes.json")

internal actual suspend fun readBrushProperties(): Map<String, String> {
    if (systemHost.files.kind(brushFile) != FileKind.FILE) return emptyMap()
    return Json.decodeFromString(systemHost.files.read(brushFile).decodeToString())
}

internal actual suspend fun writeBrushProperties(properties: Map<String, String>) {
    systemHost.files.write(brushFile, Json.encodeToString(properties).encodeToByteArray())
}
