package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PictureDepth

/** A channel of a texture set. The file knows it by its [bit], and ditto3D as [target], which can count the other way round. */
internal class SppChannel(
    val bit: Long,
    val target: PaintingChannel,
    private val isInverted: Boolean = false,
    private val isGreenDown: Boolean = false,
) {
    val depth: PictureDepth
        get() = when (target) {
            Standard.Height, Standard.Normal, Standard.Emissive -> PictureDepth.Bits16
            else -> PictureDepth.Bits8
        }

    /** How to understand pictures that are painted into it. */
    val reading: SppReading
        get() = when {
            target == Standard.Height -> SppReading.Height
            target == Standard.Normal -> SppReading.Vector
            target.components > 1 -> SppReading.Color
            else -> SppReading.Gray
        }

    /** Turns a value of the file, with colors in linear light, into one of [target]. */
    fun toTarget(value: Float, component: Int): Float = when {
        target == Standard.Normal && isGreenDown && component == 1 -> 1f - value
        target == Standard.BaseColor -> linearToSrgb(value)
        // The file counts from -1 to 1, with 0 for the surface as it is.
        target == Standard.Height -> (value + 1f) / 2
        isInverted -> 1f - value
        else -> value
    }

    /** Whether [toTarget] changes the numbers. Colors only do in pictures. */
    val isCountedDifferently: Boolean
        get() = target != Standard.BaseColor && (0 until target.components).any { toTarget(0f, it) != 0f || toTarget(1f, it) != 1f }

    /** What the file's program shows where no layer paints, as a value of the file. */
    fun unpainted(component: Int): Float = when (target) {
        Standard.BaseColor -> UNPAINTED_COLOR
        Standard.Roughness -> if (isInverted) 1f - UNPAINTED_ROUGHNESS else UNPAINTED_ROUGHNESS
        Standard.Normal -> if (component == 2) 1f else HALF
        Standard.Occlusion, Standard.Opacity -> 1f
        else -> if (bit.countTrailingZeroBits() in customPlaces) 1f else 0f
    }

    companion object {
        /** In linear light. */
        private const val UNPAINTED_COLOR = 0.498f
        private const val UNPAINTED_ROUGHNESS = 0.298f
        private const val HALF = 0.5f

        private const val BASE_COLOR = 0x1L
        private const val GLOSSINESS = 0x40L
        private const val ROUGHNESS = 0x80L
        private const val DIFFUSE = 0x1000000L

        /** The channels that an artist names, as the places of their bits. */
        private val customPlaces = (14..21) + (32..39)

        /** The number formats with three colors instead of one gray. */
        private val colorFormats = setOf(0, 2, 4, 6, 8)
        private const val COLOR_COMPONENTS = 3

        /** By the places of their bits. Those that ditto3D has itself aren't in here. */
        private val names = mapOf(
            2 to "Specular",
            5 to "Displacement",
            6 to "Glossiness",
            8 to "Anisotropy level",
            9 to "Anisotropy angle",
            10 to "Transmissive",
            11 to "Reflection",
            12 to "Index of refraction",
            24 to "Diffuse",
            25 to "Specular level",
            26 to "Blending mask",
            27 to "Scattering",
            28 to "Sheen opacity",
            29 to "Sheen roughness",
            30 to "Sheen color",
            40 to "Coat opacity",
            41 to "Coat color",
            42 to "Coat roughness",
            43 to "Coat specular level",
            44 to "Coat normal",
            45 to "Scattering color",
            46 to "Translucency",
            47 to "Specular edge color",
            48 to "Absorption color",
        )

        private val standard = mapOf(
            BASE_COLOR to Standard.BaseColor,
            0x2L to Standard.Height,
            0x8L to Standard.Opacity,
            0x10L to Standard.Emissive,
            ROUGHNESS to Standard.Roughness,
            0x2000L to Standard.Metallic,
            0x400000L to Standard.Normal,
            0x800000L to Standard.Occlusion,
        )

        /** The channels of a texture set in the order of the file, each with its own target. [isGreenDown] is about normals. */
        fun readAll(stack: SppObject, isGreenDown: Boolean): List<SppChannel> {
            val listed = stack.children("channels")
            val bits = listed.mapNotNull { it.long("type") }.toSet()
            val taken = HashSet<String>()
            val seen = HashSet<Long>()
            return listed.mapNotNull { channel ->
                val bit = channel.long("type")
                if (bit == null || bit.countOneBits() != 1 || !seen.add(bit)) return@mapNotNull null
                val known = standard[bit]
                when {
                    known != null -> SppChannel(bit, known, isGreenDown = isGreenDown)
                    bit == GLOSSINESS && ROUGHNESS !in bits -> SppChannel(bit, Standard.Roughness, isInverted = true)
                    bit == DIFFUSE && BASE_COLOR !in bits -> SppChannel(bit, Standard.BaseColor)
                    else -> SppChannel(bit, custom(channel, bit, taken))
                }
            }
        }

        private fun custom(channel: SppObject, bit: Long, taken: MutableSet<String>): PaintingChannel {
            val components = if (channel.int("format") in colorFormats) COLOR_COMPONENTS else 1
            val given = channel.text("userName").orEmpty().trim()
            val name = given.ifEmpty {
                val place = bit.countTrailingZeroBits()
                names[place] ?: "Custom ${customPlaces.indexOf(place)}".takeIf { place in customPlaces } ?: "Channel ${place + 1}"
            }
            val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { taken.add(it) }
            return PaintingChannel.Custom(free, components)
        }
    }
}
