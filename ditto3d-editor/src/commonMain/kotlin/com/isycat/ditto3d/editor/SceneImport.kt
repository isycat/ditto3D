package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.NewerProjectException
import com.isycat.ditto3d.core.PaintedScene
import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.SceneFileContents
import com.isycat.ditto3d.core.SceneFileMesh
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.painting.PaintingReaders
import com.isycat.ditto3d.core.readAll
import com.isycat.ditto3d.core.withReparented
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.PicturesBeside
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.editormodule.extension.DocumentContext
import toolkit.files.FilePath

internal expect suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray

/** Opens a file that [loadSceneFile] reads. */
internal expect suspend fun openSceneFile(context: DocumentContext, file: FilePath): ProjectSource

internal expect suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PicturesBeside>

/** Null when the file is no picture that can be read here. */
internal expect suspend fun decodePicture(file: PictureFile): Texture2D?

/** Null when that fails. */
internal expect suspend fun encodePng(texture: Texture2D): ByteArray?

/** Adds the objects of a file to the scene. Returns whether all of it was read: a scene keeps the geometry nodes that it already has. */
internal suspend fun SceneEditorDocument.loadSceneFile(
    extension: String,
    name: String,
    source: ProjectSource,
    sourcePath: FilePath? = null,
): Boolean {
    isLoadingFile = true
    try {
        val ext = extension.lowercase().trimStart('.')
        if (ext == "ditto3d") return loadProject(name, source, sourcePath)
        PaintingReaders.forExtension(ext)?.let { reader ->
            tellAbout(name, importPainting(reader, name, source))
            return true
        }
        val bytes = source.readAll()
        val imported = if (ext == "3mf") {
            importThreeMf(name, bytes, sourcePath) { bodyId, mesh ->
                val faceIds = IntArray(mesh.triIndices.size / 3) { it }
                val id = primitives.ingestCadTessellation(bodyId, mesh.positionsXyz, null, mesh.triIndices, faceIds)
                mesh.triangleColors?.let { primitives.setTriangleColors(id, it) }
                primitives.objectInfo(id, mesh.name)
            }
        } else {
            val contents = sceneFiles.readSceneFile(ext, bytes)
            showImportedTextures(contents.meshes, sourcePath)
            importedObjects(name, contents).withPaintSlots(contents.meshes)
        }
        showImportedObjects(imported)
        return true
    } finally {
        isLoadingFile = false
        if (announcement?.kind == Announcement.Kind.Running) announcement = null
    }
}

/** The message of what this throws is shown to the person. */
private suspend fun readIndex(source: ProjectSource): PaintedScene? = try {
    ProjectPaint.read(source)
} catch (newer: NewerProjectException) {
    throw ProjectNotOpened(Ditto3dStrings.openProjectNewer(), newer)
} catch (damaged: IllegalArgumentException) {
    throw ProjectNotOpened(Ditto3dStrings.openProjectDamaged(), damaged)
}

private class ProjectNotOpened(message: String, cause: Exception) : Exception(message, cause)

private suspend fun SceneEditorDocument.loadProject(name: String, source: ProjectSource, sourcePath: FilePath?): Boolean {
    val painted = readIndex(source)
    val contents = sceneFiles.readProject(source, painted?.offset ?: source.size)
    val ids = contents.meshes.map { it.id }
    val saved = painted?.index?.objects.orEmpty()
    val read = if (saved.isEmpty()) objectsOfOldProject(name, contents) else restoredObjects(saved, contents)
    // Projects from before materials had layers of their own have one set for the whole mesh.
    val together = painted?.index?.stacks.orEmpty().filter { it.slot == null }.mapTo(HashSet()) { ids[it.mesh] }
    val objects = read.withPaintSlots(contents.meshes.filter { it.id !in together })
    val keepsNodes = painted?.index?.geoGraph != null && usesGeoGraph()
    if (painted != null) {
        val textures = restoredTextures(source, painted, ids)
        texturesByMesh = texturesByMesh + textures.byMesh
        for ((mesh, look, slots) in textures.ofLooks) {
            objects.find { it.id == mesh }?.let { projectLayers.restTextures(it.setsIn(look), slots) }
        }
        projectLayers.restoreProjectPaint(source, painted, ids, objects)
    }
    val refreshed = painted?.let { restoreProjectExtras(it.index, ids) }.orEmpty()
    // Projects from before December 2026 have no textures in them, and look for those beside the file.
    if (saved.isEmpty()) showImportedTextures(contents.meshes, sourcePath)
    showImportedObjects(objects.map { info -> refreshed[info.id]?.let { info.withShapeOf(it) } ?: info })
    return !keepsNodes
}

/** Gives each material of a mesh with several of them its own paint layers. */
internal fun List<SceneObjectInfo>.withPaintSlots(meshes: List<SceneFileMesh>): List<SceneObjectInfo> {
    val materials = meshes.filter { it.materialNames.size > 1 }.associate { it.id to it.materialNames }
    return map { info -> materials[info.id]?.let { info.copy(paintSlots = it) } ?: info }
}

/** The meshes of a file from another program and their skeletons. Several meshes stand in a group with the name of the file. */
internal suspend fun SceneEditorDocument.importedObjects(name: String, contents: SceneFileContents): List<SceneObjectInfo> {
    contents.meshes.singleOrNull()?.let { only ->
        val mesh = primitives.objectInfo(only.id, name)
        return listOf(mesh) + skeletonObjects(contents.skeletons, listOf(mesh), target = mesh)
    }
    val group = SceneObjectInfo(id = virtualIds.next(state), name = name, kind = SceneObjectKind.Group)
    val meshes = contents.meshes.map { primitives.objectInfo(it.id, it.name.ifBlank { name }).copy(parentId = group.id) }
    val around = unionImportedBounds(meshes.map { it.bounds }) ?: group.bounds
    return listOf(group) + meshes + skeletonObjects(contents.skeletons, meshes, target = group.copy(bounds = around))
}

/** Shows the materials of the file on its meshes. Where it has no pictures inside, those beside it are taken for the slots they belong to. */
internal suspend fun SceneEditorDocument.showImportedTextures(meshes: List<SceneFileMesh>, sourcePath: FilePath?) {
    val looks = ImportedLooks()
    val folder = sourcePath.takeIf { meshes.none { mesh -> mesh.materials.any { it?.hasPictures == true } } }
    val besideByNames = HashMap<List<String>, List<PicturesBeside>>()
    for (mesh in meshes) {
        if (mesh.id in texturesByMesh) continue
        val beside = folder?.let { besideByNames.getOrPut(mesh.materialNames) { discoverSceneTextures(it, mesh.materialNames) } }.orEmpty()
        val textures = List(maxOf(mesh.materials.size, beside.size)) { slot ->
            looks.textures(mesh.materials.getOrNull(slot), beside.getOrElse(slot) { PicturesBeside() })
        }
        if (textures.none { it.hasAny }) continue
        texturesByMesh = texturesByMesh + (mesh.id to textures)
        if (textures.indices.all { !textures[it].hasAny || beside.getOrNull(it)?.textures?.hasAny == true }) texturedFromBeside += mesh.id
    }
}

internal suspend fun SceneEditorDocument.showImportedObjects(objects: List<SceneObjectInfo>) {
    // Parents come once all objects are there, and none that would close a circle.
    var nextState = objects.fold(state) { next, info -> next.withAddedObject(info.copy(parentId = null), select = false) }
    nextState = objects.fold(nextState) { next, info -> next.withReparented(info.id, info.parentId) }
    val shown = objects.filter { it.isMesh }.ifEmpty { objects }
    if (shown.isNotEmpty()) {
        nextState = nextState.withSelection(shown.mapTo(LinkedHashSet()) { it.id }, activeId = shown.first().id)
    }
    val frameTarget = unionImportedBounds(shown.map { it.bounds })
    if (frameTarget != null) {
        val framed = camera.frameBounds(frameTarget)
        camera = framed
        nextState = adaptImportBrushScale(nextState.copy(camera = framed), frameTarget)
    }
    state = nextState
    refreshMeshPanels()
    if (state.toolMode == ModelToolMode.Paint) {
        syncPaintLayers()
    }
    requestRender()
    if (state.macroMode == com.isycat.ditto3d.core.MacroMode.Uv) refreshUvPreview()
}
