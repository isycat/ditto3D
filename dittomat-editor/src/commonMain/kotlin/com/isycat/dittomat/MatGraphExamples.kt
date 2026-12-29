package com.isycat.dittomat

private const val COLUMN_WIDTH = 190f
private const val ROW_HEIGHT = 135f
private const val MARGIN = 40f

private const val BASE_COLOR = 0
private const val METALLIC = 1
private const val ROUGHNESS = 2
private const val HEIGHT = 3
private const val NORMAL = 4
private const val AO = 5

private const val WEAVE_OUTPUT = 6
private const val WEAVE_LENGTHWISE = 1f
private const val WEAVE_THREAD_TONE = 2f
private const val HEIGHT_BLEND_MASK = 1f

/** Lays out an example graph on a grid. Later nodes connect to earlier ones by the ids that [node] returns. */
private class ExampleGraph {
    var graph = DittoMatGraphData()
        private set

    fun node(kind: MatGraphNodeKind, column: Int, row: Int, inputs: List<Int> = emptyList(), vararg params: Float): Int {
        val (added, id) = graph.addNode(kind, MARGIN + column * COLUMN_WIDTH, MARGIN + row * ROW_HEIGHT)
        graph = added.updateNode(id) { node ->
            val connected = inputs.foldIndexed(node) { slot, target, source -> target.withInput(slot, source) }
            params.foldIndexed(connected) { index, target, value -> target.withParam(index, value) }
        }
        return id
    }

    /** Another output of the same threads as the weave [id]. */
    fun weaveOutput(id: Int, row: Int, output: Float): Int {
        val settings = graph.nodes.first { it.id == id }.params
        val copy = node(MatGraphNodeKind.Weave, 0, row)
        graph = graph.updateNode(copy) { it.copy(params = settings).withParam(WEAVE_OUTPUT, output) }
        return copy
    }

    fun rename(id: Int, name: String) {
        graph = graph.updateNode(id) { it.copy(name = name) }
    }

    fun finish(column: Int, vararg outputs: Pair<Int, Int>): DittoMatGraphData =
        outputs.fold(graph.copy(outputX = MARGIN + column * COLUMN_WIDTH, outputY = MARGIN + ROW_HEIGHT)) { graph, (slot, id) ->
            graph.withOutput(slot, id)
        }
}

/** Planks from tiles, each with its own shade, over continuous grain. */
internal fun woodPlanksGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val planks = node(MatGraphNodeKind.TileGenerator, 0, 0, emptyList(), 4f, 1f, 0f, 0.012f, 0.006f, 0.012f, 0f, 0f, 3f)
    val grain = node(MatGraphNodeKind.WoodGrain, 0, 1, emptyList(), 28f, 0.35f, 3f, 0.035f, 0.8f, 5f)
    val plankIds = node(MatGraphNodeKind.FloodFill, 1, 0, listOf(planks))
    val shades = node(MatGraphNodeKind.FloodFillToRandomGrayscale, 2, 0, listOf(plankIds), 4f)
    val tone = node(MatGraphNodeKind.Function, 2, 1, listOf(grain, shades, planks))
    rename(tone, "Plank Tone")
    val formula = "saturate(a * 0.8 + (b - 0.5) * 0.3) * smoothstep(0, 0.6, c)"
    val color = node(
        MatGraphNodeKind.GradientMap, 3, 0, listOf(tone),
        0.05f, 0.022f, 0.01f, 0.28f, 0.13f, 0.055f, 0.55f, 0.32f, 0.16f, 0.55f,
    )
    val roughness = node(MatGraphNodeKind.Levels, 3, 1, listOf(grain), 0f, 0.5f, 1f, 0.72f, 0.45f)
    val height = node(MatGraphNodeKind.Function, 2, 2, listOf(grain, planks))
    rename(height, "Surface Height")
    val normal = node(MatGraphNodeKind.HeightToNormal, 3, 2, listOf(height), 2f)
    val occlusion = node(MatGraphNodeKind.AoFromHeight, 3, 3, listOf(planks), 4f, 1f)
    finish(column = 4, BASE_COLOR to color, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal, AO to occlusion)
        .updateNode(tone) { it.copy(formula = formula) }
        .updateNode(height) { it.copy(formula = "b * (0.75 + 0.25 * a)") }
}

/** A twill whose threads differ a little in color and stand out by their height. */
internal fun wovenFabricGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val height = node(MatGraphNodeKind.Weave, 0, 0, emptyList(), 2f, 32f, 32f, 0.05f, 0.85f, 0.5f)
    val tone = weaveOutput(height, row = 1, output = WEAVE_THREAD_TONE)
    val lengthwise = weaveOutput(height, row = 2, output = WEAVE_LENGTHWISE)
    val lengthwiseColor = node(MatGraphNodeKind.GradientMap, 1, 1, listOf(tone), 0.02f, 0.04f, 0.1f, 0.05f, 0.1f, 0.22f, 0.1f, 0.18f, 0.34f)
    val crosswiseColor = node(MatGraphNodeKind.GradientMap, 1, 2, listOf(tone), 0.3f, 0.31f, 0.32f, 0.45f, 0.46f, 0.46f, 0.62f, 0.62f, 0.6f)
    val color = node(MatGraphNodeKind.Blend, 2, 1, listOf(crosswiseColor, lengthwiseColor, lengthwise))
    val shade = node(MatGraphNodeKind.Levels, 1, 0, listOf(height), 0f, 0.4f, 1f, 0.35f, 1f)
    val shaded = node(MatGraphNodeKind.Blend, 3, 1, listOf(color, shade), 2f)
    val roughness = node(MatGraphNodeKind.Levels, 2, 0, listOf(height), 0f, 0.5f, 1f, 0.95f, 0.75f)
    val normal = node(MatGraphNodeKind.HeightToNormal, 2, 2, listOf(height), 3f)
    val occlusion = node(MatGraphNodeKind.AoFromHeight, 3, 2, listOf(height), 4f, 1.2f)
    finish(column = 4, BASE_COLOR to shaded, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal, AO to occlusion)
}

/** Paint over steel. Where the noise is highest the paint has chipped off, with rust around the chips. */
internal fun chippedPaintGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val large = node(MatGraphNodeKind.FbmNoise, 0, 0, emptyList(), 5f, 6f, 0.55f, 0f, 3f)
    val cells = node(MatGraphNodeKind.Voronoi, 0, 1, emptyList(), 22f, 1f, 3f, 8f)
    val chipShape = node(MatGraphNodeKind.Blend, 1, 0, listOf(large, cells), 7f, 0.45f)
    val spread = node(MatGraphNodeKind.AutoLevels, 1, 1, listOf(chipShape))
    val chips = node(MatGraphNodeKind.HistogramScan, 2, 0, listOf(spread), 0.32f, 0.96f)
    rename(chips, "Chips")
    val rustArea = node(MatGraphNodeKind.HistogramScan, 2, 1, listOf(spread), 0.42f, 0.75f)
    rename(rustArea, "Rust")
    val paintTone = node(MatGraphNodeKind.FbmNoise, 0, 2, emptyList(), 9f, 5f, 0.5f, 0f, 6f)
    val paint = node(MatGraphNodeKind.GradientMap, 1, 2, listOf(paintTone), 0.035f, 0.16f, 0.15f, 0.05f, 0.23f, 0.21f, 0.09f, 0.3f, 0.27f)
    val rust = node(MatGraphNodeKind.GradientMap, 1, 3, listOf(paintTone), 0.05f, 0.02f, 0.01f, 0.2f, 0.07f, 0.02f, 0.38f, 0.15f, 0.05f)
    val steel = node(MatGraphNodeKind.UniformColor, 2, 3, emptyList(), 0.42f, 0.41f, 0.4f, 1f)
    val stained = node(MatGraphNodeKind.Blend, 3, 1, listOf(paint, rust, rustArea), 0f, 0.7f)
    val color = node(MatGraphNodeKind.Blend, 4, 0, listOf(stained, steel, chips))
    val roughness = node(MatGraphNodeKind.Function, 4, 1, listOf(chips, rustArea, paintTone))
    rename(roughness, "Roughness")
    val height = node(MatGraphNodeKind.Function, 3, 2, listOf(chips, paintTone))
    rename(height, "Paint Thickness")
    val normal = node(MatGraphNodeKind.HeightToNormal, 4, 2, listOf(height), 2.5f)
    finish(column = 5, BASE_COLOR to color, METALLIC to chips, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal)
        .updateNode(roughness) { it.copy(formula = "mix(mix(0.3 + 0.15 * c, 0.85, b * 0.7), 0.4, a)") }
        .updateNode(height) { it.copy(formula = "0.9 - 0.45 * a + 0.05 * b") }
}

/** Steel with scratches, on which rust gathers from the low places upwards. */
internal fun weatheredMetalGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val dents = node(MatGraphNodeKind.FbmNoise, 0, 0, emptyList(), 4f, 6f, 0.5f, 0f, 2f)
    val scratches = node(MatGraphNodeKind.Scratches, 0, 1, emptyList(), 140f, 0.05f, 0.35f, 0.0015f, 20f, 60f, 4f)
    val rustHeight = node(MatGraphNodeKind.FbmNoise, 0, 2, emptyList(), 11f, 7f, 0.62f, 0f, 9f)
    val metalHeight = node(MatGraphNodeKind.Function, 1, 0, listOf(dents, scratches))
    rename(metalHeight, "Metal Height")
    val metal = node(MatGraphNodeKind.GradientMap, 1, 1, listOf(metalHeight), 0.2f, 0.2f, 0.21f, 0.36f, 0.36f, 0.37f, 0.52f, 0.52f, 0.52f)
    val rust =
        node(MatGraphNodeKind.GradientMap, 1, 2, listOf(rustHeight), 0.035f, 0.012f, 0.006f, 0.19f, 0.06f, 0.018f, 0.45f, 0.18f, 0.05f)
    val color = node(MatGraphNodeKind.HeightBlend, 2, 0, listOf(metal, rust, metalHeight, rustHeight), 0.47f, 0.75f)
    val mask = node(MatGraphNodeKind.HeightBlend, 2, 2, listOf(metal, rust, metalHeight, rustHeight), 0.47f, 0.75f, HEIGHT_BLEND_MASK)
    rename(mask, "Rust Mask")
    val metallic = node(MatGraphNodeKind.Invert, 3, 0, listOf(mask))
    val roughness = node(MatGraphNodeKind.Function, 3, 1, listOf(mask, metalHeight, rustHeight))
    rename(roughness, "Roughness")
    val height = node(MatGraphNodeKind.Function, 3, 2, listOf(mask, metalHeight, rustHeight))
    rename(height, "Surface Height")
    val normal = node(MatGraphNodeKind.HeightToNormal, 4, 2, listOf(height), 2f)
    finish(column = 5, BASE_COLOR to color, METALLIC to metallic, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal)
        .updateNode(metalHeight) { it.copy(formula = "saturate(0.35 + 0.5 * a - 0.25 * b)") }
        .updateNode(roughness) { it.copy(formula = "mix(0.5 - 0.2 * b, 0.8 + 0.15 * c, a)") }
        .updateNode(height) { it.copy(formula = "mix(b * 0.5, 0.35 + c * 0.6, a)") }
}

/** Tall plates of bark that split apart along the trunk, which stands upright in the picture. */
internal fun treeBarkGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val edges = node(MatGraphNodeKind.Voronoi, 0, 0, emptyList(), 6f, 0.9f, 2f, 5f)
    val cells = node(MatGraphNodeKind.Voronoi, 0, 1, emptyList(), 6f, 0.9f, 3f, 5f)
    val bend = node(MatGraphNodeKind.FbmNoise, 0, 2, emptyList(), 6f, 7f, 0.55f, 0f, 8f)
    val fibers = node(MatGraphNodeKind.FbmNoise, 0, 3, emptyList(), 9f, 6f, 0.6f, 0f, 14f)
    val plates = node(MatGraphNodeKind.Function, 1, 0, listOf(edges, bend))
    rename(plates, "Plates")
    val plateTone = node(MatGraphNodeKind.Function, 1, 1, listOf(cells, bend))
    rename(plateTone, "Plate Tone")
    val grain = node(MatGraphNodeKind.Function, 1, 2, listOf(fibers, bend))
    rename(grain, "Grain")
    val height = node(MatGraphNodeKind.Function, 2, 0, listOf(plates, plateTone, grain))
    rename(height, "Bark Height")
    val color = node(
        MatGraphNodeKind.GradientMap, 3, 0, listOf(height),
        0.022f, 0.014f, 0.01f, 0.15f, 0.098f, 0.065f, 0.4f, 0.31f, 0.23f, 0.5f,
    )
    val roughness = node(MatGraphNodeKind.Levels, 3, 1, listOf(height), 0f, 0.5f, 1f, 0.96f, 0.78f)
    val normal = node(MatGraphNodeKind.HeightToNormal, 3, 2, listOf(height), 4f)
    val occlusion = node(MatGraphNodeKind.AoFromHeight, 3, 3, listOf(height), 6f, 1.4f)
    val stretched = "a(u * 3 + (b - 0.5) * 0.65, v + (b - 0.5) * 0.35)"
    finish(column = 4, BASE_COLOR to color, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal, AO to occlusion)
        .updateNode(plates) { it.copy(formula = stretched) }
        .updateNode(plateTone) { it.copy(formula = stretched) }
        .updateNode(grain) { it.copy(formula = "a(u * 6 + (b - 0.5) * 0.7, v)") }
        .updateNode(height) { it.copy(formula = "smoothstep(0, 0.4, a) * saturate(0.12 + 0.25 * b + 1.5 * (c - 0.25))") }
}

/** Dry earth in clods, with grit and a few small stones in it. */
internal fun looseDirtGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val clods = node(MatGraphNodeKind.FbmNoise, 0, 0, emptyList(), 7f, 7f, 0.62f, 0f, 21f)
    val grit = node(MatGraphNodeKind.Voronoi, 0, 1, emptyList(), 44f, 1f, 0f, 22f)
    val stones = node(MatGraphNodeKind.Splatter, 0, 2, emptyList(), 150f, 0.005f, 0.02f, 0.5f, 23f)
    val warp = node(MatGraphNodeKind.FbmNoise, 0, 3, emptyList(), 16f, 4f, 0.5f, 0f, 24f)
    val roughStones = node(MatGraphNodeKind.DirectionalWarp, 1, 2, listOf(stones, warp), 0.35f, 40f)
    val height = node(MatGraphNodeKind.Function, 2, 1, listOf(clods, grit, roughStones))
    rename(height, "Dirt Height")
    val soil = node(
        MatGraphNodeKind.GradientMap, 3, 0, listOf(height),
        0.016f, 0.01f, 0.006f, 0.11f, 0.068f, 0.04f, 0.36f, 0.26f, 0.175f, 0.45f,
    )
    val stone = node(MatGraphNodeKind.GradientMap, 2, 2, listOf(roughStones), 0.06f, 0.05f, 0.04f, 0.2f, 0.17f, 0.14f, 0.36f, 0.32f, 0.27f)
    val stoneMask = node(MatGraphNodeKind.HistogramScan, 2, 3, listOf(roughStones), 0.75f, 0.8f)
    rename(stoneMask, "Stones")
    val color = node(MatGraphNodeKind.Blend, 4, 0, listOf(soil, stone, stoneMask), 0f, 0.8f)
    val roughness = node(MatGraphNodeKind.Levels, 3, 1, listOf(stoneMask), 0f, 0.5f, 1f, 0.97f, 0.8f)
    val normal = node(MatGraphNodeKind.HeightToNormal, 3, 2, listOf(height), 2.5f)
    val occlusion = node(MatGraphNodeKind.AoFromHeight, 3, 3, listOf(height), 4f, 1.2f)
    finish(column = 5, BASE_COLOR to color, ROUGHNESS to roughness, HEIGHT to height, NORMAL to normal, AO to occlusion)
        .updateNode(height) { it.copy(formula = "saturate(max((a - 0.5) * 2.6 + 0.62 - 0.45 * b, c * 0.9))") }
}

/** Old grime: worn patches, spots and scuffs. Its height is a picture for masks, light where the grime is thick. */
internal fun grungeGraph(): DittoMatGraphData = with(ExampleGraph()) {
    val patches = node(MatGraphNodeKind.FbmNoise, 0, 0, emptyList(), 4f, 8f, 0.58f, 0f, 31f)
    val wear = node(MatGraphNodeKind.FbmNoise, 0, 1, emptyList(), 13f, 6f, 0.65f, 0f, 32f)
    val spots = node(MatGraphNodeKind.Splatter, 0, 2, emptyList(), 130f, 0.005f, 0.018f, 0.7f, 33f)
    val scuffs = node(MatGraphNodeKind.Scratches, 0, 3, emptyList(), 70f, 0.04f, 0.22f, 0.0015f, 35f, 70f, 34f)
    val brokenSpots = node(MatGraphNodeKind.DirectionalWarp, 1, 2, listOf(spots, wear), 0.4f, 65f)
    val grime = node(MatGraphNodeKind.Function, 2, 1, listOf(patches, wear, brokenSpots, scuffs))
    rename(grime, "Grime")
    val color = node(
        MatGraphNodeKind.GradientMap, 3, 0, listOf(grime),
        0.32f, 0.3f, 0.26f, 0.125f, 0.105f, 0.08f, 0.03f, 0.024f, 0.018f, 0.5f,
    )
    val roughness = node(MatGraphNodeKind.Levels, 3, 1, listOf(grime), 0f, 0.5f, 1f, 0.55f, 0.95f)
    val normal = node(MatGraphNodeKind.HeightToNormal, 3, 2, listOf(grime), 0.8f)
    val thickness = "saturate(max(smoothstep(0.4, 0.62, a * 0.7 + b * 0.3) * (0.4 + b), c) + 0.5 * (b - 0.35) - 0.4 * d)"
    finish(column = 4, BASE_COLOR to color, ROUGHNESS to roughness, HEIGHT to grime, NORMAL to normal)
        .updateNode(grime) { it.copy(formula = thickness) }
}
