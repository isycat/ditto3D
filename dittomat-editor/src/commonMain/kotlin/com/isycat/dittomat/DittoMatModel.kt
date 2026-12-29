@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlin.uuid.Uuid

@Serializable
enum class MatAlignment {
    BrushAligned,
    ModelAligned,
    WorldAligned,
    Uv,
    ;

    val code: Int get() = ordinal
}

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
enum class MatBlendMode {
    Normal,
    Multiply,
    Screen,
    Overlay,
    SoftLight,
    Add,
    Max,
    Min,
}

@Serializable
enum class MatMaskKind {
    None,
    Curvature,
    AmbientOcclusion,
    Noise,
    Gradient,
}

@Serializable
enum class MatGeneratorKind {
    None,
    Noise,
    Fbm,
    Voronoi,
    EdgeWear,
    DirtCavity,
    Stripes,
    Bricks,
    Checker,
}

@Serializable
data class CustomChannelDef(val name: String, val defaultValue: Float = 0f)

@Serializable
data class MatLayer(
    val id: String,
    val name: String,
    val kind: MatLayerKind,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blendMode: MatBlendMode = MatBlendMode.Normal,
    val baseR: Float = DEFAULT_BASE_R,
    val baseG: Float = DEFAULT_BASE_G,
    val baseB: Float = DEFAULT_BASE_B,
    val roughness: Float = DEFAULT_ROUGHNESS,
    val metallic: Float = 0f,
    val height: Float = 0f,
    val emissive: Float = 0f,
    val enableBaseColor: Boolean = true,
    val enableRoughness: Boolean = true,
    val enableMetallic: Boolean = true,
    val enableHeight: Boolean = true,
    val enableEmissive: Boolean = true,
    val generator: MatGeneratorKind = MatGeneratorKind.None,
    val scale: Float = DEFAULT_SCALE,
    val maskKind: MatMaskKind = MatMaskKind.None,
    val maskBalance: Float = 0.5f,
    val maskContrast: Float = 0.6f,
    val maskInvert: Boolean = false,
    val customValues: Map<String, Float> = emptyMap(),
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
 * Substance-grade `.dittomat` material document storing an ordered stack of non-destructive PBR
 * layers, blend modes, procedural masks/generators, user-defined custom channels, and Smart Groups.
 */
@Serializable
data class DittoMatData(
    val name: String,
    val layers: List<MatLayer>,
    val customChannels: List<CustomChannelDef> = listOf(
        CustomChannelDef("Coat", 0f),
        CustomChannelDef("Subsurface", 0f),
        CustomChannelDef("Sheen", 0f),
    ),
    val alignment: MatAlignment = MatAlignment.ModelAligned,
    val useGraph: Boolean = false,
    val graph: DittoMatGraphData? = null,
    /** Node settings that the artist saved for reuse in this material. */
    val nodePresets: List<MatNodePreset> = emptyList(),
    /** The `.sbsar` graph that the material shows. The one layer then only tells its color. */
    val substance: SubstanceSource? = null,
    val version: Int = CURRENT_VERSION,
    /** Identifies the material across renames, files and scenes. Two materials may share a name but never an id. */
    val id: String = newMaterialId(),
) {
    fun toJson(): String = JSON.encodeToString(this)

    /** The same material under a new id, so later edits to either one leave the other alone. */
    fun independentCopy(name: String = this.name): DittoMatData = copy(name = name, id = newMaterialId())

    fun extractSmartGroup(groupId: String, exportName: String? = null): DittoMatData? {
        val group = layers.firstOrNull { it.id == groupId && it.kind == MatLayerKind.SmartGroup } ?: return null
        val exportedLayers = group.children.ifEmpty { listOf(group.copy(kind = MatLayerKind.Fill)) }
        return DittoMatData(
            name = exportName?.takeIf { it.isNotBlank() } ?: group.name,
            layers = exportedLayers,
            customChannels = customChannels,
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
        customChannels = customChannels,
    )

    companion object {
        const val CURRENT_VERSION: Int = 2
        private const val GLAZE_COAT = 0.85f
        private const val CARBON_COAT = 0.7f
        private val JSON = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /**
         * Reads a `.dittomat`. Throws when the text is not a material or comes from a newer version,
         * whose settings would be lost on the next save.
         */
        fun fromJson(text: String): DittoMatData {
            val root = JSON.parseToJsonElement(text).jsonObject
            val data = JSON.decodeFromJsonElement<DittoMatData>(root)
            require(data.version <= CURRENT_VERSION) { "Material version ${data.version} is newer than $CURRENT_VERSION" }
            val savedId = (root["id"] as? JsonPrimitive)?.contentOrNull
            return if (savedId.isNullOrBlank()) data.copy(id = idForUnmarkedFile(text)) else data
        }

        private fun newMaterialId(): String = Uuid.random().toString()

        /** Files saved before materials had ids get one from their content, so reopening the same file finds the same material. */
        private fun idForUnmarkedFile(text: String): String {
            var hash = FNV_OFFSET
            for (byte in text.encodeToByteArray()) hash = (hash xor byte.toUByte().toULong()) * FNV_PRIME
            return "file-${hash.toString(HEX)}"
        }

        private const val FNV_OFFSET = 14695981039346656037uL
        private const val FNV_PRIME = 1099511628211uL
        private const val HEX = 16

        private fun presetId(name: String): String = "preset-${name.lowercase().replace(' ', '-')}"

        fun defaultPresets(): List<DittoMatData> = listOf(
            studioClayPreset(),
            brushedCopperPreset(),
            agedOakPreset(),
            glazedCeramicPreset(),
            brushedAluminumPreset(),
            rawLeatherPreset(),
            mattePolymerPreset(),
            carbonWeavePreset(),
        ).plus(DittoMatExtraPresets.all()).map { it.copy(id = presetId(it.name)) }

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
                    opacity = 0.22f,
                    baseR = 0.62f,
                    baseG = 0.50f,
                    baseB = 0.44f,
                    roughness = 0.78f,
                    height = 0.25f,
                    generator = MatGeneratorKind.Fbm,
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
                            opacity = 0.42f,
                            baseR = 0.34f,
                            baseG = 0.64f,
                            baseB = 0.56f,
                            roughness = 0.72f,
                            metallic = 0.12f,
                            height = 0.24f,
                            generator = MatGeneratorKind.EdgeWear,
                            maskKind = MatMaskKind.Curvature,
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
                    opacity = 0.62f,
                    blendMode = MatBlendMode.Multiply,
                    baseR = 0.48f,
                    baseG = 0.34f,
                    baseB = 0.22f,
                    roughness = 0.82f,
                    height = 0.52f,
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
                    customValues = mapOf("Coat" to GLAZE_COAT),
                ),
                MatLayer(
                    id = "cer-trim",
                    name = "Lavender Pattern",
                    kind = MatLayerKind.Generator,
                    opacity = 0.34f,
                    baseR = 0.74f,
                    baseG = 0.69f,
                    baseB = 0.95f,
                    roughness = 0.22f,
                    height = 0.48f,
                    generator = MatGeneratorKind.Bricks,
                    scale = 8f,
                ),
            ),
        )

        private fun brushedAluminumPreset(): DittoMatData = DittoMatData(
            name = "Brushed Aluminum",
            layers = listOf(
                MatLayer(
                    id = "alu-base",
                    name = "Machined Alloy",
                    kind = MatLayerKind.Fill,
                    baseR = 0.80f,
                    baseG = 0.82f,
                    baseB = 0.85f,
                    roughness = 0.24f,
                    metallic = 0.96f,
                ),
                MatLayer(
                    id = "alu-brush",
                    name = "Anisotropic Grain",
                    kind = MatLayerKind.Generator,
                    opacity = 0.28f,
                    baseR = 0.72f,
                    baseG = 0.74f,
                    baseB = 0.78f,
                    roughness = 0.38f,
                    metallic = 0.92f,
                    height = 0.16f,
                    generator = MatGeneratorKind.Stripes,
                    scale = 28f,
                ),
            ),
        )

        private fun rawLeatherPreset(): DittoMatData = DittoMatData(
            name = "Raw Leather",
            layers = listOf(
                MatLayer(
                    id = "lea-base",
                    name = "Saddle Hide",
                    kind = MatLayerKind.Fill,
                    baseR = 0.36f,
                    baseG = 0.21f,
                    baseB = 0.14f,
                    roughness = 0.62f,
                ),
                MatLayer(
                    id = "lea-pores",
                    name = "Cell Grain",
                    kind = MatLayerKind.Generator,
                    opacity = 0.35f,
                    baseR = 0.28f,
                    baseG = 0.16f,
                    baseB = 0.10f,
                    roughness = 0.78f,
                    height = 0.32f,
                    generator = MatGeneratorKind.Voronoi,
                    scale = 18f,
                ),
            ),
        )

        private fun mattePolymerPreset(): DittoMatData = DittoMatData(
            name = "Matte Polymer",
            layers = listOf(
                MatLayer(
                    id = "poly-base",
                    name = "Soft-Touch Shell",
                    kind = MatLayerKind.Fill,
                    baseR = 0.22f,
                    baseG = 0.23f,
                    baseB = 0.28f,
                    roughness = 0.74f,
                ),
                MatLayer(
                    id = "poly-micro",
                    name = "Micro Speckle",
                    kind = MatLayerKind.Generator,
                    opacity = 0.16f,
                    baseR = 0.27f,
                    baseG = 0.28f,
                    baseB = 0.33f,
                    roughness = 0.85f,
                    generator = MatGeneratorKind.Fbm,
                    scale = 24f,
                ),
            ),
        )

        private fun carbonWeavePreset(): DittoMatData = DittoMatData(
            name = "Carbon Weave",
            layers = listOf(
                MatLayer(
                    id = "cf-base",
                    name = "Carbon Matrix",
                    kind = MatLayerKind.Fill,
                    baseR = 0.12f,
                    baseG = 0.13f,
                    baseB = 0.15f,
                    roughness = 0.28f,
                    metallic = 0.25f,
                    customValues = mapOf("Coat" to CARBON_COAT),
                ),
                MatLayer(
                    id = "cf-weave",
                    name = "Twill Pattern",
                    kind = MatLayerKind.Generator,
                    opacity = 0.62f,
                    baseR = 0.28f,
                    baseG = 0.29f,
                    baseB = 0.34f,
                    roughness = 0.38f,
                    height = 0.44f,
                    generator = MatGeneratorKind.Checker,
                    scale = 16f,
                ),
            ),
        )
    }
}
