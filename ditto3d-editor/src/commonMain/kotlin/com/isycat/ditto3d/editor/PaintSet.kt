package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.viewport.PbrTextureSet

/**
 * One set of paint layers, with its textures and undo history. Each [look] of a [mesh] has its own. In a mesh with several materials
 * they belong to the faces of the material [slot], also where materials share UVs, or to the whole mesh where it is null.
 */
internal data class PaintSet(val mesh: Long, val slot: Int? = null, val look: Int = 0)

/** The set that shows on a mesh and that its material [slot] is painted with, which is the chosen one unless another is named. */
internal fun SceneEditorDocument.paintSet(mesh: Long, slot: Int = chosenPaintSlots[mesh] ?: 0): PaintSet {
    val info = state.objectById(mesh) ?: return PaintSet(mesh)
    return PaintSet(mesh, slot.takeIf { info.paintSlots.isNotEmpty() }?.coerceIn(info.paintSlots.indices), info.look)
}

/** The set whose layers the panel shows and edits. */
internal val SceneEditorDocument.activePaintSet: PaintSet? get() = state.activeObjectId?.let(::paintSet)

/** The sets that show on a mesh, one for each of its materials that is painted by itself. Not all of them have layers yet. */
internal fun SceneEditorDocument.shownPaintSets(mesh: Long): List<PaintSet> =
    state.objectById(mesh)?.let { it.setsIn(it.look) } ?: listOf(PaintSet(mesh))

internal fun SceneObjectInfo.setsIn(look: Int): List<PaintSet> =
    if (paintSlots.isEmpty()) listOf(PaintSet(id, look = look)) else paintSlots.indices.map { PaintSet(id, it, look) }

/** Whether a set shows on its mesh. One that is being read or made shows all that it has. */
internal fun SceneEditorDocument.shows(set: PaintSet): Boolean = state.objectById(set.mesh)?.let { set in it.setsIn(it.look) } ?: true

/** Whether a mesh is painted with this set in any of its looks. Undoing can bring back one that isn't. */
private fun SceneEditorDocument.uses(set: PaintSet): Boolean {
    val info = state.objectById(set.mesh) ?: return true
    return (set.slot == null) == info.paintSlots.isEmpty() && (set.look == info.look || info.looks.any { it.id == set.look })
}

/** The sets of a mesh that have layers, in all of its looks. */
internal suspend fun ScenePaintLayers.setsOf(mesh: Long): List<PaintSet> = paintedSets().filter { it.mesh == mesh && doc.uses(it) }

/** The sets that a mesh with textures needs before its surface is made anew: whatever is no layer can't move along. */
internal fun ScenePaintLayers.texturedSets(mesh: Long): List<PaintSet> {
    val info = doc.state.objectById(mesh)
    val looks = info?.looks.orEmpty().map { it.id }.ifEmpty { listOf(info?.look ?: 0) }
    val sets = if (info == null) listOf(PaintSet(mesh)) else looks.flatMap { info.setsIn(it) }
    return sets.filter { texturesOf(it)?.hasAny == true }
}

/** The sets that a file with this mesh shows. A material that still shows what it came with gets layers of that. */
internal suspend fun ScenePaintLayers.setsForExport(mesh: Long): List<PaintSet> = doc.shownPaintSets(mesh).filter { set ->
    if (!hasLayers(set) && texturesOf(set)?.hasAny == true) ensureLayers(set)
    hasLayers(set)
}
