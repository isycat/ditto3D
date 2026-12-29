package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintLook
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet

/** The looks of a mesh. One that never got a second one has a single look without a name of its own. */
internal val SceneObjectInfo.allLooks: List<PaintLook> get() = looks.ifEmpty { listOf(PaintLook(look, lookName(1))) }

private fun lookName(number: Int) = "${Ditto3dStrings.paintLook()} $number"

/** Whether the same layers show on both sides of a change. */
internal fun SceneObjectInfo.paintsLike(other: SceneObjectInfo): Boolean = look == other.look && paintSlots.size == other.paintSlots.size

/** Shows the layers of the material [slot] in the panel, and paints on it from now on. */
internal fun SceneEditorDocument.choosePaintSlot(mesh: Long, slot: Int) {
    if (paintSet(mesh).slot == paintSet(mesh, slot).slot) return
    chosenPaintSlots[mesh] = slot
    if (state.activeObjectId == mesh) forgetPaintLayers(create = state.toolMode == ModelToolMode.Paint)
}

/** Adds a look that starts as a copy of the one that shows. */
internal fun Ditto3dDocument.addLook() = changeLooks(Ditto3dStrings.paintLookAdd()) { info ->
    val added = PaintLook(paint.nextLook(info), freeLookName(info))
    for (set in shownPaintSets(info.id)) paint.copyPaint(set, set.copy(look = added.id))
    info.copy(looks = info.allLooks + added, look = added.id)
}

private fun freeLookName(info: SceneObjectInfo): String {
    val taken = info.allLooks.mapTo(HashSet()) { it.name }
    return generateSequence(info.allLooks.size + 1) { it + 1 }.map(::lookName).first { it !in taken }
}

internal fun Ditto3dDocument.chooseLook(look: Int) = changeLooks(Ditto3dStrings.paintLookChoose()) { info ->
    if (info.looks.any { it.id == look }) info.copy(look = look) else info
}

internal fun Ditto3dDocument.renameLook(look: Int, name: String) = changeLooks(Ditto3dStrings.paintLookRename()) { info ->
    info.copy(looks = info.allLooks.map { if (it.id == look) it.copy(name = name) else it })
}

/** Removes a look with its paint. The last one stays. */
internal fun Ditto3dDocument.removeLook(look: Int) = changeLooks(Ditto3dStrings.paintLookRemove()) { info ->
    val at = info.looks.indexOfFirst { it.id == look }
    val left = info.looks.filter { it.id != look }
    if (at < 0 || left.isEmpty()) return@changeLooks info
    info.copy(looks = left, look = if (info.look == look) left[at.coerceAtMost(left.lastIndex)].id else info.look)
}

/** Gives each material of a mesh that is painted as a whole its own copy of the layers. */
internal fun Ditto3dDocument.separatePaint() = changeLooks(Ditto3dStrings.paintSeparateMaterials()) { info ->
    val materials = sceneFiles.materialNames(info.id)
    if (info.paintSlots.isNotEmpty() || materials.size < 2) return@changeLooks info
    for (look in info.allLooks) {
        for (slot in materials.indices) paint.copyPaint(PaintSet(info.id, look = look.id), PaintSet(info.id, slot, look.id))
    }
    info.copy(paintSlots = materials)
}

/** The paint of the sets that go out of use stays, so that undoing this only has to show it again. */
private fun Ditto3dDocument.changeLooks(label: String, change: suspend (SceneObjectInfo) -> SceneObjectInfo) {
    val id = state.activeObjectId ?: return
    history.edit(label, EditScope()) {
        val was = state.objectById(id)?.takeIf { it.isMesh } ?: return@edit
        val next = change(was)
        if (next == was) return@edit
        state = state.withUpdatedObject(id) { it.copy(paintSlots = next.paintSlots, looks = next.looks, look = next.look) }
        if (!was.paintsLike(next)) paint.showPaint(was)
        announce(label)
    }
}

/** An id that no look of the mesh has or had, as undoing can bring back the paint of one that was removed. */
private fun ScenePaintLayers.nextLook(info: SceneObjectInfo): Int {
    lastLook = maxOf(lastLook, info.allLooks.maxOf { it.id }) + 1
    return lastLook
}

/** Gives [to] the layers, fill settings and pictures of [from], whose mesh has the same UVs. */
internal suspend fun ScenePaintLayers.copyPaint(from: PaintSet, to: PaintSet) {
    hiddenPaint.finish { it == from }
    val copied = copyLayers(from, to)
    if (copied && holdsWork(from)) broughtWork += to
    fills.change { all ->
        all.filterKeys { it.first != to } + all.filterKeys { it.first == from }.mapKeys { (key, _) -> to to key.second }
    }
    val pictures = shownTextures(from).filterNot { copied && it.isPainted }
    if (pictures.isEmpty()) {
        restingTextures.remove(to)
    } else {
        restingTextures[to] =
            if (from.slot == null && to.slot != null) listOf(pictures.getOrElse(to.slot) { pictures.first() }) else pictures
    }
}

/** All textures of a set. One for the whole mesh can still show those of several materials that a model came with. */
private fun ScenePaintLayers.shownTextures(set: PaintSet): List<PbrTextureSet> = when {
    !doc.shows(set) -> restingTextures[set].orEmpty()
    set.slot == null -> doc.texturesByMesh[set.mesh].orEmpty()
    else -> listOfNotNull(texturesOf(set))
}

/** Whether these are made from layers, so that they are no pictures that a model came with. */
private val PbrTextureSet.isPainted: Boolean get() = listOf(baseColor, aorm, emissive, normal, openPbr).all { it?.file == null }

/** Shows the paint of the look that a mesh has now in place of [was]. */
internal suspend fun ScenePaintLayers.showPaint(was: SceneObjectInfo) {
    val mesh = was.id
    val before = was.setsIn(was.look)
    val shown = doc.texturesByMesh[mesh].orEmpty()
    for (set in before) {
        val own = if (set.slot == null) shown else listOfNotNull(shown.getOrNull(set.slot) ?: shown.singleOrNull())
        if (own.any { it.hasAny } && !(hasLayers(set) && own.all { it.isPainted })) restingTextures[set] = own
        dropTextures(set)
    }
    showTextures(mesh, restedTextures(doc.shownPaintSets(mesh)))
    fillDetail.refresh()
}

/**
 * Gives the mesh [result] all paint of [source], whose UVs it has, in all of its looks. One that has been painted itself keeps its own.
 */
internal suspend fun Ditto3dDocument.showPaintOf(source: Long, result: Long) {
    if (paint.setsOf(result).any { paint.paintPosition(it) != 0L }) return
    val info = state.objectById(source) ?: SceneObjectInfo(source, "")
    val sets = info.allLooks.flatMap { info.setsIn(it.id) }
    for (set in sets) paint.copyPaint(set, set.copy(mesh = result))
    state = state.withUpdatedObject(result) { it.copy(paintSlots = info.paintSlots, looks = info.looks, look = info.look) }
    paint.showTextures(result, paint.restedTextures(info.setsIn(info.look).map { it.copy(mesh = result) }))
    if (state.activeObjectId == result) syncPaintLayers()
}
