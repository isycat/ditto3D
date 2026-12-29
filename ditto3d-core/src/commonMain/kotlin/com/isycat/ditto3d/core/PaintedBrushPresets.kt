package com.isycat.ditto3d.core

/** Brushes with the tips in src/brushTips. */
internal fun paintedBrushPresets(): List<BrushPreset> =
    roughBrushPresets() + softBrushPresets() + wornBrushPresets() + natureBrushPresets() + clothBrushPresets() +
        paintBrushPresets() + penBrushPresets()

private fun roughBrushPresets() = listOf(
    paintedBrush(
        "Chalk",
        BrushStrokePresetParams(
            strength = 1f,
            flow = 0.6f,
            spacing = 0.15f,
            alphaPreset = PaintAlphaPreset.Chalk,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Rough Patch",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.45f,
            alphaPreset = PaintAlphaPreset.RoughPatch,
            sizeJitter = 0.3f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Scales",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.Scales,
            sizeJitter = 0.2f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Splats",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.Splats,
            sizeJitter = 0.5f,
            angleJitter = 180f,
            scatter = 0.5f,
        ),
    ),
)

private fun softBrushPresets() = listOf(
    paintedBrush(
        "Smoke",
        BrushStrokePresetParams(
            strength = 1f,
            flow = 0.15f,
            spacing = 0.2f,
            alphaPreset = PaintAlphaPreset.Smoke,
            sizeJitter = 0.3f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Grass",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.35f,
            alphaPreset = PaintAlphaPreset.Grass,
            sizeJitter = 0.4f,
            angleJitter = 10f,
            scatter = 0.2f,
        ),
    ),
    paintedBrush(
        "Bristles",
        BrushStrokePresetParams(
            strength = 1f,
            flow = 0.07f,
            spacing = 0.04f,
            alphaPreset = PaintAlphaPreset.Bristles,
            followsPath = true,
        ),
    ),
    paintedBrush(
        "Pitted Rock",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.4f,
            alphaPreset = PaintAlphaPreset.PittedRock,
            sizeJitter = 0.2f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Watercolor",
        BrushStrokePresetParams(
            strength = 1f,
            flow = 0.4f,
            spacing = 0.4f,
            alphaPreset = PaintAlphaPreset.Watercolor,
            sizeJitter = 0.4f,
            flowJitter = 0.4f,
            angleJitter = 180f,
        ),
    ),
)

/** Cracks and pits. */
private fun wornBrushPresets() = listOf(
    paintedBrush(
        "Cracked Mud",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.CrackedMud,
            sizeJitter = 0.2f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Concrete Cracks",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.9f,
            alphaPreset = PaintAlphaPreset.ConcreteCracks,
            sizeJitter = 0.3f,
            followsPath = true,
        ),
    ),
    paintedBrush(
        "Rust Pits",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.3f,
            alphaPreset = PaintAlphaPreset.RustPits,
            sizeJitter = 0.3f,
            angleJitter = 180f,
            scatter = 0.2f,
        ),
    ),
)

/** Stones, leaves and bark. */
private fun natureBrushPresets() = listOf(
    paintedBrush(
        "Stone",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.4f,
            alphaPreset = PaintAlphaPreset.Stone,
            sizeJitter = 0.3f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Pebbles",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.Pebbles,
            sizeJitter = 0.2f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Leaf Litter",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.45f,
            alphaPreset = PaintAlphaPreset.LeafLitter,
            sizeJitter = 0.2f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Bark Plates",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.BarkPlates,
            followsPath = true,
        ),
    ),
    paintedBrush(
        "Bark Ridges",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.BarkRidges,
            followsPath = true,
        ),
    ),
)

private fun clothBrushPresets() = listOf(
    paintedBrush(
        "Leather",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.5f,
            alphaPreset = PaintAlphaPreset.Leather,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Linen",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.5f,
            alphaPreset = PaintAlphaPreset.Linen,
        ),
    ),
)

/** Paint as a real brush leaves it. */
private fun paintBrushPresets() = listOf(
    paintedBrush(
        "Worn Paint",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.7f,
            alphaPreset = PaintAlphaPreset.WornPaint,
            sizeJitter = 0.3f,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Painterly",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.12f,
            alphaPreset = PaintAlphaPreset.Painterly,
            followsPath = true,
        ),
    ),
    paintedBrush(
        "Paint Dabs",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.7f,
            alphaPreset = PaintAlphaPreset.Bristles,
            sizeJitter = 0.3f,
            angleJitter = 12f,
            followsPath = true,
            scatter = 0.35f,
        ),
    ),
)

/** Marks of pens and charcoal. */
private fun penBrushPresets() = listOf(
    paintedBrush(
        "Hatching",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.8f,
            alphaPreset = PaintAlphaPreset.Hatching,
            followsPath = true,
        ),
    ),
    paintedBrush(
        "Charcoal",
        BrushStrokePresetParams(
            strength = 1f,
            flow = 0.5f,
            spacing = 0.15f,
            alphaPreset = PaintAlphaPreset.Charcoal,
            angleJitter = 180f,
        ),
    ),
    paintedBrush(
        "Scribbles",
        BrushStrokePresetParams(
            strength = 1f,
            spacing = 1f,
            alphaPreset = PaintAlphaPreset.Scribbles,
            followsPath = true,
        ),
    ),
)

private fun paintedBrush(name: String, stroke: BrushStrokePresetParams) = BrushPreset(name = name, builtIn = true, stroke = stroke)
