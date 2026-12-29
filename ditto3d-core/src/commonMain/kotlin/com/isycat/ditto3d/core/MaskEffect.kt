package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable

/** What a mask effect does. [code] is the kernel's number for it, and [usesBakedMaps] whether it reads the mesh. */
enum class MaskEffectKind(val code: Int, val usesBakedMaps: Boolean = false, val isFilter: Boolean = false) {
    Curvature(code = 0, usesBakedMaps = true),
    Occlusion(code = 1, usesBakedMaps = true),
    Facing(code = 2, usesBakedMaps = true),
    Range(code = 3, usesBakedMaps = true),
    Noise(code = 4, usesBakedMaps = true),
    Anchor(code = 5),
    IdColor(code = 6, usesBakedMaps = true),
    FaceGroup(code = 7, usesBakedMaps = true),
    Levels(code = 8, isFilter = true),
    HistogramScan(code = 9, isFilter = true),
    Blur(code = 10, isFilter = true),
    SlopeBlur(code = 11, isFilter = true),
    Invert(code = 12, isFilter = true),
    Sharpen(code = 13, isFilter = true),
    Thickness(code = 14, usesBakedMaps = true),
    Runoff(code = 15, usesBakedMaps = true),
    Gradient(code = 16, usesBakedMaps = true),
    Distance(code = 17, usesBakedMaps = true),
    UvEdges(code = 18, usesBakedMaps = true),

    /** One channel of a picture laid over the surface. [MaskEffect.anchor] is its name. */
    Picture(code = 19),

    /** One channel of a material laid over the surface. [MaskEffect.anchor] is its id. */
    Material(code = 20),

    /** An effect that this version cannot describe. The layer keeps it as it is. */
    Other(code = 255),
    ;

    companion object {
        fun fromCode(code: Int): MaskEffectKind = entries.firstOrNull { it.code == code } ?: Other
    }
}

/** One step of a layer's mask. [params] holds the settings of its [kind] in the kernel's order. */
@Serializable
data class MaskEffect(
    val kind: MaskEffectKind,
    val params: List<Float> = emptyList(),
    val enabled: Boolean = true,
    val invert: Boolean = false,
    val seed: Int = 0,
    val blend: PaintBlendMode = PaintBlendMode.Normal,
    val opacity: Float = 1f,
    val anchor: String = "",
    /** Its place in the list that the kernel holds, which finds an [MaskEffectKind.Other] effect again. */
    val source: Int = NEW,
) {
    /** Whether it reads the baked maps of the mesh, which a picture does only when it doesn't lie on the UVs. */
    val usesBakedMaps: Boolean
        get() = kind.usesBakedMaps || (showsMaps && param(PROJECTION) != FillProjectionKind.Uv.code.toFloat())

    /** Whether it reads a picture or material, which the kernel is given apart from the effect. */
    val showsMaps: Boolean get() = kind == MaskEffectKind.Picture || kind == MaskEffectKind.Material

    /** The material that it reads, if it reads one. */
    val materialId: String? get() = anchor.takeIf { kind == MaskEffectKind.Material && it.isNotEmpty() }

    fun param(index: Int): Float = params.getOrElse(index) { 0f }

    fun withParam(index: Int, value: Float): MaskEffect =
        copy(params = List(maxOf(params.size, index + 1)) { if (it == index) value else param(it) })

    companion object {
        /** The [source] of an effect that the kernel does not hold yet. */
        const val NEW = -1

        /** Where the params of a picture or material hold how it is laid over the surface. */
        const val PROJECTION = 1
    }
}

/** Converts mask effects to and from the kernel's `DmMaskEffect` array. */
object MaskEffectBytes {
    const val SIZE = 128
    const val ANCHOR_CAPACITY = 64
    private const val PARAMS = 8
    private const val ANCHOR_LENGTH = 60
    private const val ANCHOR = 64

    fun encode(effects: List<MaskEffect>): ByteArray {
        val bytes = ByteArray(effects.size * SIZE)
        effects.forEachIndexed { index, effect ->
            val anchor = effect.anchor.encodeToByteArray()
            require(anchor.size <= ANCHOR_CAPACITY) { "The anchor name is too long" }
            val head = intArrayOf(
                effect.kind.code,
                effect.blend.code,
                if (effect.enabled) 1 else 0,
                if (effect.invert) 1 else 0,
                effect.seed,
                effect.source,
                effect.opacity.toRawBits(),
            )
            val start = index * SIZE
            head.forEachIndexed { word, value -> bytes.putInt(start + word * STRUCT_WORD, value) }
            repeat(PARAMS) { bytes.putInt(start + (head.size + it) * STRUCT_WORD, effect.param(it).toRawBits()) }
            bytes.putInt(start + ANCHOR_LENGTH, anchor.size)
            anchor.copyInto(bytes, start + ANCHOR)
        }
        return bytes
    }

    fun decode(bytes: ByteArray): List<MaskEffect> = List(bytes.size / SIZE) { index ->
        val start = index * SIZE
        var next = start
        fun int(): Int = bytes.intAt(next).also { next += STRUCT_WORD }
        val kind = MaskEffectKind.fromCode(int())
        val blend = PaintBlendMode.fromCode(int())
        val enabled = int() != 0
        val invert = int() != 0
        val seed = int()
        val source = int()
        val opacity = Float.fromBits(int())
        val params = List(PARAMS) { Float.fromBits(int()) }
        val anchor = bytes.decodeToString(start + ANCHOR, start + ANCHOR + int().coerceIn(0, ANCHOR_CAPACITY))
        MaskEffect(kind, params, enabled, invert, seed, blend, opacity, anchor, source)
    }
}
