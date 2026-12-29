package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.SavedMaterial
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatBridge
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.meshMapKinds

/**
 * The materials that belong to one scene. A fill's material is copied here when it is linked, so the
 * scene keeps its own version whatever happens to the library.
 */
internal class SceneMaterials {
    /** [data] is null when this version cannot read [source]; the text is then saved back unchanged. */
    private class Entry(val name: String, val data: DittoMatData?, text: () -> String) {
        /** Written only when it is needed: a material can hold a file of several megabytes. */
        val source by lazy(text)

        /** A newer version took its place in a layer. It is kept for undoing, and not offered any more. */
        var isReplaced by mutableStateOf(false)
    }

    private val entries = mutableStateMapOf<String, Entry>()

    /** Counts edits to materials that fills may already show. */
    var revision = 0
        private set

    var unsaved by mutableStateOf(false)

    val available: List<DittoMatData> get() = entries.values.filterNot { it.isReplaced }.mapNotNull { it.data }

    /** The linked material, or null when neither this scene nor the library has it. */
    fun find(link: MaterialLink): DittoMatData? {
        val id = link.id ?: return DittoMatRegistry.findByName(link.name)
        val own = entries[id] ?: return DittoMatRegistry.findById(id)
        return own.data
    }

    fun nameOf(link: MaterialLink): String = find(link)?.name ?: link.name

    operator fun contains(id: String): Boolean = id in entries

    /** Copies the linked material into the scene, unless the scene already has its own version. */
    fun keep(link: MaterialLink?) {
        val id = link?.id ?: return
        if (id !in entries) DittoMatRegistry.findById(id)?.let(::put)
    }

    fun put(material: DittoMatData) {
        entries[material.id] = Entry(material.name, material) { material.toJson() }
    }

    /** Puts [next] in the place of [old], which only undoing brings back. */
    fun replace(old: DittoMatData, next: DittoMatData) {
        if (old.id !in entries) put(old)
        entries.getValue(old.id).isReplaced = true
        put(next)
    }

    fun update(material: DittoMatData) {
        if (material.id !in entries) return
        put(material)
        revision++
        unsaved = true
    }

    fun save(ids: Set<String>): List<SavedMaterial> = ids.sorted().mapNotNull { id ->
        entries[id]?.let { SavedMaterial(id, it.name, it.source) }
    }

    /**
     * Adds the materials of an opened scene. When this scene already has a different material under the
     * same id, the opened one gets a new id. Returns the id that each saved id has now.
     */
    fun restore(saved: List<SavedMaterial>): Map<String, String> = saved.associate { material ->
        val data = runCatching { DittoMatData.fromJson(material.source) }.getOrNull()?.copy(id = material.id)
        val entry = Entry(data?.name ?: material.name, data) { material.source }
        val current = entries[material.id]
        val same = current == null || (if (data != null) current.data == data else current.source == material.source)
        val placed = if (same) entry else data?.independentCopy().let { Entry(entry.name, it) { it?.toJson() ?: material.source } }
        val id = if (same) material.id else placed.data?.id ?: freeId(material.id)
        entries[id] = placed
        material.id to id
    }

    private fun freeId(id: String): String = generateSequence(2) { it + 1 }.map { "$id-$it" }.first { it !in entries }
}

internal fun FillLayerConfig.linkedTo(material: DittoMatData): FillLayerConfig =
    copy(materialPresetName = material.name, materialId = material.id)

internal fun DittoMatData.link(): MaterialLink = MaterialLink(id, name)

/** Changes which material a fill uses, as one undo step. Null goes back to a uniform color. */
internal fun ScenePaintLayers.setFillMaterial(layerId: Int, material: DittoMatData?) {
    val set = doc.activePaintSet ?: return
    val current = fillConfigs[set to layerId] ?: FillLayerConfig()
    val next = material?.let { fillConfigFromPreset(it, current) } ?: current.copy(materialPresetName = null, materialId = null)
    editLayer(set, LayerEdit.ConfigureFill(layerId, next, changeMaps = true), Ditto3dStrings.paintChangeMaterial())
}

/** Gives a fill its own copy of its material, so editing it no longer changes the other fills that shared it. */
internal fun ScenePaintLayers.makeFillMaterialIndependent(layerId: Int) {
    val set = doc.activePaintSet ?: return
    val current = fillConfigs[set to layerId] ?: return
    val source = current.materialLink?.let(materials::find) ?: return
    val copy = source.independentCopy(Ditto3dStrings.paintMaterialCopyName(source.name))
    materials.put(copy)
    val edit = LayerEdit.ConfigureFill(layerId, current.linkedTo(copy), changeMaps = true)
    editLayer(set, edit, Ditto3dStrings.paintMaterialIndependent())
}

/** Opens the active material in the material editor. Edits show live on every fill in the scene that links to it. */
internal fun ScenePaintLayers.openActiveMaterialInEditor() {
    val link = doc.state.activeMaterial
    val current = materials.find(link)
    if (current == null) {
        doc.notice(Ditto3dStrings.paintMaterialMissing(link.name))
        return
    }
    val sharedWithLibrary = DittoMatRegistry.findById(current.id) == current
    DittoMatBridge(doc.context).openMaterialEditor(current, inLibrary = sharedWithLibrary) { updated, _ -> applyMaterialEdit(updated) }
}

internal fun ScenePaintLayers.applyMaterialEdit(updated: DittoMatData) {
    materials.update(updated)
    if (doc.state.activeMaterial.id == updated.id) doc.state = doc.state.copy(activeMaterial = updated.link())
    if (doc.state.paintBrush.materialId == updated.id) {
        doc.state = doc.state.copy(paintBrush = doc.state.paintBrush.copy(materialPresetName = updated.name))
    }
    refreshLinkedFills { it == updated.id }
    doc.requestRender()
}

/** Evaluates the materials again that read the baked maps of a set, once those have changed. */
internal fun ScenePaintLayers.refreshMeshDrivenFills(set: PaintSet) = refreshLinkedFills(set) { id ->
    materials.find(MaterialLink(name = "", id = id))?.meshMapKinds.orEmpty().isNotEmpty()
}

/** Evaluates the materials of linked fills and masks again, on one mesh or on all of them. */
internal fun ScenePaintLayers.refreshLinkedFills(set: PaintSet? = null, linked: (String) -> Boolean = { true }) {
    val targets = fillConfigs.entries.filter { (key, config) ->
        (set == null || key.first == set) && config.materialId?.let { it in materials && linked(it) } == true
    }.map { it.key to it.value }
    val changed = targets.mapNotNull { (key, config) ->
        config.materialLink?.let(materials::find)?.let { key to config.linkedTo(it) }
    }.toMap()
    for ((target, edit) in refreshesBySet(changed)) {
        fills.show(target to LINKED_FILLS) { it + changed.filterKeys { key -> key.first == target } }
        updateLive(target, LINKED_FILLS, edit)
    }
    refreshMaskMaterials(set, linked)
}
