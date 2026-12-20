package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import kotlinx.coroutines.launch

/** Imports a `.dittomat` (native) into the Material Shelf and adds it as a Fill layer; `.mtlx` goes through MaterialX. */
internal fun ScenePaintLayers.pickAndImportMaterialFile() {
    doc.context.scope.launch {
        val chosen = Ditto3dHostHooks.onPickMaterialFile?.invoke() ?: return@launch
        val text = readSceneFileBytes(doc.context, chosen).decodeToString()
        if (chosen.name.lowercase().endsWith(".dittomat")) {
            val mat = runCatching { DittoMatData.fromJson(text) }.getOrElse {
                doc.announce(Ditto3dStrings.paintDecodeFailed(chosen.name))
                return@launch
            }
            DittoMatRegistry.register(mat)
            addMaterialLayer(mat.name)
        } else {
            importMaterialXXml(text)
        }
    }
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

/** Adds a Fill layer driven by the named Material Shelf material. */
internal fun ScenePaintLayers.addMaterialLayer(materialName: String) {
    val mat = DittoMatRegistry.findByName(materialName)
    editActive(LayerEdit.Fill(fillConfigFromPreset(mat)), mat.name)
}

/** Wraps every selected layer in one new group, as one undo step. */
internal fun ScenePaintLayers.groupSelectedLayers() {
    val meshId = doc.state.activeObjectId ?: return
    val ids = doc.selectedPaintLayerIds.ifEmpty { setOfNotNull(doc.activePaintLayerId) }
    if (ids.isEmpty()) return
    doc.context.scope.launch {
        val created = executeEdit(meshId, LayerEdit.AddGroup(Ditto3dStrings.paintGroupDefaultName(), passThrough = true), saveUndo = true)
        val groupId = created.id ?: return@launch
        var last = created
        for (id in ids) last = executeEdit(meshId, LayerEdit.MoveToGroup(id, groupId), saveUndo = false)
        finishStructuralEdit(meshId, last, Ditto3dStrings.paintAddGroup(), selectId = groupId)
    }
}

/** Moves a group's children to the root and removes the group, as one undo step. */
internal fun ScenePaintLayers.ungroupLayer(groupId: Int) {
    val meshId = doc.state.activeObjectId ?: return
    val children = doc.materialLayers.filter { it.parentGroupId == groupId }.map { it.id }
    doc.context.scope.launch {
        children.forEachIndexed { idx, id -> executeEdit(meshId, LayerEdit.MoveToGroup(id, 0), saveUndo = idx == 0) }
        val result = executeEdit(meshId, LayerEdit.Remove(groupId), saveUndo = children.isEmpty())
        finishStructuralEdit(meshId, result, "Ungroup", selectId = children.firstOrNull())
    }
}

private fun ScenePaintLayers.finishStructuralEdit(meshId: Long, result: LayerEditResult, label: String, selectId: Int?) {
    if (doc.state.activeObjectId == meshId) {
        doc.materialLayers = result.layers
        doc.activePaintLayerId = selectId ?: result.layers.lastOrNull()?.id
        doc.selectedPaintLayerIds = setOfNotNull(doc.activePaintLayerId)
    }
    attachTexture(meshId, result.textures)
    recordPaintEdit(meshId, label)
    doc.announce(label)
}
