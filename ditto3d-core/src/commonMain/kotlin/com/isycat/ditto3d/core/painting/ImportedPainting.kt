package com.isycat.ditto3d.core.painting

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.strokes.LayerSteps

/** A painted model from the project file of another program, in ditto3D's own terms. See `docs/painting-import.md`. */
class ImportedPainting(
    /** Null when the project does not hold its model. */
    val model: PaintingModel?,
    val sets: List<ImportedTextureSet>,
    val notes: List<PaintingNote> = emptyList(),
    val colorMixing: ColorMixing = ColorMixing.Linear,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    init {
        require(sets.isNotEmpty()) { "A painting needs a texture set" }
        require(sets.distinctBy { it.material to it.look }.size == sets.size) { "Two texture sets have the same material and look" }
    }

    /** Gives back what loading its pictures needed. They can't be loaded after that. */
    override fun close() = onClose()

    /** Whether some of the layers were painted anew, so that they can differ from the original. */
    val hasRedrawnLayers: Boolean get() = sets.any { set -> set.layers.any { it.isRedrawn } }

    /** Whether the separate layers of [set] add up to exactly its merged result. */
    fun isExact(set: ImportedTextureSet): Boolean = !set.layersShowLess && set.layers.none { it.isRedrawn } &&
        notes.none { it.material == null || it.material == set.material } &&
        (colorMixing == ColorMixing.Linear || set.layers.size < 2)
}

/** What the other program blends the base color of its layers in. ditto3D does it in linear light. */
enum class ColorMixing { Linear, Srgb }

/** The painted model, as a file in a format that ditto3D opens, such as `fbx`, `glb` or `obj`. */
class PaintingModel(val extension: String, val bytes: ByteArray)

/** The paint of one material of the model. */
class ImportedTextureSet(
    /** The name of the material slot that shows it. */
    val material: String,
    /** The size of one UV tile. */
    val width: Int,
    val height: Int,
    /** The finished channels as the other program made them, with normals that leave out the bumps of the height. Can be empty. */
    val merged: Map<PaintingChannel, PaintingPicture> = emptyMap(),
    /** From the bottom up. */
    val layers: List<ImportedLayer> = emptyList(),
    /** Null for the look that the model is shown with. Others are alternatives for the same material. */
    val look: String? = null,
    /**
     * What the metallic, the roughness and custom channels are where no layer paints. A channel that a layer covers everywhere, or
     * that is the same as ditto3D's own, isn't in here.
     */
    val unpainted: Map<PaintingChannel, Float> = emptyMap(),
    /** How far a height of 1, counted as in a fill, stands out of the surface, as a part of the width of a UV tile. Null if it isn't known. */
    val heightReach: Float? = null,
    /** Whether the layers leave much of the surface bare that is painted in [merged], so that they can't stand in for it. */
    val layersShowLess: Boolean = false,
) {
    init {
        require(width > 0 && height > 0) { "The texture set $material has no size" }
        require(unpainted.keys.all { it is PaintingChannel.Custom || it in UNPAINTED }) { "Only plain channels have a value without paint" }
        require(merged.isNotEmpty() || layers.isNotEmpty()) { "The texture set $material is empty" }
        merged.forEach { (channel, picture) -> channel.check(picture) }
    }
}

private val UNPAINTED = setOf(PaintingChannel.Standard.Metallic, PaintingChannel.Standard.Roughness)

/** A channel of a layer or texture set. */
sealed interface PaintingChannel {
    val components: Int

    enum class Standard(override val components: Int) : PaintingChannel {
        /** In sRGB. */
        BaseColor(components = 3),
        Metallic(components = 1),
        Roughness(components = 1),

        /** From 0 to 1, where a half leaves the surface as it is. */
        Height(components = 1),

        /** Tangent space with green up, as in OpenGL. A half is 0. */
        Normal(components = 3),
        Occlusion(components = 1),

        /** In linear light. */
        Emissive(components = 3),
        Opacity(components = 1),
    }

    /** A channel that only the artist gives a meaning. */
    data class Custom(val name: String, override val components: Int = 1) : PaintingChannel

    fun check(picture: PaintingPicture) =
        require(picture.components == components) { "$this has ${picture.components} components instead of $components" }
}

class ImportedLayer(
    val name: String,
    val content: LayerContent,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blend: PaintBlendMode = PaintBlendMode.Normal,
    /** The channels that the layer changes. One that is not in here stays as it is, except that a group without any has them all. */
    val channels: Map<PaintingChannel, ChannelBlend> = emptyMap(),
    val mask: ImportedMask? = null,
) {
    /** Whether some of it was painted anew, so that it can differ from the original. */
    val isRedrawn: Boolean
        get() = mask?.content?.isRedrawn == true || when (content) {
            is LayerContent.Pixels -> content.redrawn
            is LayerContent.Steps -> content.redrawn
            is LayerContent.Group -> content.layers.any { it.isRedrawn }
            is LayerContent.Fill -> false
        }
}

/** What a channel uses in place of the blend and opacity of its layer. Null is the same as the layer. */
data class ChannelBlend(val blend: PaintBlendMode? = null, val opacity: Float? = null)

sealed interface LayerContent {
    /** The same values everywhere, or [maps] placed as [config] says. */
    class Fill(val config: FillLayerConfig, val maps: Map<PaintingChannel, PaintingPicture> = emptyMap()) : LayerContent {
        init {
            maps.forEach { (channel, picture) -> channel.check(picture) }
        }
    }

    /** Paint as finished pixels. */
    class Pixels(
        val maps: Map<PaintingChannel, PaintingPicture>,
        /** How much of each texel is painted. Null means all of it. */
        val coverage: PaintingPicture? = null,
        /** For the channels that are painted in other places than [coverage] says. */
        val channelCoverage: Map<PaintingChannel, PaintingPicture> = emptyMap(),
        /** The project only holds the strokes, and the reader painted them anew. */
        val redrawn: Boolean = false,
    ) : LayerContent {
        init {
            maps.forEach { (channel, picture) -> channel.check(picture) }
            val coverages = channelCoverage.values + listOfNotNull(coverage)
            require(coverages.all { it.components == 1 }) { "A coverage has more than one component" }
            require(maps.keys.containsAll(channelCoverage.keys)) { "A channel has a coverage and no picture" }
        }

        fun coverageOf(channel: PaintingChannel): PaintingPicture? = channelCoverage[channel] ?: coverage
    }

    /** How it was painted. With [redrawn], some of it can differ from the original. */
    class Steps(val steps: LayerSteps, val redrawn: Boolean = false) : LayerContent

    /** From the bottom up. */
    class Group(val layers: List<ImportedLayer>, val passThrough: Boolean = true) : LayerContent
}

class ImportedMask(
    val content: MaskContent,
    /** Applied to [content] in turn. */
    val effects: List<MaskEffect> = emptyList(),
    val invert: Boolean = false,
)

/** What a mask shows, from 0 for hidden to 1 for visible. */
sealed interface MaskContent {
    /** Whether some of it was painted anew, so that it can differ from the original. */
    val isRedrawn: Boolean get() = false

    data class Plain(val white: Boolean) : MaskContent

    /** With [redrawn], the project only holds the strokes, and the reader painted them anew. */
    class Pixels(val picture: PaintingPicture, val redrawn: Boolean = false) : MaskContent {
        init {
            require(picture.components == 1) { "The mask has more than one component" }
        }

        override val isRedrawn: Boolean get() = redrawn
    }

    /** How it was painted, with no channel in the steps. With [redrawn], some of it can differ from the original. */
    class Steps(val steps: LayerSteps, val redrawn: Boolean = false) : MaskContent {
        override val isRedrawn: Boolean get() = redrawn
    }
}

/** Something that is not in ditto3D as it was in the other program. */
data class PaintingNote(
    val issue: PaintingIssue,
    /** The name of the layer, brush or picture. */
    val name: String,
    /** What was there, or what stands in for it. */
    val detail: String = "",
    /** The material of the texture set. */
    val material: String? = null,
)

enum class PaintingIssue {
    /** Left out, because nothing here does the same. */
    Skipped,

    /** The project only names a picture, brush or material, which is not in the file. A plain one takes its place. */
    Missing,

    /** Something of the same kind takes its place, such as another brush or filter. */
    Similar,
}
