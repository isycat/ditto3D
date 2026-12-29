package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.PbrTextureSet

/** The scene on one side of a step. */
internal data class SceneMark(
    val objects: Map<Long, SceneObjectInfo>,
    val order: List<Long>,
    val selection: Set<Long>,
    val active: Long?,
    val modifiers: Map<Long, List<ObjectModifierItem>>,
    val bones: Map<Long, List<SkeletonBoneItem>>,
    val poses: Map<Pair<Long, Int>, BonePoseState>,
    /** Positions in the kernel's histories of the skeletons. One that is missing has no bones yet, which is position 0. */
    val skeletons: Map<Long, Long>,
    val organic: Map<Long, OrganicObjectData>,
    val geoGraph: GeoNodesGraphState,
    /** The fill settings of the sets in [painted]. */
    val fills: Map<Pair<PaintSet, Int>, FillLayerConfig>,
    /** Positions in the kernel's histories of the meshes and of the paint. */
    val meshes: Map<Long, Long>,
    val painted: Map<PaintSet, Long>,
    /** The sets in [painted] that show the pictures that their model came with. */
    val pictures: Map<PaintSet, PbrTextureSet>,
    /** The materials in the shelf when this was noted: linked fills are brought up to date when it has changed since. */
    val materials: Int,
) {
    /** Whether nothing that a person can undo differs. */
    fun describes(other: SceneMark): Boolean = meshes == other.meshes &&
        painted == other.painted &&
        order == other.order &&
        objects.keys == other.objects.keys &&
        objects.all { (id, info) -> info === other.objects[id] || info.withoutShape() == other.objects.getValue(id).withoutShape() } &&
        modifiers.settings() == other.modifiers.settings() &&
        bones == other.bones &&
        poses == other.poses &&
        skeletons == other.skeletons &&
        organic == other.organic &&
        geoGraph.copy(selectedNodeId = null) == other.geoGraph.copy(selectedNodeId = null) &&
        fills == other.fills

    private fun Map<Long, List<ObjectModifierItem>>.settings() =
        mapValues { (_, items) -> items.map { it.copy(collapsed = false) } }.filterValues { it.isNotEmpty() }
}

/** An object without what follows from its mesh, which the kernel tells, and without how the outliner shows it. */
private fun SceneObjectInfo.withoutShape(): SceneObjectInfo = copy(collapsed = false).withShapeOf(SceneObjectInfo(id, ""))

/** This object with what follows from the mesh as [other] has it. An object that is no mesh stays as it is. */
internal fun SceneObjectInfo.withShapeOf(other: SceneObjectInfo): SceneObjectInfo = if (!isMesh) {
    this
} else {
    copy(
        location = other.location,
        bounds = other.bounds,
        vertexCount = other.vertexCount,
        triangleCount = other.triangleCount,
        edgeCount = other.edgeCount,
        materials = other.materials,
    )
}

/**
 * Goes from one side of a step to the other. Only what differs between them changes. A mesh and each set of its paint forget their
 * oldest steps to save memory: when one of them no longer reaches [to], everything stays as it is in [from], and this is false.
 */
internal suspend fun SceneEditorDocument.restore(from: SceneMark, to: SceneMark, label: String?): Boolean {
    bring(from, to)
    if (!isAt(to)) {
        bring(to, from)
        return false
    }
    label?.let(::announce)
    return true
}

private suspend fun SceneEditorDocument.isAt(mark: SceneMark): Boolean =
    mark.meshes.all { (id, position) -> primitives.history.position(id) == position } &&
        mark.painted.all { (id, position) -> projectLayers.paintPosition(id) == position }

private suspend fun SceneEditorDocument.bring(from: SceneMark, to: SceneMark) {
    projectLayers.finishSettingDrag()
    val moved = to.meshes.filter { (id, position) -> primitives.history.position(id) != position }
    for ((id, position) in moved) primitives.history.seek(id, position)
    restoreObjects(from, to)
    for ((id, info) in from.objects) if (to.objects[id]?.paintsLike(info) == false) projectLayers.showPaint(info)
    history.modifiers.change { it.withDifferences(from.modifiers, to.modifiers) }
    history.organic.change { it.withDifferences(from.organic, to.organic) }
    if (from.geoGraph != to.geoGraph) history.geoGraph.change { to.geoGraph }
    if (from.bones != to.bones || from.poses != to.poses || from.skeletons != to.skeletons) restoreBones(from, to)
    projectLayers.fills.change { it.withDifferences(from.fills, to.fills) }
    projectLayers.restorePaint(from, to)
    for (id in moved.keys) refreshGeometryAfterEdit(id)
    refreshMeshPanels()
    textureRevision++
    requestRender()
    refreshUvPreview()
}

private suspend fun ScenePaintLayers.restorePaint(from: SceneMark, to: SceneMark) {
    for ((set, position) in to.painted) {
        val leavesPictures = set in from.pictures && set !in to.pictures
        if (paintPosition(set) == position && !leavesPictures && !showsOtherFills(set, from, to)) continue
        runEdit(set, LayerEdit.Seek(position))
        if (materials.revision != to.materials) refreshLinkedFills(set)
    }
    showPictures(to)
}

/** Layers hold the pictures of a model in another size and with other edges, so where [mark] shows the pictures, those return. */
internal fun ScenePaintLayers.showPictures(mark: SceneMark) {
    for ((set, pictures) in mark.pictures) attachTexture(set, pictures)
}

private fun ScenePaintLayers.showsOtherFills(set: PaintSet, from: SceneMark, to: SceneMark): Boolean =
    from.fills.filterKeys { it.first == set } != to.fills.filterKeys { it.first == set }

/** This map with what differs between [from] and [to] as it is in [to]. */
private fun <K, V> Map<K, V>.withDifferences(from: Map<K, V>, to: Map<K, V>): Map<K, V> {
    val changed = (from.keys + to.keys).filter { from[it] != to[it] }
    if (changed.isEmpty()) return this
    return this - changed.toSet() + to.filterKeys { it in changed }
}

private suspend fun SceneEditorDocument.restoreObjects(from: SceneMark, to: SceneMark) {
    state = state.withDifferences(from, to)
    for (id in from.objects.keys + to.objects.keys) {
        val was = from.objects[id]
        val info = to.objects[id]
        if ((info ?: was)?.isMesh != true) continue
        val shows = info?.visible == true
        if ((was?.visible == true) != shows) primitives.setVisible(id, shows)
    }
}

/** This state with the objects that differ between the two marks as they are in [to]. The camera, modes and settings stay. */
internal fun SceneDocumentState.withDifferences(from: SceneMark, to: SceneMark): SceneDocumentState {
    var next = this
    for (id in from.objects.keys + to.objects.keys) {
        val info = to.objects[id]
        if (from.objects[id] == info) continue
        next = when {
            info == null -> next.withRemovedObject(id)
            next.objectById(id) == null -> next.withAddedObject(info, select = false)
            else -> next.withUpdatedObject(id) { info.copy(collapsed = it.collapsed).withShapeOf(it) }
        }
    }
    if (from.order == to.order) return next
    val placed = to.order.filter { next.objectById(it) != null }
    return next.copy(order = placed + (next.order - placed.toSet())).withSelection(to.selection, to.active)
}

/** Reads what the panels show of the active mesh from the kernel again. */
internal suspend fun SceneEditorDocument.refreshMeshPanels() {
    val id = state.activeObjectId?.takeIf { state.objectById(it)?.isMesh == true } ?: run {
        faceGroups = emptyList()
        activeMaterials = emptyList()
        listShapeKeys()
        return
    }
    val multires = primitives.multires.info(id)
    val keys = primitives.shapeKeys.list(id)
    val groups = primitives.listFaceGroups(id)
    val materials = sceneFiles.materialNames(id)
    if (state.activeObjectId != id) return
    activeMaterials = materials
    refreshSculptLayers(id)
    if (state.activeObjectId != id) return
    activeMultiresInfo = multires
    activeShapeKeys = keys
    faceGroups = groups
    syncPaintLayers(create = false)
}

/** Shows the sculpt layers of a mesh as the kernel has them, with the layer that records strokes, which an undone step can change. */
internal suspend fun SceneEditorDocument.refreshSculptLayers(meshId: Long) {
    val stack = primitives.meshTools.listSculptLayers(meshId)
    if (state.activeObjectId != meshId) return
    val layers = stack.layers.mapIndexed { index, layer -> SculptLayerItem(index, layer.name, layer.strength, layer.muted) }
    history.sculptLayers.change { ShownSculptLayers(meshId, layers, stack.active) }
}

/** Whether the active mesh has something that only fits its present vertices, for which the kernel leaves Dynamic Detail out. */
internal val SceneEditorDocument.keepsTopology: Boolean
    get() = activeMultiresInfo.levelCount > 1 || sculptLayers.isNotEmpty() || activeShapeKeys.isNotEmpty()
