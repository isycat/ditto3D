package com.isycat.dittomat

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

private const val HALF = 0.5f
internal const val FULL_TURN = 360f

/** Substance measures blurs and distances in pixels of an image this wide. */
private const val REFERENCE_SIZE = 256f

/** The filters that Substance has built in, by the names in its files. */
internal val SBS_FILTERS: Map<String, SbsDraft.() -> Unit> = SBS_COLOR_FILTERS + mapOf(
    "blend" to SbsDraft::blend,
    "uniform" to SbsDraft::uniformColor,
    "passthrough" to { passes = "input1" },
    "transformation" to SbsDraft::transformation,
    "normal" to {
        similar = true
        add(MatGraphNodeKind.HeightToNormal)
        param(0, "intensity", 1f)
        input("input1")
    },
    "blur" to {
        similar = true
        add(MatGraphNodeKind.Blur)
        param(0, "intensity", 1f)
        input("input1")
    },
    "sharpen" to {
        similar = true
        add(MatGraphNodeKind.Sharpen)
        param(0, "intensity", 1f)
        input("input1")
    },
    "dirmotionblur" to {
        similar = true
        add(MatGraphNodeKind.DirectionalBlur, 0f, degrees(number("mblurangle", 0f)))
        param(0, "intensity", 1f)
        input("input1")
    },
    "distance" to {
        similar = true
        val distance = (number("distance", 1f) / REFERENCE_SIZE).coerceIn(0f, 1f)
        add(MatGraphNodeKind.Distance, distance, number("combinedistance", 1f))
        input("mask", 0)
        input("source", 1)
    },
    "warp" to {
        similar = true
        add(MatGraphNodeKind.Warp, (number("intensity", 1f) * WARP_SCALE).coerceIn(-HALF, HALF))
        input("input1", 0)
        input("inputgradient", 1)
    },
    "dirwarp" to {
        similar = true
        val intensity = (number("intensity", 1f) * WARP_SCALE).coerceIn(-HALF, HALF)
        add(MatGraphNodeKind.DirectionalWarp, intensity, degrees(number("warpangle", 0f)))
        input("input1", 0)
        input("inputintensity", 1)
    },
)

private const val WARP_SCALE = 0.08f

/** Substance counts angles in turns. */
internal fun degrees(turns: Float): Float = (turns * FULL_TURN).mod(FULL_TURN)

/** The modes here for those of Substance: copy, add, subtract, multiply, add sub, max, min, switch, divide, overlay, screen, soft light. */
private val BLEND_MODES = listOf(0f, 4f, 5f, 2f, 10f, 16f, 15f, 0f, 3f, 7f, 6f, 8f)

private fun SbsDraft.blend() {
    val mode = number("blendingmode", 0f).toInt()
    if (mode !in BLEND_MODES.indices) similar = true
    add(MatGraphNodeKind.Blend, BLEND_MODES.getOrElse(mode) { 0f })
    param(1, "opacitymult", 1f)
    input("destination", 0)
    input("source", 1)
    input("opacity", 2)
}

private fun SbsDraft.uniformColor() {
    val values = numbers("outputcolor") ?: listOf(0f, 0f, 0f, 1f)
    val color = if (source.isGray || values.size <= 2) List(3) { values.first() } + 1f else values
    add(MatGraphNodeKind.UniformColor, color.map { it.coerceIn(0f, 1f) })
}

private const val AXIS_TOLERANCE = 0.001f

private fun SbsDraft.transformation() {
    val matrix = numbers("matrix22")?.takeIf { it.size == 4 } ?: listOf(1f, 0f, 0f, 1f)
    val (a, b, c, d) = matrix
    val offset = numbers("offset")?.takeIf { it.size == 2 } ?: listOf(0f, 0f)
    val (scaleX, scaleY) = hypot(a, b) to hypot(c, d)
    val determinant = a * d - b * c
    if (determinant <= 0f) {
        // Mirrored or collapsed, which the node here cannot do.
        similar = true
        add(MatGraphNodeKind.Transform2D)
    } else {
        // Slanted axes lose their slant. Substance moves the image after the matrix, and the node here before it.
        if (abs(a * c + b * d) > AXIS_TOLERANCE * scaleX * scaleY) similar = true
        val angle = (atan2(b, a) * FULL_TURN / (2 * PI.toFloat())).mod(FULL_TURN)
        val moveX = -(d * offset[0] - b * offset[1]) / determinant
        val moveY = -(a * offset[1] - c * offset[0]) / determinant
        val limits = MatGraphNodeKind.Transform2D.params.first()
        if (listOf(scaleX, scaleY).any { it !in limits.min..limits.max }) similar = true
        add(MatGraphNodeKind.Transform2D, scaleX, scaleY, angle, wrapped(moveX), wrapped(moveY))
    }
    input("input1")
}

/** Images repeat, so whole steps make no difference. */
private fun wrapped(offset: Float): Float = offset % 1f
