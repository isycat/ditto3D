package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.files.FilePath

internal suspend fun importThreeMf(
    name: String,
    bytes: ByteArray,
    source: FilePath?,
    ingest: suspend (Long, Parsed3mfMesh) -> SceneObjectInfo,
): List<SceneObjectInfo> {
    val meshes = parseThreeMf(name, bytes, source)
    check(meshes.isNotEmpty()) { Ditto3dStrings.importNoMesh(name) }
    return meshes.mapIndexed { index, mesh -> ingest((index + 1).toLong(), mesh) }
}

internal expect suspend fun parseThreeMf(name: String, bytes: ByteArray, source: FilePath?): List<Parsed3mfMesh>
