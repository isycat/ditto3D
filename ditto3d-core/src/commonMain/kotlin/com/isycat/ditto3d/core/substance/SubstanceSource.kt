package com.isycat.ditto3d.core.substance

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.io.encoding.Base64

/** A graph of a `.sbsar` file with its settings. Only those that differ from the file's own are here, by their ids. */
@Serializable
data class SubstanceSource(
    val file: SubstanceFile,
    val graph: Int = 0,
    val numbers: Map<String, List<Float>> = emptyMap(),
    val texts: Map<String, String> = emptyMap(),
    val pictures: Map<String, SubstancePicture> = emptyMap(),
) {
    fun numbersOf(setting: SubstanceSetting): List<Float> = numbers[setting.id] ?: setting.default

    fun textOf(setting: SubstanceSetting): String = texts[setting.id] ?: setting.defaultText

    fun with(setting: SubstanceSetting, value: List<Float>): SubstanceSource =
        copy(numbers = if (value == setting.default) numbers - setting.id else numbers + (setting.id to value))

    fun with(setting: SubstanceSetting, value: String): SubstanceSource =
        copy(texts = if (value == setting.defaultText) texts - setting.id else texts + (setting.id to value))

    fun with(setting: SubstanceSetting, value: SubstancePicture?): SubstanceSource =
        copy(pictures = if (value == null) pictures - setting.id else pictures + (setting.id to value))

    /** The file's own settings with those of [preset]. The seed and the pictures stay. */
    fun with(preset: SubstancePreset): SubstanceSource = copy(
        numbers = numbers.filterKeys { it == SEED } + preset.numbers.filterKeys { !it.startsWith("$") },
        texts = preset.texts,
    )

    companion object {
        const val SEED = "\$randomseed"
    }
}

/** A picture for a setting: rows from the top, one or four channels of 8 bits. */
@Serializable
class SubstancePicture(
    val name: String,
    val width: Int,
    val height: Int,
    val channels: Int,
    @Serializable(with = BytesSerializer::class) val bytes: ByteArray,
) {
    init {
        require(width > 0 && height > 0 && bytes.size == width * height * channels) { "The picture $name is not whole" }
    }

    /** One of the four channels as a gray picture. */
    fun channel(index: Int): SubstancePicture =
        SubstancePicture(name, width, height, 1, ByteArray(width * height) { bytes[it * channels + index] })

    override fun equals(other: Any?): Boolean = this === other || (
        other is SubstancePicture && name == other.name && width == other.width && height == other.height &&
            bytes.contentEquals(other.bytes)
        )

    override fun hashCode(): Int = 31 * name.hashCode() + bytes.size
}

private object BytesSerializer : KSerializer<ByteArray> {
    override val descriptor = String.serializer().descriptor

    override fun serialize(encoder: Encoder, value: ByteArray) = encoder.encodeString(Base64.encode(value))

    override fun deserialize(decoder: Decoder): ByteArray = Base64.decode(decoder.decodeString())
}
