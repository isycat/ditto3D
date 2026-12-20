package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.editormodule.extension.DocumentContext
import toolkit.files.FilePath

internal expect suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray

internal expect suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PbrTextureSet>

suspend fun SceneEditorDocument.loadBytesSync(extension: String, name: String, bytes: ByteArray, sourcePath: FilePath? = null) {
    liveHeadsUp = Ditto3dStrings.statusLoading()
    try {
        val ext = extension.lowercase().trimStart('.')
        val paint = if (ext == "ditto3d") ProjectPaint.read(bytes) else null
        val importedPairs = if (ext == "3mf") {
            importThreeMf(name, bytes, sourcePath) { bodyId, mesh ->
                val faceIds = IntArray(mesh.triIndices.size / 3) { it }
                val id = primitives.ingestCadTessellation(bodyId, mesh.positionsXyz, null, mesh.triIndices, faceIds)
                mesh.vertexColorsRgba?.let { primitives.setVertexColors(id, it) }
                primitives.objectInfo(id, mesh.name)
            }.map { it to emptyList<String>() }
        } else {
            sceneFiles.readSceneFile(ext, paint?.let { bytes.copyOf(it.offset) } ?: bytes).mapIndexed { index, mesh ->
                val label = if (ext == "ditto3d") mesh.name.ifBlank { "$name ${index + 1}" } else name
                primitives.objectInfo(mesh.id, label) to mesh.materialNames
            }
        }
        val finalPairs = if (paint != null) {
            projectLayers.restoreProjectPaint(bytes, paint, importedPairs.map { it.first.id })
            restoreProjectExtras(paint.index, importedPairs)
        } else {
            importedPairs
        }
        applyImportedObjects(finalPairs, sourcePath)
    } finally {
        liveHeadsUp = ""
    }
}

private suspend fun SceneEditorDocument.applyImportedObjects(
    importedPairs: List<Pair<SceneObjectInfo, List<String>>>,
    sourcePath: FilePath?,
) {
    var nextState = state
    for ((obj, materialNames) in importedPairs) {
        val slotTextures = sourcePath?.let { discoverSceneTextures(it, materialNames) }.orEmpty()
        if (slotTextures.isNotEmpty() && obj.id !in texturesByMesh) {
            texturesByMesh = texturesByMesh + (obj.id to slotTextures)
        }
        nextState = nextState.withAddedObject(obj, select = false)
    }
    if (importedPairs.isNotEmpty()) {
        val allImportedIds = importedPairs.mapTo(LinkedHashSet()) { it.first.id }
        nextState = nextState.withSelection(allImportedIds, activeId = importedPairs.first().first.id)
    }
    val frameTarget = unionImportedBounds(importedPairs.map { it.first.bounds })
    if (frameTarget != null) {
        val framed = camera.frameBounds(frameTarget)
        camera = framed
        nextState = adaptImportBrushScale(nextState.copy(camera = framed), frameTarget)
    }
    state = nextState
    if (state.toolMode == ModelToolMode.Paint) {
        syncPaintLayers()
    }
    requestRender()
    if (state.macroMode == com.isycat.ditto3d.core.MacroMode.Uv) refreshUvPreview()
}
