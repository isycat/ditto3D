package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Mask effects kept under a name, to use on any layer, with the materials that they read. */
@Serializable
data class SmartMask(val name: String, val effects: List<MaskEffect>, val materials: List<SavedMaterial> = emptyList())

/** A fill layer of a smart material, with everything that makes it follow the mesh it is put on. */
@Serializable
data class SmartLayer(
    val name: String,
    val fill: FillLayerConfig,
    val effects: List<MaskEffect> = emptyList(),
    val opacity: Float = 1f,
    val blend: PaintBlendMode = PaintBlendMode.Normal,
    val channels: Int? = null,
    val anchor: String? = null,
    val filters: List<LayerFilter> = emptyList(),
)

/** A group of fill layers kept under a name, from the bottom up, with the materials that they link to. */
@Serializable
data class SmartMaterial(val name: String, val layers: List<SmartLayer>, val materials: List<SavedMaterial> = emptyList())

/** The smart masks and smart materials that someone saved. */
@Serializable
data class SmartLibrary(val masks: List<SmartMask> = emptyList(), val materials: List<SmartMaterial> = emptyList()) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): SmartLibrary = json.decodeFromString(text)
    }
}
