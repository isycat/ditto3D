package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** How a tip lies on the model. */
internal enum class SppLaying(
    /** Whether the tip fades where the surface bends away from it. */
    val fadesWithDepth: Boolean,
) {
    /** Flat to the view. */
    Camera(fadesWithDepth = true),

    /** Flat on the surface at its middle. */
    Tangent(fadesWithDepth = true),

    /** Flat on the texture. */
    Texture(fadesWithDepth = false),

    /** Along the surface as it bends. */
    Wrapped(fadesWithDepth = false),
    ;

    companion object {
        /** By the numbers in the file. Three of them come to the same. */
        private val byCode = listOf(Camera, Tangent, Texture, Wrapped, Camera, Camera)

        fun of(code: Int?): SppLaying = byCode.getOrNull(code ?: Wrapped.ordinal) ?: Wrapped
    }
}

/** What the size of a brush is measured by. */
internal enum class SppSizeSpace {
    View,
    Model,
    Texture,
    ;

    companion object {
        fun of(code: Int?): SppSizeSpace = entries.getOrNull(code ?: Model.ordinal) ?: Model
    }
}

/** The settings that a run of strokes is painted with. */
internal class SppBrush(brush: SppObject?, val tip: SppTip) {
    private val emitter = brush?.child("stampsEmitter")

    /** From edge to edge, in the measure that [sizeSpace] says. */
    val size = number(brush, "brushSize", DEFAULT_SIZE).coerceIn(0f, MAX_SIZE)
    val sizeSpace = SppSizeSpace.of(brush?.int("brushSizeSpace"))
    val laying = SppLaying.of(brush?.int("alignment"))
    val flow = part(brush, "flow", 1f)
    val flowJitter = part(brush, "flowJitter")
    val sizeJitter = part(brush, "brushSizeJitter")

    /** The angle around which the brush stops to paint surfaces that face away from it, or null if it paints all. */
    val cullingAngle: Float? =
        if (brush?.flag("cullingEnabled") == true) part(brush, "cullingAngle", HALF) * PI.toFloat() else null

    /** Its cosine. */
    val culling: Float? = cullingAngle?.let(::cos)

    /** How much of the tip is left where [facing] is the cosine of the angle between the surface and the brush. */
    fun shareAt(facing: Float): Float = if (culling == null) 1f else smoothStep((facing - culling + CULLING_EDGE) / (2 * CULLING_EDGE))

    /** The way from one stamp to the next, as a part of the first one's size. */
    val spacing = number(emitter, "spacing", DEFAULT_SPACING).coerceAtLeast(MIN_SPACING)
    val rotation = number(emitter, "rotation")
    val rotationJitter = number(emitter, "rotationJitter")
    val positionJitter = number(emitter, "positionJitter").coerceIn(0f, MAX_SIZE)

    /** Whether most stamps stay near the path and a few go far, instead of all distances being as likely. */
    val jittersNearby = emitter?.int("positionJitterDistribution") == 1
    val jittersAlongPath = emitter?.flag("positionJitterBothAxes") != false
    val followsPath = emitter?.flag("followPath") == true

    /** Whether stamps stray by chance. Its random numbers aren't those of the other program. */
    val isRandom: Boolean get() = sizeJitter > 0f || flowJitter > 0f || rotationJitter != 0f || positionJitter > 0f

    /** The part of the size and of the flow that is left without any pressure. */
    val leastSize = least("pressureSize")
    val leastFlow = least("pressureFlow")

    private fun least(name: String): Float = if (emitter?.flag("${name}Enabled") == true) part(emitter, "${name}Minimum") else 1f

    private fun part(from: SppObject?, field: String, usual: Float = 0f): Float = number(from, field, usual).coerceIn(0f, 1f)

    private fun number(from: SppObject?, field: String, usual: Float = 0f): Float = from?.float(field)?.takeIf { it.isFinite() } ?: usual

    companion object {
        /** The brush fades within this much of the cosine at which it stops. */
        const val CULLING_EDGE = 0.25f
        private const val DEFAULT_SIZE = 0.05f
        private const val DEFAULT_SPACING = 0.2f
        private const val MIN_SPACING = 0.01f
        private const val MAX_SIZE = 4f
        private const val HALF = 0.5f
    }
}

/**
 * Which way a stamp faces, and how it is turned. The way from its middle to a place, multiplied by [right] and [up], tells where that is on
 * the tip, and by [normal] how deep. A stamp that is laid along a slanted view has them longer than 1 for that.
 */
internal class SppStampPose(val normal: Vec3, val right: Vec3, val up: Vec3) {
    /** The cosine of the angle between the stamp and a surface with the normal [of], as it is on the tip, slanted like the places there. */
    fun facing(of: Vec3): Float {
        val across = of.dot(right)
        val along = of.dot(up)
        val towards = of.dot(normal)
        val length = sqrt(across * across + along * along + towards * towards)
        return if (length > 0f) towards / length else 1f
    }
}

/** One stamp of a brush with its middle at [center], on the model or, for [SppLaying.Texture], at a place u and v of the texture. */
internal class SppStamp(
    val center: Vec3,
    val pose: SppStampPose,
    val radius: Float,
    val strength: Float,
    val laying: SppLaying,
    /** How often it lies there. */
    val times: Int = 1,
) {
    /** Whether [other] lies as good as in the same place, no further away than [near]. */
    fun isLike(other: SppStamp, near: Float): Boolean = laying == other.laying && laying != SppLaying.Texture &&
        (center - other.center).length() <= near && abs(radius - other.radius) <= ALIKE * radius &&
        abs(strength - other.strength) <= ALIKE * strength

    fun again(more: Int) = SppStamp(center, pose, radius, strength, laying, times + more)

    private companion object {
        const val ALIKE = 0.1f
    }
}
