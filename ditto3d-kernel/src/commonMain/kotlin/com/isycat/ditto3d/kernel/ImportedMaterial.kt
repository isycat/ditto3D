package com.isycat.ditto3d.kernel

/** A picture as it lies in a model's file: PNG, JPEG, WebP or another format, which the ending of [name] tells. */
class ImportedPicture(val name: String, val bytes: ByteArray)

/** How a file describes one of its materials. Colours are linear. All values multiply the picture of the same channel. */
data class ImportedMaterial(
    /** Red, green, blue and opacity, which counts only if the material is not [opaque]. */
    val baseColor: List<Float> = listOf(1f, 1f, 1f, 1f),
    val metallic: Float = 0f,
    val roughness: Float = DEFAULT_ROUGHNESS,
    val emissive: List<Float> = listOf(0f, 0f, 0f),
    val normalScale: Float = 1f,
    val occlusionStrength: Float = 1f,
    val opaque: Boolean = true,
    val basePicture: ImportedPicture? = null,
    /** Roughness in green and metal in blue. */
    val metalRoughPicture: ImportedPicture? = null,
    /** In red. */
    val occlusionPicture: ImportedPicture? = null,
    val normalPicture: ImportedPicture? = null,
    val emissivePicture: ImportedPicture? = null,
) {
    val hasPictures: Boolean
        get() = listOf(basePicture, metalRoughPicture, occlusionPicture, normalPicture, emissivePicture).any { it != null }

    companion object {
        /** The size of the kernel's `DmImportedMaterial` in 32 bit words. */
        const val WORDS = 17
        const val WORD_BYTES = 4
        private const val DEFAULT_ROUGHNESS = 0.5f
        private const val BASE = 0
        private const val METALLIC = 4
        private const val ROUGHNESS = 5
        private const val EMISSIVE = 6
        private const val NORMAL_SCALE = 9
        private const val OCCLUSION_STRENGTH = 10
        private const val OPAQUE = 11
        private const val BASE_PICTURE = 12
        private const val METAL_ROUGH_PICTURE = 13
        private const val OCCLUSION_PICTURE = 14
        private const val NORMAL_PICTURE = 15
        private const val EMISSIVE_PICTURE = 16

        /** Reads a `DmImportedMaterial`. Its pictures are places in [pictures]. */
        fun of(words: IntArray, pictures: List<ImportedPicture>): ImportedMaterial {
            fun numbers(first: Int, count: Int) = List(count) { Float.fromBits(words[first + it]) }
            fun picture(at: Int) = pictures.getOrNull(words[at])
            return ImportedMaterial(
                baseColor = numbers(BASE, METALLIC - BASE),
                metallic = Float.fromBits(words[METALLIC]),
                roughness = Float.fromBits(words[ROUGHNESS]),
                emissive = numbers(EMISSIVE, NORMAL_SCALE - EMISSIVE),
                normalScale = Float.fromBits(words[NORMAL_SCALE]),
                occlusionStrength = Float.fromBits(words[OCCLUSION_STRENGTH]),
                opaque = words[OPAQUE] != 0,
                basePicture = picture(BASE_PICTURE),
                metalRoughPicture = picture(METAL_ROUGH_PICTURE),
                occlusionPicture = picture(OCCLUSION_PICTURE),
                normalPicture = picture(NORMAL_PICTURE),
                emissivePicture = picture(EMISSIVE_PICTURE),
            )
        }
    }
}
