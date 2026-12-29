package com.isycat.ditto3d.core.substance

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** What a `.sbsar` file says about its graphs, as the reader in `substance/importer` tells it. */
@Serializable
data class SubstanceDescription(val graphs: List<SubstanceGraph>)

@Serializable
data class SubstanceGraph(
    val label: String = "",
    val description: String = "",
    val category: String = "",
    val keywords: String = "",
    val author: String = "",
    /** The setting for the picture that a filter changes, if the file names one. */
    val mainInput: String = "",
    val settings: List<SubstanceSetting> = emptyList(),
    val presets: List<SubstancePreset> = emptyList(),
    val outputs: List<SubstanceOutput> = emptyList(),
) {
    /** The picture that this graph changes, if it is a filter. */
    val filtered: SubstanceSetting?
        get() = settings.firstOrNull { it.id == mainInput && it.kind == SubstanceSettingKind.Picture }
}

@Serializable
data class SubstanceSetting(
    val id: String,
    val label: String = id,
    val group: String = "",
    val description: String = "",
    val kind: SubstanceSettingKind,
    /** One to four numbers. Empty for a text or a picture. */
    val default: List<Float> = emptyList(),
    val defaultText: String = "",
    val min: List<Float> = emptyList(),
    val max: List<Float> = emptyList(),
    val step: Float? = null,
    /** Values outside [min] to [max] are not allowed. */
    val clamp: Boolean = false,
    val choices: List<SubstanceChoice> = emptyList(),
    /** The setting shows only while this expression on other settings holds. Empty: always. */
    val visibleIf: String = "",
    /** A picture setting that takes a gray picture. */
    val gray: Boolean = false,
) {
    /** The size and the random seed are for the program that shows the graph. */
    val isSystem: Boolean get() = id.startsWith("$")
}

@Serializable
enum class SubstanceSettingKind {
    @SerialName("float")
    Float,

    @SerialName("int")
    Int,

    @SerialName("switch")
    Switch,

    @SerialName("choice")
    Choice,

    @SerialName("color")
    Color,

    @SerialName("angle")
    Angle,

    @SerialName("text")
    Text,

    @SerialName("picture")
    Picture,
}

@Serializable
data class SubstanceChoice(val value: Int, val label: String)

/** [values] holds pairs of a setting's id with its numbers or its text. */
@Serializable
data class SubstancePreset(val label: String, private val values: List<JsonArray> = emptyList()) {
    val numbers: Map<String, List<Float>>
        get() = pairs { value -> (value as? JsonArray)?.map { it.jsonPrimitive.float } }

    val texts: Map<String, String>
        get() = pairs { value -> (value as? JsonPrimitive)?.content }

    private fun <T : Any> pairs(read: (JsonElement) -> T?): Map<String, T> = values.mapNotNull { pair ->
        read(pair.jsonArray[1])?.let { pair.jsonArray[0].jsonPrimitive.content to it }
    }.toMap()
}

@Serializable
data class SubstanceOutput(
    val id: String,
    val label: String = id,
    /** What the output is for, such as `baseColor`. Empty when only the names tell it. */
    val usages: List<String> = emptyList(),
    val colorSpace: String = "",
    val channels: Int = 1,
)
