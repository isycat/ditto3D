package com.isycat.dittomat

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class MatLayerKind {
    Fill,
    Paint,
    Adjustment,
    Mask,
    Generator,
    SmartGroup,
}

@Serializable
enum class MatGeneratorKind {
    None,
    Noise,
    EdgeWear,
    Stripes,
    Checker,
}

@Serializable
data class MatLayer(
    val id: String,
    val name: String,
    val kind: MatLayerKind,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val baseR: Float = DEFAULT_BASE_R,
    val baseG: Float = DEFAULT_BASE_G,
    val baseB: Float = DEFAULT_BASE_B,
    val roughness: Float = DEFAULT_ROUGHNESS,
    val metallic: Float = 0f,
    val height: Float = 0f,
    val emissive: Float = 0f,
    val generator: MatGeneratorKind = MatGeneratorKind.None,
    val scale: Float = DEFAULT_SCALE,
    val children: List<MatLayer> = emptyList(),
) {
    companion object {
        private const val DEFAULT_BASE_R = 0.72f
        private const val DEFAULT_BASE_G = 0.68f
        private const val DEFAULT_BASE_B = 0.78f
        private const val DEFAULT_ROUGHNESS = 0.45f
        private const val DEFAULT_SCALE = 6f
    }
}

/**
 * Substance-style `.dittomat` material document storing an ordered stack of non-destructive PBR
 * layers and reusable Smart Groups.
 */
@Serializable
data class DittoMatData(val name: String, val layers: List<MatLayer>, val version: Int = CURRENT_VERSION) {
    fun toJson(): String = JSON.encodeToString(this)

    fun extractSmartGroup(groupId: String, exportName: String? = null): DittoMatData? {
        val group = layers.firstOrNull { it.id == groupId && it.kind == MatLayerKind.SmartGroup } ?: return null
        val exportedLayers = group.children.ifEmpty { listOf(group.copy(kind = MatLayerKind.Fill)) }
        return DittoMatData(
            name = exportName?.takeIf { it.isNotBlank() } ?: group.name,
            layers = exportedLayers,
        )
    }

    fun asSmartGroupMaterial(groupName: String): DittoMatData = DittoMatData(
        name = groupName,
        layers = listOf(
            MatLayer(
                id = "sg-${groupName.lowercase().replace(' ', '-')}",
                name = groupName,
                kind = MatLayerKind.SmartGroup,
                children = layers,
            ),
        ),
    )

    companion object {
        const val CURRENT_VERSION: Int = 1
        private val JSON = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(text: String): DittoMatData = JSON.decodeFromString(text)

        fun defaultPresets(): List<DittoMatData> = listOf(
            studioClayPreset(),
            brushedCopperPreset(),
            agedOakPreset(),
            glazedCeramicPreset(),
        )

        private fun studioClayPreset(): DittoMatData = DittoMatData(
            name = "Studio Clay",
            layers = listOf(
                MatLayer(
                    id = "clay-base",
                    name = "Sculpt Clay Base",
                    kind = MatLayerKind.Fill,
                    baseR = 0.76f,
                    baseG = 0.62f,
                    baseB = 0.54f,
                    roughness = 0.56f,
                ),
                MatLayer(
                    id = "clay-grain",
                    name = "Fine Surface Grain",
                    kind = MatLayerKind.Generator,
                    opacity = 0.18f,
                    baseR = 0.62f,
                    baseG = 0.50f,
                    baseB = 0.44f,
                    roughness = 0.78f,
                    generator = MatGeneratorKind.Noise,
                    scale = 14f,
                ),
            ),
        )

        private fun brushedCopperPreset(): DittoMatData = DittoMatData(
            name = "Brushed Copper",
            layers = listOf(
                MatLayer(
                    id = "copper-group",
                    name = "Oxidized Copper Smart Group",
                    kind = MatLayerKind.SmartGroup,
                    children = listOf(
                        MatLayer(
                            id = "copper-base",
                            name = "Raw Copper",
                            kind = MatLayerKind.Fill,
                            baseR = 0.85f,
                            baseG = 0.50f,
                            baseB = 0.36f,
                            roughness = 0.28f,
                            metallic = 0.95f,
                        ),
                        MatLayer(
                            id = "copper-patina",
                            name = "Patina Edge Wear",
                            kind = MatLayerKind.Generator,
                            opacity = 0.38f,
                            baseR = 0.34f,
                            baseG = 0.64f,
                            baseB = 0.56f,
                            roughness = 0.72f,
                            metallic = 0.12f,
                            generator = MatGeneratorKind.EdgeWear,
                            scale = 7f,
                        ),
                    ),
                ),
            ),
        )

        private fun agedOakPreset(): DittoMatData = DittoMatData(
            name = "Aged Oak",
            layers = listOf(
                MatLayer(
                    id = "oak-base",
                    name = "Heartwood Fill",
                    kind = MatLayerKind.Fill,
                    baseR = 0.44f,
                    baseG = 0.29f,
                    baseB = 0.19f,
                    roughness = 0.64f,
                ),
                MatLayer(
                    id = "oak-rings",
                    name = "Wood Grain",
                    kind = MatLayerKind.Generator,
                    opacity = 0.36f,
                    baseR = 0.26f,
                    baseG = 0.16f,
                    baseB = 0.10f,
                    roughness = 0.80f,
                    generator = MatGeneratorKind.Stripes,
                    scale = 12f,
                ),
            ),
        )

        private fun glazedCeramicPreset(): DittoMatData = DittoMatData(
            name = "Glazed Ceramic",
            layers = listOf(
                MatLayer(
                    id = "cer-base",
                    name = "Porcelain Glaze",
                    kind = MatLayerKind.Fill,
                    baseR = 0.88f,
                    baseG = 0.86f,
                    baseB = 0.92f,
                    roughness = 0.16f,
                ),
                MatLayer(
                    id = "cer-trim",
                    name = "Lavender Pattern",
                    kind = MatLayerKind.Generator,
                    opacity = 0.32f,
                    baseR = 0.56f,
                    baseG = 0.52f,
                    baseB = 0.96f,
                    roughness = 0.22f,
                    generator = MatGeneratorKind.Checker,
                    scale = 8f,
                ),
            ),
        )
    }
}
