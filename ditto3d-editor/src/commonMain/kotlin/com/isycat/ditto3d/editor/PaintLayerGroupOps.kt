package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.SBS_EXTENSION
import com.isycat.dittomat.readSbsMaterial
import kotlinx.coroutines.launch
import toolkit.files.FilePath

/** Imports a `.dittomat`, `.sbs` or `.sbsar` into the Material Shelf and adds it as a Fill layer; `.mtlx` goes through MaterialX. */
internal fun ScenePaintLayers.pickAndImportMaterialFile() {
    doc.context.scope.launch {
        val chosen = Ditto3dHostHooks.onPickMaterialFile?.invoke() ?: return@launch
        if (chosen.isSubstance) return@launch addSubstanceMaterial(chosen)
        val bytes = readSceneFileBytes(doc.context, chosen)
        if (chosen.extension.equals(SBS_EXTENSION, ignoreCase = true)) return@launch addSbsMaterial(bytes, chosen)
        val text = bytes.decodeToString()
        if (chosen.name.lowercase().endsWith(".dittomat")) {
            val mat = runCatching { DittoMatData.fromJson(text) }.getOrElse {
                doc.noticeFailure(Ditto3dStrings.paintDecodeFailed(chosen.name))
                return@launch
            }
            val known = materials.find(mat.link()) ?: DittoMatRegistry.findById(mat.id)
            val imported = if (known == null || known == mat) mat else mat.independentCopy()
            DittoMatRegistry.register(imported)
            addMaterialLayer(imported)
        } else {
            val fill = readMaterialXFill(text)
            importMaterialXXml(fill.xml)
            if (fill.unreadTextures.isNotEmpty()) {
                doc.notice(Ditto3dStrings.paintImportMtlxTextures(name = chosen.name, channels = fill.unreadTextures.joinToString()))
            }
        }
    }
}

private suspend fun ScenePaintLayers.addSbsMaterial(bytes: ByteArray, file: FilePath) {
    val imported = try {
        readSbsMaterial(bytes, file.nameWithoutExtension)
    } catch (invalid: IllegalArgumentException) {
        doc.noticeFailure(invalid.message ?: Ditto3dStrings.paintDecodeFailed(file.name))
        return
    }
    DittoMatRegistry.register(imported.material)
    addMaterialLayer(imported.material)
    val changed = imported.notes.sumOf { it.count }
    if (changed > 0) doc.notice(Ditto3dStrings.paintImportSbsNotes(name = file.name, count = changed))
}

private const val PRESET_EMISSIVE_EPS = 0.001f

/** Builds a [FillLayerConfig] from a material preset, resetting any channels the preset leaves unused. */
internal fun fillConfigFromPreset(material: DittoMatData, previous: FillLayerConfig = FillLayerConfig()): FillLayerConfig {
    val flatLayers = material.layers.flatMap { layer -> layer.children.ifEmpty { listOf(layer) } }
    val visibleLayers = flatLayers.filter { it.visible }
    val first = visibleLayers.firstOrNull() ?: flatLayers.firstOrNull()
    val firstEmissive = visibleLayers.firstOrNull { it.enableEmissive && it.emissive > PRESET_EMISSIVE_EPS }
    return previous.copy(
        materialPresetName = material.name,
        materialId = material.id,
        baseR = first?.baseR ?: ScenePaintLayers.DEFAULT_BASE_R,
        baseG = first?.baseG ?: ScenePaintLayers.DEFAULT_BASE_G,
        baseB = first?.baseB ?: ScenePaintLayers.DEFAULT_BASE_B,
        metallic = first?.metallic ?: 0f,
        roughness = first?.roughness ?: ScenePaintLayers.DEFAULT_ROUGH,
        height = first?.height ?: 0f,
        opacity = first?.opacity ?: 1f,
        emissiveR = firstEmissive?.baseR ?: 0f,
        emissiveG = firstEmissive?.baseG ?: 0f,
        emissiveB = firstEmissive?.baseB ?: 0f,
        emissiveStrength = firstEmissive?.emissive ?: 0f,
    )
}

/** Adds a Fill layer driven by a Material Shelf material. */
internal fun ScenePaintLayers.addMaterialLayer(material: DittoMatData) {
    val fill = fillConfigFromPreset(material)
    val channels = layerChannels(material)
    val edit = if (channels == null) LayerEdit.Fill(fill) else LayerEdit.Smart(listOf(SmartLayer(material.name, fill, channels = channels)))
    editActive(edit, material.name)
}

/** Wraps every selected layer in one new group, as one undo step. */
internal fun ScenePaintLayers.groupSelectedLayers() {
    val set = doc.activePaintSet ?: return
    val chosen = doc.selectedPaintLayerIds.ifEmpty { setOfNotNull(doc.activePaintLayerId) }
    // What is in a chosen group comes along with it.
    val inside = chosen.flatMap { doc.materialLayers.withInside(it).drop(1) }.mapTo(HashSet()) { it.id }
    val ids = doc.materialLayers.map { it.id }.filter { it in chosen && it !in inside }
    if (ids.isEmpty()) return
    editStructure(set, Ditto3dStrings.paintAddGroup()) {
        val created = executeEdit(set, LayerEdit.AddGroup(Ditto3dStrings.paintGroupDefaultName(), passThrough = true))
        val groupId = created.id ?: return@editStructure null
        var last = executeEdit(set, LayerEdit.Place(groupId, ids.last(), above = true))
        for (id in ids) last = executeEdit(set, LayerEdit.MoveToGroup(id, groupId))
        last to groupId
    }
}

/** Puts what is in a group in its place and removes the group, as one undo step. */
internal fun ScenePaintLayers.ungroupLayer(groupId: Int) {
    val set = doc.activePaintSet ?: return
    val children = doc.materialLayers.filter { it.parentGroupId == groupId }.map { it.id }
    editStructure(set, Ditto3dStrings.paintUngroup()) {
        for (id in children) executeEdit(set, LayerEdit.Place(id, groupId, above = false))
        executeEdit(set, LayerEdit.Remove(groupId)) to children.lastOrNull()
    }
}

/** Makes several changes to the layers as one undo step. [change] returns what the last one left and the layer to select, alone or among [selected]. */
private fun ScenePaintLayers.editStructure(
    set: PaintSet,
    label: String,
    selected: Set<Int>? = null,
    change: suspend () -> Pair<LayerEditResult, Int?>?,
) {
    val scope = EditScope.paint(set)
    doc.history.edit(label, scope) {
        val (result, selectId) = change() ?: return@edit
        scope.layersChanged = true
        if (doc.activePaintSet == set) {
            doc.materialLayers = result.layers
            doc.heightStrength = result.heightStrength
            doc.activePaintLayerId = selectId ?: result.layers.lastOrNull()?.id
            doc.selectedPaintLayerIds = selected ?: setOfNotNull(doc.activePaintLayerId)
        }
        attachTexture(set, result.textures)
        fillDetail.refresh()
        doc.announce(label)
    }
}

/** The layer with this id and all that is in it, if it is a group. */
internal fun List<MaterialLayerItem>.withInside(layerId: Int): List<MaterialLayerItem> {
    val start = indexOfFirst { it.id == layerId }
    if (start < 0) return emptyList()
    return listOf(this[start]) + drop(start + 1).takeWhile { it.depth > this[start].depth }
}

internal val MaterialLayerItem.isGroup: Boolean get() = kind == "Group"

/** The ids of the layers as they are listed: the top one first, and each group over what is in it, unless it is [folded]. */
internal fun List<MaterialLayerItem>.topDown(folded: Set<Int> = emptySet()): List<Int> {
    val inside = asReversed().groupBy { it.parentGroupId }
    fun listed(group: Int): List<Int> = inside[group].orEmpty().flatMap { layer ->
        listOf(layer.id) + if (layer.isGroup && layer.id !in folded) listed(layer.id) else emptyList()
    }
    return listed(0)
}

/** Whether the layers [moved] can go to [to]: a layer takes others in only if it is a group, and none goes into itself. */
internal fun List<MaterialLayerItem>.canPlace(moved: List<Int>, to: Drop<Int>): Boolean {
    val target = firstOrNull { it.id == to.at } ?: return false
    return (to.where != Drop.Where.Into || target.isGroup) && moved.none { id -> target in withInside(id) }
}

/** Puts the layers [moved], the top one first, where they were let go in the list, as one undo step. */
internal fun ScenePaintLayers.placeLayers(moved: List<Int>, to: Drop<Int>) {
    val set = doc.activePaintSet ?: return
    val layers = doc.materialLayers
    if (!layers.canPlace(moved, to)) return
    // What is in a moved group comes along with it.
    val inside = moved.flatMap { layers.withInside(it).drop(1) }.mapTo(HashSet()) { it.id }
    val own = moved.filter { it !in inside }
    val active = doc.activePaintLayerId?.takeIf { it in moved } ?: own.firstOrNull() ?: return
    editStructure(set, Ditto3dStrings.paintMoveLayer(), moved.toSet()) {
        var last: LayerEditResult? = null
        when (to.where) {
            Drop.Where.Into -> for (id in own.asReversed()) last = executeEdit(set, LayerEdit.MoveToGroup(id, to.at))
            Drop.Where.Before -> own.asReversed().fold(to.at) { beside, id ->
                last = executeEdit(set, LayerEdit.Place(id, beside, above = true))
                id
            }
            Drop.Where.After -> own.fold(to.at) { beside, id ->
                last = executeEdit(set, LayerEdit.Place(id, beside, above = false))
                id
            }
        }
        last?.let { it to active }
    }
}
