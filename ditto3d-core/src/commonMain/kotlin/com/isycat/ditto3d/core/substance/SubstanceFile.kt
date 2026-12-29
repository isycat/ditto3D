package com.isycat.ditto3d.core.substance

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.io.encoding.Base64

/** The bytes of a file that a material keeps with it. Two of them are the same when their bytes and names are. */
@Serializable(with = KeptFileSerializer::class)
class SubstanceFile(val name: String, val bytes: ByteArray) {
    private val hash: Int = 31 * name.hashCode() + bytes.contentHashCode()

    override fun equals(other: Any?): Boolean =
        this === other || (other is SubstanceFile && hash == other.hash && name == other.name && bytes.contentEquals(other.bytes))

    override fun hashCode(): Int = hash
}

@Serializable
internal class SavedFile(val name: String, val data: String)

internal object KeptFileSerializer : KSerializer<SubstanceFile> {
    private val saved = SavedFile.serializer()
    override val descriptor = saved.descriptor

    override fun serialize(encoder: Encoder, value: SubstanceFile) =
        encoder.encodeSerializableValue(saved, SavedFile(value.name, Base64.encode(value.bytes)))

    override fun deserialize(decoder: Decoder): SubstanceFile =
        decoder.decodeSerializableValue(saved).let { SubstanceFile(it.name, Base64.decode(it.data)) }
}
