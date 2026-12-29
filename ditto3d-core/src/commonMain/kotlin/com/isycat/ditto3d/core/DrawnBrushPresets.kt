package com.isycat.ditto3d.core

/** Brushes whose tips are one clear thing or a pattern, drawn by ditto3D. */
internal fun drawnBrushPresets(): List<BrushPreset> = sewnBrushes() + stampBrushes() + skinBrushes() + spilledBrushes()

/** The kernel's falloff that paints with the same strength up to the rim. */
private const val EVEN_FALLOFF = 5

/** Things that go on along a line without an end. */
private fun sewnBrushes() = listOf(
    drawnBrush(
        "Stitch",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.3f,
            alphaPreset = PaintAlphaPreset.Stitch,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Cross Stitch",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.2f,
            alphaPreset = PaintAlphaPreset.CrossStitch,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Zigzag",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Zigzag,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Zipper",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Zipper,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Rope",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.5f,
            alphaPreset = PaintAlphaPreset.Rope,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Chain",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Chain,
            followsPath = true,
        ),
    ),
)

/** Things that lie one by one. */
private fun stampBrushes() = listOf(
    drawnBrush(
        "Leaf",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.4f,
            alphaPreset = PaintAlphaPreset.Leaf,
            sizeJitter = 0.4f,
            angleJitter = 180f,
            scatter = 0.4f,
        ),
    ),
    drawnBrush(
        "Twig",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.6f,
            alphaPreset = PaintAlphaPreset.Twig,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Footprints",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.7f,
            alphaPreset = PaintAlphaPreset.Footprints,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Nail",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 2f,
            alphaPreset = PaintAlphaPreset.Nail,
        ),
    ),
    drawnBrush(
        "Screw",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 2f,
            alphaPreset = PaintAlphaPreset.Screw,
            angleJitter = 180f,
        ),
    ),
    drawnBrush(
        "Arrow",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 2f,
            alphaPreset = PaintAlphaPreset.Arrow,
            followsPath = true,
        ),
    ),
)

/** Skin and what grows. */
private fun skinBrushes() = listOf(
    drawnBrush(
        "Veins",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.6f,
            alphaPreset = PaintAlphaPreset.Veins,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Skin Pores",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.8f,
            alphaPreset = PaintAlphaPreset.SkinPores,
            angleJitter = 180f,
        ),
    ),
    drawnBrush(
        "Wrinkles",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Wrinkles,
            followsPath = true,
        ),
    ),
    drawnBrush(
        "Fibers",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Fibers,
            sizeJitter = 0.3f,
            angleJitter = 180f,
        ),
    ),
)

/** Liquids and patterns. */
private fun spilledBrushes() = listOf(
    drawnBrush(
        "Leaks",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.4f,
            alphaPreset = PaintAlphaPreset.Leaks,
        ),
    ),
    drawnBrush(
        "Crystals",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1.2f,
            alphaPreset = PaintAlphaPreset.Crystals,
            sizeJitter = 0.4f,
            angleJitter = 180f,
        ),
    ),
    drawnBrush(
        "Dots",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 2f,
            alphaPreset = PaintAlphaPreset.Dots,
        ),
    ),
    drawnBrush(
        "Ink",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.1f,
            alphaPreset = PaintAlphaPreset.Ink,
            sizeJitter = 0.1f,
            angleJitter = 180f,
        ),
    ),
)

/** The tip draws its own edges, so the dab doesn't fade towards them. */
private fun drawnBrush(name: String, stroke: BrushStrokePresetParams) =
    BrushPreset(name = name, builtIn = true, stroke = stroke.copy(falloffOrdinal = EVEN_FALLOFF))
