package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.RemeshOutcome
import com.isycat.ditto3d.kernel.RemeshReport
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Rebuilds a mesh as even quads about [voxel] long. Its paint moves to the new surface in the same undo step. A remesh that would
 * lose the paint is not done, and the user is told why.
 */
internal fun Ditto3dDocument.voxelRemesh(id: Long, label: String, voxel: Float, smoothPasses: Int) {
    val remesh = voxelRemeshing(id, label, voxel, smoothPasses)
    history.edit(label, remesh.scope) { remesh.change()?.let(::announce) }
}

internal fun Ditto3dDocument.voxelRemeshing(id: Long, label: String, voxel: Float, smoothPasses: Int): OperationResult {
    // Textures that came with a model become a layer first, or there would be nothing to move.
    val scope = EditScope(meshes = listOf(id), repainted = listOf(id))
    return OperationResult(label, scope) {
        announceRunning(Ditto3dStrings.remeshRunning())
        val sets = paint.setsOf(id)
        val before = sets.associateWith { paint.peekLayers(it) }
        val remesh = paint.remesh(id, sets, voxel, smoothPasses)
        if (remesh.report.outcome == RemeshOutcome.Done) {
            showRemesh(id, remesh.textures, before)
            announcement = null
            label
        } else {
            notice(remesh.report.message(label))
            null
        }
    }
}

private suspend fun Ditto3dDocument.showRemesh(
    id: Long,
    textures: Map<PaintSet, PbrTextureSet>,
    before: Map<PaintSet, List<MaterialLayerItem>>,
) {
    for ((set, layers) in before) {
        // The pictures that a model came with don't fit the new UVs. They have become layers.
        paint.restingTextures.remove(set)
        textures[set]?.let { paint.attachTexture(set, it) }
        paint.settleFillsAfterRemesh(set)
        paint.settleMasksAfterRemesh(set, layers)
    }
    if (before.isNotEmpty()) syncPaintLayers()
    refreshGeometryAfterEdit(id)
}

/**
 * Applies [applied], the modifier at [index] or all of them, and takes what [change] leaves out off the list. The paint moves along
 * when there is a Voxel Remesh among them, or nothing is applied and the user is told why.
 */
internal fun Ditto3dDocument.applyModifiersWithPaint(
    id: Long,
    label: String,
    index: Int?,
    change: (List<ObjectModifierItem>) -> List<ObjectModifierItem>,
) {
    val edit = Any()
    val changeAll = { all: Map<Long, List<ObjectModifierItem>> -> all + (id to change(all[id].orEmpty())) }
    history.modifiers.show(edit, changeAll)
    context.scope.launch {
        var message = label
        try {
            history.run(label, EditScope(meshes = listOf(id), repainted = listOf(id))) {
                announceRunning(Ditto3dStrings.remeshRunning())
                val sets = paint.setsOf(id)
                val before = sets.associateWith { paint.peekLayers(it) }
                val applied = paint.applyModifiers(id, sets, index)
                message = applied.report.message(label)
                if (applied.report.outcome == RemeshOutcome.Done) {
                    history.modifiers.change(changeAll)
                    showRemesh(id, applied.textures, before)
                }
            }
        } finally {
            history.modifiers.done(edit)
        }
        if (message == label) announce(message) else notice(message)
    }
}

internal fun SceneEditorDocument.isTextured(id: Long): Boolean = texturesByMesh[id].orEmpty().any { it.hasAny }

/**
 * The kernel draws the maps of every fill that follows the UVs into the new layout, which leaves nothing of their tiling and turn.
 * A fill with a material gets it back as it is set, so that it can still be adjusted. Any other keeps the redrawn maps.
 */
private suspend fun ScenePaintLayers.settleFillsAfterRemesh(set: PaintSet) {
    val placedByUvs = fills.now.filter { (key, config) -> key.first == set && config.projection == FillProjectionKind.Uv }
    for ((key, config) in placedByUvs) {
        if (config.materialLink?.let(materials::find) != null) {
            runEdit(set, LayerEdit.ConfigureFill(key.second, config, changeMaps = true))
        } else {
            fills.change { it + (key to config.unplaced()) }
        }
    }
}

/**
 * After a change of the UVs, evaluates the materials that read the baked maps of the set, and those that lie on its UVs as they are:
 * the kernel has drawn their maps into the new layout.
 */
internal suspend fun ScenePaintLayers.evaluateFillsForNewUvs(set: PaintSet) {
    val links = fills.now.filterKeys { it.first == set }.mapNotNull { (key, config) ->
        val link = config.materialLink
        val material = link?.let(materials::find) ?: return@mapNotNull null
        val redrawn = config.projection == FillProjectionKind.Uv && config == config.unplaced()
        if (redrawn || material.meshMapKinds.isNotEmpty()) key.second to link else null
    }
    val masks = maskMaterialsForNewUvs(set)
    if (links.isNotEmpty() || masks.isNotEmpty()) runEdit(set, LayerEdit.RefreshFillMaps(links.toMap(), masks))
}

private fun FillLayerConfig.unplaced() = copy(tiling = 1f, offsetU = 0f, offsetV = 0f, rotationDeg = 0f, tileEdgeBlend = 0f)

private fun RemeshReport.message(done: String): String = when (outcome) {
    RemeshOutcome.Done -> done
    RemeshOutcome.TooFine -> Ditto3dStrings.remeshTooFine(size = roundedUp(fittingVoxel))
    RemeshOutcome.PaintCannotFollow -> Ditto3dStrings.remeshPaintTiles()
    RemeshOutcome.Failed -> Ditto3dStrings.remeshFailed()
}

/** Three decimals, as the size field shows, and never less than [size]. */
private fun roundedUp(size: Float): String {
    val thousandths = ceil(size * THOUSAND).toInt()
    return "${thousandths / THOUSAND}.${(thousandths % THOUSAND).toString().padStart(DECIMALS, '0')}"
}

private const val THOUSAND = 1000
private const val DECIMALS = 3
