package com.isycat.dittomat

private const val QUARTER_TURN = 90f

/** Substance's intensities are for images 256 pixels wide, and the nodes here take a part of the whole image. */
private const val SLOPE_SCALE = 0.02f

private fun SbsDraft.similarTo(kind: MatGraphNodeKind, vararg inputs: String) {
    similar = true
    add(kind)
    inputs.forEachIndexed { slot, name -> input(name, slot) }
}

private val PATTERNS: Map<String, SbsDraft.() -> Unit> = mapOf(
    "perlin_noise" to {
        similarTo(MatGraphNodeKind.PerlinNoise)
        param(0, "scale", 32f)
    },
    "cells_1" to {
        similarTo(MatGraphNodeKind.Voronoi)
        param(0, "scale", 32f)
    },
    "checker_1" to {
        similarTo(MatGraphNodeKind.Shape)
        edit { it.withParam(0, CHECKER).withParam(1, 1f).withParam(2, 1f) }
        param(TILING, "tiling", 1f)
    },
    "shape" to {
        similarTo(MatGraphNodeKind.Shape)
        // Square, disc, paraboloid and bell. The others become a square.
        val pattern = SHAPES.getOrElse(number("pattern", 1f).toInt() - 1) { 1f }
        edit { it.withParam(0, pattern).withParam(1, 1f).withParam(2, 1f) }
        param(TILING, "tiling", 1f)
    },
    "gradient_linear_1" to {
        similarTo(MatGraphNodeKind.Gradient)
        edit { it.withParam(1, (QUARTER_TURN + QUARTER_TURN * number("rotation", 0f)).mod(FULL_TURN)) }
        param(2, "tiling", 1f)
    },
    "tile_generator" to {
        similarTo(MatGraphNodeKind.TileGenerator)
        param(0, "x_amount", 10f)
        param(1, "y_amount", 10f)
    },
    "tile_sampler" to {
        similarTo(
            MatGraphNodeKind.TileSampler,
            "pattern_input",
            "scale_map_input",
            "rotation_map_input",
            "mask_map_input",
            "color_map_input",
        )
        param(0, "x_amount", 10f)
        param(1, "y_amount", 10f)
        param(2, "scale", 1f)
    },
)

private const val CHECKER = 6f
private const val TILING = 3
private val SHAPES = listOf(1f, 0f, 3f, 4f)

private val INVERT: SbsDraft.() -> Unit = {
    if (number("invert", 1f) == 0f) {
        passes = "source"
    } else {
        add(MatGraphNodeKind.Invert)
        input("source")
    }
}

private val CHANNELS: Map<String, SbsDraft.() -> Unit> = mapOf(
    "invert_grayscale" to INVERT,
    "invert_color" to INVERT,
    "rgba_split" to {
        "rgba".forEachIndexed { channel, name ->
            outputs[name.toString()] = add(MatGraphNodeKind.ChannelSplit, channel.toFloat())
            input("rgba")
        }
    },
    "rgba_merge" to {
        add(MatGraphNodeKind.RgbaMerge)
        "rgba".forEachIndexed { slot, name -> input(name.toString(), slot) }
    },
    "rgb-a_split" to {
        outputs["rgb"] = add(MatGraphNodeKind.Blend, 0f, 0f, name = "RGB")
        input("rgba")
        outputs["a"] = add(MatGraphNodeKind.ChannelSplit, 3f)
        input("rgba")
    },
    "rgb-a_merge" to {
        val channels = List(3) { channel -> add(MatGraphNodeKind.ChannelSplit, channel.toFloat()).also { input("rgb") } }
        val merge = add(MatGraphNodeKind.RgbaMerge)
        channels.forEachIndexed { slot, node -> connect(node, merge, slot) }
        input("a", 3)
    },
)

private val HIST_SCAN: SbsDraft.() -> Unit = {
    similarTo(MatGraphNodeKind.HistogramScan, "input_1")
    param(0, "position", 0f)
    param(1, "contrast", 0f)
}

private val BLUR: SbsDraft.() -> Unit = {
    similarTo(MatGraphNodeKind.Blur, "source")
    param(0, "intensity", 10f)
}

private val SLOPE_BLUR: SbsDraft.() -> Unit = {
    similarTo(MatGraphNodeKind.SlopeBlur, "source", "effect")
    edit { it.withParam(0, (number("intensity", 10f) * SLOPE_SCALE).coerceIn(0f, 1.5f)) }
    param(1, "samples", 1f)
    // Blur, minimum and maximum have the same order.
    param(2, "mode", 0f)
}

private val NON_UNIFORM_BLUR: SbsDraft.() -> Unit = {
    similarTo(MatGraphNodeKind.NonUniformBlur, "source", "effect")
    param(0, "intensity", 10f)
}

private val HEIGHT_AO: SbsDraft.() -> Unit = { similarTo(MatGraphNodeKind.AoFromHeight, "input") }

private val SHAPING: Map<String, SbsDraft.() -> Unit> = mapOf(
    "histogram_scan" to HIST_SCAN,
    "histogram_range" to {
        similarTo(MatGraphNodeKind.HistogramRange, "input")
        param(0, "range", 0.5f)
        param(1, "position", 0.5f)
    },
    "histogram_select" to {
        similarTo(MatGraphNodeKind.HistogramSelect, "input")
        param(0, "position", 0.5f)
        param(1, "range", 0.25f)
        param(2, "contrast", 0f)
    },
    "auto_levels" to { similarTo(MatGraphNodeKind.AutoLevels, "input") },
    "blur_hq" to BLUR,
    "blur_hq_grayscale" to BLUR,
    "slope_blur" to SLOPE_BLUR,
    "slope_blur_grayscale" to SLOPE_BLUR,
    "slope_blur_grayscale_2" to SLOPE_BLUR,
    "non_uniform_blur" to NON_UNIFORM_BLUR,
    "non_uniform_blur_grayscale" to NON_UNIFORM_BLUR,
    "edge_detect" to {
        similarTo(MatGraphNodeKind.EdgeDetect, "input")
        param(0, "edge_width", 2f)
    },
    "hbao" to HEIGHT_AO,
    "ambient_occlusion_hbao" to HEIGHT_AO,
    "curvature_smooth" to { similarTo(MatGraphNodeKind.CurvatureFromNormal, "input") },
    "normal_combine" to { similarTo(MatGraphNodeKind.NormalCombine, "input", "input_1") },
    "flood_fill" to { similarTo(MatGraphNodeKind.FloodFill, "mask") },
    "flood_fill_to_random_grayscale" to { similarTo(MatGraphNodeKind.FloodFillToRandomGrayscale, "flood_fill") },
    "flood_fill_to_random_color" to { similarTo(MatGraphNodeKind.FloodFillToRandomColor, "flood_fill") },
    "flood_fill_to_gradient_2" to { similarTo(MatGraphNodeKind.FloodFillToGradient, "flood_fill") },
    "flood_fill_to_bbox_size" to { similarTo(MatGraphNodeKind.FloodFillToBBoxSize, "flood_fill") },
    "flood_fill_to_position" to { similarTo(MatGraphNodeKind.FloodFillToPosition, "flood_fill") },
)

/** Nodes from the library that comes with Substance, which its files only name. None of its graphs are used here. */
internal val SBS_LIBRARY: Map<String, SbsDraft.() -> Unit> = buildMap {
    putAll(PATTERNS)
    putAll(CHANNELS)
    putAll(SHAPING)
    for (name in listOf("switch", "switch_grayscale", "switch_color")) {
        put(name) { passes = if (number("switch", 1f) != 0f) "input_1" else "input_2" }
    }
}
