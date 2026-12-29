package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintedScene
import com.isycat.ditto3d.core.ProjectLayerInfo
import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.SavedPicture
import com.isycat.ditto3d.core.SavedProjectSettings
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.viewport.PbrTextureSet

/** Reads the paint of a set, which is [length] bytes of [source] from [offset] on. */
internal expect suspend fun Ditto3dPaintController.restoreStack(set: PaintSet, source: ProjectSource, offset: Long, length: Long)

/** What a project contains. Its index names the meshes and skeletons by their place in these lists. */
internal class ProjectContents(
    val meshes: List<Long>,
    val skeletons: List<Long>,
    /** The names of the meshes that are objects. */
    val names: Map<Long, String>,
    /** The sets of paint layers in use, in the order of the file. */
    val painted: List<PaintSet>,
)

/** A scene as it was at one moment, to be written as a project. Edits can follow before [toFile], which takes the time. */
internal class TakenProject(
    private val kernel: KernelProject,
    private val painted: List<PaintSet>,
    private val pictures: List<ProjectPiece>,
    private val index: ProjectPaint,
) {
    /** The file, which the caller frees. Call it once. */
    fun toFile(): ProjectFile {
        val paint = ArrayList<ProjectPiece>()
        try {
            for (set in painted) paint += kernel.paint.getValue(set).pack()
        } catch (failure: IllegalStateException) {
            (paint + kernel.scene).forEach { it.free() }
            throw failure
        } finally {
            kernel.paint.values.forEach { it.free() }
        }
        val sized = index.copy(stacks = index.stacks.zip(paint) { stack, piece -> stack.copy(length = piece.size) })
        return ProjectFile(listOf(kernel.scene) + pictures + paint + BytesPiece(sized.tail()))
    }
}

/** The scene as it is saved. Call it when no edit is running, and free what it returns. */
internal suspend fun SceneEditorDocument.exportProject(): ProjectFile = takeProject().toFile()

/** The scene as it is now. Call it when no edit is running. */
internal suspend fun SceneEditorDocument.takeProject(): TakenProject {
    val contents = projectContents()
    projectLayers.hiddenPaint.finish { it in contents.painted }
    val kernel = exportKernelProject(contents)
    val textures = savedTextures(contents.meshes.map { texturesByMesh[it] }, restingLooks(contents.meshes))
    val inMasks = contents.painted.flatMap { projectLayers.maskMaterials(it).values }.mapNotNull { it.id }
    return TakenProject(kernel, contents.painted, textures.files.map { BytesPiece(it.bytes) }, projectIndex(contents, textures, inMasks))
}

/** The pictures of the looks that don't show, by mesh ordinal and look. */
private fun SceneEditorDocument.restingLooks(meshes: List<Long>): Map<Pair<Int, Int>, List<PbrTextureSet>> {
    val looks = LinkedHashMap<Pair<Int, Int>, List<PbrTextureSet>>()
    for ((ordinal, id) in meshes.withIndex()) {
        val info = state.objectById(id) ?: continue
        for (look in info.looks) {
            if (look.id == info.look) continue
            val sets = info.setsIn(look.id).map { projectLayers.restingTextures[it] }
            if (sets.any { it != null }) looks[ordinal to look.id] = sets.flatMap { it ?: listOf(PbrTextureSet()) }
        }
    }
    return looks
}

/** The kernel also holds deleted meshes, for undo. Those are saved only when something still uses them. */
private suspend fun SceneEditorDocument.projectContents(): ProjectContents {
    val meshes = state.order.filter { state.objectById(it)?.isMesh == true }
    val wrapped = meshes.flatMap { history.modifiers.now[it].orEmpty() }
        .filter { it.kind == ObjectModifierKind.Shrinkwrap }
        .map { it.shrinkwrapTargetId }
    val inGraph = history.geoGraph.now.takeIf { usesGeoGraph() }?.nodes.orEmpty()
        .filter { it.kind == GeoNodeKind.SceneObject }
        .map { decodeSceneMeshIdParams(it.params) }
    val used = (wrapped + inGraph).toSet() - meshes.toSet()
    val all = meshes + if (used.isEmpty()) emptyList() else sceneFiles.meshIds().filter { it in used }
    return ProjectContents(
        meshes = all,
        skeletons = state.order.filter { bonesBySkeletonId[it].orEmpty().isNotEmpty() },
        names = meshes.associateWith { state.objectsById.getValue(it).name },
        painted = all.flatMap { projectLayers.setsOf(it) },
    )
}

internal fun SceneEditorDocument.usesGeoGraph(): Boolean = geoGraphDirty || geoGraphState.targetMeshId > 0L

private fun SceneEditorDocument.projectIndex(
    contents: ProjectContents,
    textures: SavedTextures,
    materialsInMasks: List<String>,
): ProjectPaint {
    val meshes = contents.meshes
    val fills = projectLayers.fills.now
    val stacks = contents.painted.map { set ->
        ProjectLayerInfo(
            mesh = meshes.indexOf(set.mesh),
            length = 0L,
            fills = fills.filterKeys { it.first == set }.mapKeys { it.key.second },
            slot = set.slot,
            look = set.look,
        )
    }
    val linked = stacks.flatMapTo(materialsInMasks.toMutableSet()) { stack -> stack.fills.values.mapNotNull { it.materialId } }
    return ProjectPaint(
        stacks = stacks,
        pictures = textures.files.map { SavedPicture(it.name, it.bytes.size.toLong()) },
        textures = textures.byMesh,
        lookTextures = textures.ofLooks,
        channels = projectLayers.customChannels.toList(),
        modifiers = meshes.byOrdinal { id ->
            history.modifiers.now[id].orEmpty().map { it.toSavedSlot(meshes) }.takeIf { it.isNotEmpty() }
        },
        geoGraph = if (usesGeoGraph()) history.geoGraph.now.toSavedGraph(meshes) else null,
        materials = projectLayers.materials.save(linked),
        objects = savedObjects(contents),
        organic = meshes.byOrdinal { history.organic.now[it] },
        faceGroupNames = meshes.byOrdinal { id ->
            faceGroupNames.filterKeys { it.first == id }.mapKeys { it.key.second }.takeIf { it.isNotEmpty() }
        },
        settings = SavedProjectSettings(state.projectSettings, state.uvPrefs.udimTiles, state.paintBrush.seamBlendPx),
    )
}

private fun <T : Any> List<Long>.byOrdinal(value: (Long) -> T?): Map<Int, T> =
    mapIndexedNotNull { ordinal, id -> value(id)?.let { ordinal to it } }.toMap()

/** Reads the paint of a project, of which [objects] show the meshes and [ids] are the meshes in the order of the file. */
internal suspend fun Ditto3dPaintController.restoreProjectPaint(
    source: ProjectSource,
    paint: PaintedScene,
    ids: List<Long>,
    objects: List<SceneObjectInfo>,
) {
    require(paint.index.stacks.all { it.mesh in ids.indices })
    val materialIds = materials.restore(paint.index.materials)
    val shown = objects.filter { it.isMesh }.associate { it.id to it.setsIn(it.look) }
    var offset = paint.stacksOffset
    for (layer in paint.index.stacks) {
        val set = PaintSet(ids[layer.mesh], layer.slot, layer.look)
        restoreStack(set, source, offset, layer.length)
        broughtWork += set
        offset += layer.length
        relinkMasks(set, materialIds)
        layer.fills.forEach { (key, value) -> fillConfigs[set to key] = relinked(value, materialIds) }
    }
    for ((id, sets) in shown) {
        // A model shows the pictures that it came with until its layers are changed.
        val now = doc.texturesByMesh[id].orEmpty()
        val pictures = sets.indices.map { at -> (now.getOrNull(at) ?: now.singleOrNull())?.takeIf { it.hasAny } }
        val painted = sets.indices.filter { pictures[it] == null && hasLayers(sets[it]) }
        if (painted.isEmpty()) continue
        doc.texturesByMesh += id to sets.mapIndexed { at, set ->
            pictures[at] ?: if (at in painted) readStack(set).second else PbrTextureSet()
        }
        doc.textureRevision++
    }
    fillDetail.refresh()
    for (channel in paint.index.channels) if (channel !in customChannels) customChannels.add(channel)
}

/** Points a restored fill at its material. Older scenes only have a name, so they link to the library material with that name. */
private fun ScenePaintLayers.relinked(fill: FillLayerConfig, materialIds: Map<String, String>): FillLayerConfig {
    val link = fill.materialLink ?: return fill
    val id = link.id ?: return materials.find(link)?.let { fill.linkedTo(it) }?.also { materials.keep(it.materialLink) } ?: fill
    return fill.copy(materialId = materialIds[id] ?: id)
}
