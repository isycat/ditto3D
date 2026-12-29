package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable

/** What a layer filter does. [code] is the kernel's number for it. */
enum class LayerFilterKind(val code: Int) {
    Levels(code = 0),
    Hsl(code = 1),
    Blur(code = 2),
    Sharpen(code = 3),
    Invert(code = 4),

    /** Hue, saturation and lightness by how the eye sees them, so that a turned hue stays as bright as it was. */
    PerceptiveHsl(code = 5),
    HistogramScan(code = 6),
    SlopeBlur(code = 7),

    /** A filter that this version cannot describe. The layer keeps it as it is. */
    Other(code = 255),
    ;

    companion object {
        fun fromCode(code: Int): LayerFilterKind = entries.firstOrNull { it.code == code } ?: Other
    }
}

/** One filter over what a layer shows. [params] holds the settings of its [kind] in the kernel's order. */
@Serializable
data class LayerFilter(
    val kind: LayerFilterKind,
    val params: List<Float> = emptyList(),
    /** The bits of the channels that it changes, as in a layer's own channels. */
    val channels: Int = BASE_COLOR,
    val enabled: Boolean = true,
    val seed: Int = 0,
    /** Its place in the list that the kernel holds, which finds an [LayerFilterKind.Other] filter again. */
    val source: Int = NEW,
) {
    fun param(index: Int): Float = params.getOrElse(index) { 0f }

    fun withParam(index: Int, value: Float): LayerFilter =
        copy(params = List(maxOf(params.size, index + 1)) { if (it == index) value else param(it) })

    companion object {
        const val BASE_COLOR = 1

        /** The [source] of a filter that the kernel does not hold yet. */
        const val NEW = -1
    }
}

/** Converts layer filters to and from the kernel's `DmLayerFilter` array. */
object LayerFilterBytes {
    const val SIZE = 40
    private const val PARAMS = 5

    fun encode(filters: List<LayerFilter>): ByteArray {
        val bytes = ByteArray(filters.size * SIZE)
        filters.forEachIndexed { index, filter ->
            val head = intArrayOf(filter.kind.code, filter.channels, if (filter.enabled) 1 else 0, filter.seed, filter.source)
            val start = index * SIZE
            head.forEachIndexed { word, value -> bytes.putInt(start + word * STRUCT_WORD, value) }
            repeat(PARAMS) { bytes.putInt(start + (head.size + it) * STRUCT_WORD, filter.param(it).toRawBits()) }
        }
        return bytes
    }

    fun decode(bytes: ByteArray): List<LayerFilter> = List(bytes.size / SIZE) { index ->
        var next = index * SIZE
        fun int(): Int = bytes.intAt(next).also { next += STRUCT_WORD }
        val kind = LayerFilterKind.fromCode(int())
        val channels = int()
        val enabled = int() != 0
        val seed = int()
        val source = int()
        LayerFilter(kind, List(PARAMS) { Float.fromBits(int()) }, channels, enabled, seed, source)
    }
}
