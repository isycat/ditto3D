package com.isycat.ditto3d.kernel

data class DittoMatKernelCustomSlot(val channelIndex: Int, val value: Float)

data class DittoMatKernelLayer(
    val kind: Int,
    val blendMode: Int,
    val generator: Int,
    val maskKind: Int,
    val enableFlags: Int,
    val maskInvert: Boolean,
    val opacity: Float,
    val baseR: Float,
    val baseG: Float,
    val baseB: Float,
    val roughness: Float,
    val metallic: Float,
    val height: Float,
    val emissive: Float,
    val scale: Float,
    val maskBalance: Float,
    val maskContrast: Float,
    val customOffset: Int,
    val customCount: Int,
)

data class DittoMatEvalStats(
    val cacheHits: Long = 0L,
    val prefixLayersReused: Long = 0L,
    val patternsComputed: Long = 0L,
    val patternsReused: Long = 0L,
    val layersBlended: Long = 0L,
    val packsComputed: Long = 0L,
)

class DittoMatKernelEvalRequest(
    val size: Int,
    val layers: List<DittoMatKernelLayer>,
    val customDefaults: FloatArray,
    val customSlots: List<DittoMatKernelCustomSlot>,
    val roleIndices: IntArray,
    val soloCustomIndex: Int = -1,
)

class DittoMatKernelEvalResult(
    val size: Int,
    val basePixels: IntArray,
    val aormPixels: IntArray?,
    val emissivePixels: IntArray?,
    val normalPixels: IntArray?,
    val openPbrPixels: IntArray?,
)

object DittoMatKernelFlags {
    const val ENABLE_BASE_COLOR: Int = 1 shl 0
    const val ENABLE_ROUGHNESS: Int = 1 shl 1
    const val ENABLE_METALLIC: Int = 1 shl 2
    const val ENABLE_HEIGHT: Int = 1 shl 3
    const val ENABLE_EMISSIVE: Int = 1 shl 4

    const val HAS_EMISSIVE: Int = 1 shl 0
    const val HAS_NORMAL: Int = 1 shl 1
    const val HAS_OPENPBR: Int = 1 shl 2
}
