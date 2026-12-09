package com.isycat.dittomat

import androidx.compose.runtime.mutableStateListOf
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.editormodule.extension.DocumentContext
import toolkit.files.FilePath
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared integration bridge between `ditto3D`'s Paint mode and the standalone `:dittomat-editor`
 * Substance-style material editor (`.dittomat`).
 *
 * Enables seamless material selection, one-click "Edit Material" tab opening with live sync back
 * to painted 3D meshes, and exporting Smart Groups as new reusable `.dittomat` materials.
 */
class DittoMatBridge(private val context: DocumentContext) {
    fun presets(): List<DittoMatData> = DittoMatRegistry.library.toList()

    fun findByName(name: String): DittoMatData = DittoMatRegistry.findByName(name)

    fun evaluateTextures(material: DittoMatData): PbrTextureSet = DittoMatEvaluator.evaluate(material)

    fun openMaterialEditor(material: DittoMatData, onUpdated: (DittoMatData, PbrTextureSet) -> Unit = { _, _ -> }): DittoMatDocument {
        val doc = DittoMatDocument(
            context = context,
            initialFile = FilePath.of("${sanitizeFileName(material.name)}.dittomat"),
            isUntitled = true,
            initialData = material,
            onLiveChanged = onUpdated,
        )
        DittoMatRegistry.register(material)
        DittoMatHostHooks.onOpenDocument?.invoke(doc)
        return doc
    }

    fun exportSmartGroup(
        groupName: String,
        layers: List<MatLayer>,
        onUpdated: (DittoMatData, PbrTextureSet) -> Unit = { _, _ -> },
    ): DittoMatDocument {
        val exported = DittoMatData(name = groupName, layers = layers).asSmartGroupMaterial(groupName)
        return openMaterialEditor(exported, onUpdated)
    }

    private fun sanitizeFileName(raw: String): String = raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "Material" }
}

/**
 * Process-wide reactive library of `.dittomat` materials shared between Paint mode and open
 * material editor tabs.
 */
object DittoMatRegistry {
    val library = mutableStateListOf<DittoMatData>().apply {
        addAll(DittoMatData.defaultPresets())
    }

    private val textureCache = ConcurrentHashMap<String, PbrTextureSet>()

    fun findByName(name: String): DittoMatData = library.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: library.first()

    fun register(material: DittoMatData) {
        val idx = library.indexOfFirst { it.name.equals(material.name, ignoreCase = true) }
        if (idx >= 0) library[idx] = material else library.add(material)
        textureCache[material.name.lowercase()] = DittoMatEvaluator.evaluate(material)
    }

    fun cachedTextures(material: DittoMatData): PbrTextureSet =
        textureCache.computeIfAbsent(material.name.lowercase()) { DittoMatEvaluator.evaluate(material) }
}

/**
 * Optional host hook wired by `ditto3d-app` / `dittoCAD` / `moonshine` so opening a `.dittomat`
 * tab from `ditto3D`'s Paint mode immediately displays the tab in the host window.
 */
object DittoMatHostHooks {
    var onOpenDocument: ((DittoMatDocument) -> Unit)? = null
}
