package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.AnchorMaskChannel
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal val MaskEffectKind.label: String
    get() = when (this) {
        MaskEffectKind.Curvature -> Ditto3dStrings.maskCurvature()
        MaskEffectKind.Occlusion -> Ditto3dStrings.maskOcclusion()
        MaskEffectKind.Facing -> Ditto3dStrings.maskFacing()
        MaskEffectKind.Range -> Ditto3dStrings.maskRange()
        MaskEffectKind.Noise -> Ditto3dStrings.maskNoise()
        MaskEffectKind.Anchor -> Ditto3dStrings.maskAnchor()
        MaskEffectKind.IdColor -> Ditto3dStrings.maskIdColor()
        MaskEffectKind.FaceGroup -> Ditto3dStrings.maskFaceGroup()
        MaskEffectKind.Levels -> Ditto3dStrings.maskLevels()
        MaskEffectKind.HistogramScan -> Ditto3dStrings.maskHistogramScan()
        MaskEffectKind.Blur -> Ditto3dStrings.maskBlur()
        MaskEffectKind.SlopeBlur -> Ditto3dStrings.maskSlopeBlur()
        MaskEffectKind.Invert -> Ditto3dStrings.maskInvert()
        MaskEffectKind.Sharpen -> Ditto3dStrings.maskSharpen()
        MaskEffectKind.Thickness -> Ditto3dStrings.maskThickness()
        MaskEffectKind.Runoff -> Ditto3dStrings.maskRunoff()
        MaskEffectKind.Gradient -> Ditto3dStrings.maskGradient()
        MaskEffectKind.Distance -> Ditto3dStrings.maskDistance()
        MaskEffectKind.UvEdges -> Ditto3dStrings.maskUvEdges()
        MaskEffectKind.Picture -> Ditto3dStrings.maskPicture()
        MaskEffectKind.Material -> Ditto3dStrings.paintMaterial()
        MaskEffectKind.Other -> Ditto3dStrings.maskOther()
    }

/** The kinds that the Add menu offers. The others need something picked first, such as a face group. */
internal val ADDABLE_MASK_GENERATORS = listOf(
    MaskEffectKind.Curvature,
    MaskEffectKind.Occlusion,
    MaskEffectKind.Thickness,
    MaskEffectKind.Facing,
    MaskEffectKind.Gradient,
    MaskEffectKind.Distance,
    MaskEffectKind.Runoff,
    MaskEffectKind.UvEdges,
    MaskEffectKind.Noise,
)
internal val ADDABLE_MASK_FILTERS = listOf(
    MaskEffectKind.Levels,
    MaskEffectKind.HistogramScan,
    MaskEffectKind.Blur,
    MaskEffectKind.SlopeBlur,
    MaskEffectKind.Sharpen,
    MaskEffectKind.Invert,
)

/** What a mask can read of a picture, in the kernel's order. */
private val PICTURE_CHANNELS
    get() = listOf(
        Ditto3dStrings.maskChannelBrightness(),
        Ditto3dStrings.maskChannelRed(),
        Ditto3dStrings.maskChannelGreen(),
        Ditto3dStrings.maskChannelBlue(),
        Ditto3dStrings.paintOpacity(),
    )

private val MATERIAL_CHANNELS
    get() = PICTURE_CHANNELS + listOf(
        Ditto3dStrings.channelHeight(),
        Ditto3dStrings.channelRoughness(),
        Ditto3dStrings.channelMetallic(),
        Ditto3dStrings.channelAo(),
        Ditto3dStrings.paintGlow(),
    )

private fun channelSetting(channels: List<String>) = EffectSetting.Choice(0, Ditto3dStrings.maskChannel(), channels)

private const val DEFAULT_TRIPLANAR_HARDNESS = 4f

internal val MaskEffectKind.canInvert: Boolean
    get() = this in INVERTIBLE

internal val MaskEffectKind.hasSeed: Boolean
    get() = this in SEEDED

private val BROKEN_UP = setOf(MaskEffectKind.Curvature, MaskEffectKind.Occlusion, MaskEffectKind.Thickness, MaskEffectKind.UvEdges)
private val LAID_OVER = setOf(MaskEffectKind.Picture, MaskEffectKind.Material)
private val SEEDED = BROKEN_UP + setOf(MaskEffectKind.Noise, MaskEffectKind.SlopeBlur, MaskEffectKind.Runoff)
private val INVERTIBLE =
    BROKEN_UP + LAID_OVER + setOf(MaskEffectKind.Range, MaskEffectKind.Anchor, MaskEffectKind.Gradient, MaskEffectKind.Distance)

internal fun MaskEffectKind.newEffect(): MaskEffect {
    val params = when (this) {
        MaskEffectKind.Curvature -> listOf(0.5f, 0.7f, 0.25f, 4f)
        MaskEffectKind.Occlusion -> listOf(0.5f, 0.65f, 0.2f, 4f)
        MaskEffectKind.Thickness -> listOf(0.3f, 0.6f, 0.1f, 4f)
        MaskEffectKind.Facing -> listOf(0.55f, 0.65f, 0f, 1f, 0f)
        MaskEffectKind.Range -> listOf(1f, 0f, 0.55f)
        MaskEffectKind.Noise -> listOf(0.5f, 0.55f, 4.5f, 4f)
        MaskEffectKind.Anchor -> listOf(0f, 1f, 0f)
        MaskEffectKind.Runoff -> listOf(0.52f, 0.7f, 14f, 0.85f, 0.25f)
        MaskEffectKind.Gradient -> listOf(0f, 0.55f, 0f, -1f, 0f)
        MaskEffectKind.Distance -> listOf(0.35f, 0.6f, 0.5f, 1f, 0.5f)
        MaskEffectKind.UvEdges -> listOf(0.02f, 0.5f, 0.2f, 12f)
        MaskEffectKind.Levels -> listOf(0f, 1f, 1f, 0f, 1f)
        MaskEffectKind.HistogramScan -> listOf(0.5f, 0.5f)
        MaskEffectKind.Blur -> listOf(2f)
        MaskEffectKind.SlopeBlur -> listOf(4f, 8f, 0f, 16f)
        MaskEffectKind.Sharpen -> listOf(1f)
        MaskEffectKind.Picture, MaskEffectKind.Material -> listOf(0f, 0f, 1f, 0f, 0f, 0f, DEFAULT_TRIPLANAR_HARDNESS, 0f)
        MaskEffectKind.IdColor, MaskEffectKind.FaceGroup, MaskEffectKind.Invert, MaskEffectKind.Other -> emptyList()
    }
    return MaskEffect(this, params, seed = if (hasSeed) 1 else 0)
}

internal fun MaskEffectKind.settings(): List<EffectSetting> = when (this) {
    MaskEffectKind.Curvature, MaskEffectKind.Occlusion, MaskEffectKind.Thickness -> coverage() + breakup()
    MaskEffectKind.Facing -> coverage() + direction(Ditto3dStrings.maskDirection())
    MaskEffectKind.Range -> listOf(
        EffectSetting.Choice(0, Ditto3dStrings.maskAxis(), AXES),
        EffectSetting.Share(1, Ditto3dStrings.maskFrom()),
        EffectSetting.Share(2, Ditto3dStrings.maskTo()),
    )
    MaskEffectKind.Noise -> coverage() + listOf(scale(2), EffectSetting.Amount(THIRD, Ditto3dStrings.maskDetail(), 1f..8f, decimals = 0))
    MaskEffectKind.Anchor -> listOf(
        EffectSetting.Choice(2, Ditto3dStrings.maskChannel(), AnchorMaskChannel.entries.map { it.label }),
        EffectSetting.Share(0, Ditto3dStrings.maskLow()),
        EffectSetting.Share(1, Ditto3dStrings.maskHigh()),
    )
    MaskEffectKind.IdColor -> listOf(EffectSetting.Share(THIRD, Ditto3dStrings.maskTolerance()))
    MaskEffectKind.FaceGroup -> listOf(EffectSetting.Amount(1, Ditto3dStrings.maskSoftness(), 0f..24f))
    MaskEffectKind.Runoff -> coverage() + listOf(
        scale(2),
        EffectSetting.Share(THIRD, Ditto3dStrings.maskLength()),
        EffectSetting.Share(FOURTH, Ditto3dStrings.maskCrevices()),
    )
    MaskEffectKind.Gradient -> listOf(
        EffectSetting.Share(0, Ditto3dStrings.maskFrom()),
        EffectSetting.Share(1, Ditto3dStrings.maskTo()),
    ) + direction(Ditto3dStrings.maskDirection())
    MaskEffectKind.Distance -> listOf(
        EffectSetting.Amount(0, Ditto3dStrings.maskRadius(), 0f..2f, decimals = 2),
        EffectSetting.Share(1, Ditto3dStrings.maskSoftness()),
    ) + AXES.mapIndexed { axis, name -> EffectSetting.Share(2 + axis, Ditto3dStrings.maskCenter(name)) }
    MaskEffectKind.UvEdges -> listOf(
        EffectSetting.Amount(0, Ditto3dStrings.maskWidth(), 0f..MAX_UV_EDGE, decimals = 3),
        EffectSetting.Share(1, Ditto3dStrings.maskSoftness()),
    ) + breakup()
    else -> filterSettings()
}

private fun MaskEffectKind.filterSettings(): List<EffectSetting> = when (this) {
    MaskEffectKind.Levels -> levelsSettings()
    MaskEffectKind.HistogramScan -> coverage()
    MaskEffectKind.Blur -> blurSettings()
    MaskEffectKind.SlopeBlur -> slopeBlurSettings()
    MaskEffectKind.Sharpen -> sharpenSettings()
    MaskEffectKind.Picture -> listOf(channelSetting(PICTURE_CHANNELS))
    MaskEffectKind.Material -> listOf(channelSetting(MATERIAL_CHANNELS))
    else -> emptyList()
}

internal fun levelsSettings() = listOf(
    EffectSetting.Share(0, Ditto3dStrings.maskLow()),
    EffectSetting.Amount(1, Ditto3dStrings.maskMiddle(), 0.1f..10f, decimals = 2, logScale = true),
    EffectSetting.Share(2, Ditto3dStrings.maskHigh()),
    EffectSetting.Share(THIRD, Ditto3dStrings.maskOutputLow()),
    EffectSetting.Share(FOURTH, Ditto3dStrings.maskOutputHigh()),
)

internal fun blurSettings() = listOf(EffectSetting.Amount(0, Ditto3dStrings.maskRadius(), 0f..64f))

internal fun sharpenSettings() = listOf(EffectSetting.Amount(0, Ditto3dStrings.maskStrength(), 0f..8f))

internal fun slopeBlurSettings() = listOf(
    EffectSetting.Amount(0, Ditto3dStrings.maskStrength(), 0f..64f),
    EffectSetting.Amount(1, Ditto3dStrings.maskSamples(), 1f..32f, decimals = 0),
    EffectSetting.Choice(
        2,
        Ditto3dStrings.maskMode(),
        listOf(Ditto3dStrings.maskBlur(), Ditto3dStrings.maskErode(), Ditto3dStrings.maskSpread()),
    ),
    scale(THIRD),
)

private val AXES = listOf("X", "Y", "Z")
private const val THIRD = 3
private const val FOURTH = 4
private const val MAX_UV_EDGE = 0.0625f

internal fun coverage() = listOf(
    EffectSetting.Share(0, Ditto3dStrings.maskCoverage()),
    EffectSetting.Share(1, Ditto3dStrings.maskContrast()),
)

private fun breakup() = listOf(
    EffectSetting.Share(2, Ditto3dStrings.maskBreakup()),
    EffectSetting.Amount(THIRD, Ditto3dStrings.maskBreakupScale(), 0.5f..64f, logScale = true),
)

private fun scale(param: Int) = EffectSetting.Amount(param, Ditto3dStrings.maskScale(), 0.5f..64f, logScale = true)

private fun direction(label: String) = AXES.mapIndexed { axis, name ->
    EffectSetting.Amount(2 + axis, "$label $name", -1f..1f, decimals = 2)
}
