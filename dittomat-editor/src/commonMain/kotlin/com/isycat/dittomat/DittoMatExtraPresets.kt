package com.isycat.dittomat

/**
 * Additional Substance-grade procedural PBR material presets shared across JVM and WebAssembly.
 */
object DittoMatExtraPresets {
    fun all(): List<DittoMatData> = listOf(
        brushedSteel(),
        agedConcrete(),
        mossyStone(),
        terracotta(),
        fromGraph(MatGraphPreset.TreeBark, red = 0.42f, green = 0.35f, blue = 0.28f, roughness = 0.87f),
        fromGraph(MatGraphPreset.LooseDirt, red = 0.40f, green = 0.32f, blue = 0.24f, roughness = 0.95f),
        fromGraph(MatGraphPreset.Grunge, red = 0.45f, green = 0.42f, blue = 0.38f, roughness = 0.75f),
    )

    /**
     * The example graph [preset] as a material. The color and [roughness] stand for it where no picture fits.
     * A brush leaves the height alone, because heights as strong as a graph's would paint a cliff at the edge of a stroke.
     */
    private fun fromGraph(preset: MatGraphPreset, red: Float, green: Float, blue: Float, roughness: Float) = DittoMatData(
        name = preset.label,
        layers = listOf(
            MatLayer(
                id = "graph-base",
                name = preset.label,
                kind = MatLayerKind.Fill,
                baseR = red,
                baseG = green,
                baseB = blue,
                roughness = roughness,
                enableHeight = false,
            ),
        ),
        useGraph = true,
        graph = DittoMatGraphPresets.build(preset),
    )

    private fun brushedSteel(): DittoMatData = DittoMatData(
        name = "Brushed Steel",
        layers = listOf(
            MatLayer(
                id = "steel-base",
                name = "Stainless Steel",
                kind = MatLayerKind.Fill,
                baseR = 0.72f,
                baseG = 0.74f,
                baseB = 0.78f,
                roughness = 0.24f,
                metallic = 0.96f,
            ),
            MatLayer(
                id = "steel-brush",
                name = "Directional Grain",
                kind = MatLayerKind.Generator,
                opacity = 0.34f,
                baseR = 0.60f,
                baseG = 0.62f,
                baseB = 0.66f,
                roughness = 0.42f,
                metallic = 0.96f,
                height = 0.16f,
                generator = MatGeneratorKind.Stripes,
                scale = 24f,
            ),
        ),
    )

    private fun agedConcrete(): DittoMatData = DittoMatData(
        name = "Aged Concrete",
        layers = listOf(
            MatLayer(
                id = "conc-base",
                name = "Cast Concrete",
                kind = MatLayerKind.Fill,
                baseR = 0.56f,
                baseG = 0.56f,
                baseB = 0.55f,
                roughness = 0.84f,
            ),
            MatLayer(
                id = "conc-pits",
                name = "Pore Noise",
                kind = MatLayerKind.Generator,
                opacity = 0.45f,
                blendMode = MatBlendMode.Multiply,
                baseR = 0.44f,
                baseG = 0.43f,
                baseB = 0.42f,
                roughness = 0.92f,
                height = 0.38f,
                generator = MatGeneratorKind.Fbm,
                scale = 12f,
            ),
        ),
    )

    private fun mossyStone(): DittoMatData = DittoMatData(
        name = "Mossy Stone",
        layers = listOf(
            MatLayer(
                id = "stone-base",
                name = "Slate Stone",
                kind = MatLayerKind.Fill,
                baseR = 0.38f,
                baseG = 0.39f,
                baseB = 0.42f,
                roughness = 0.78f,
            ),
            MatLayer(
                id = "stone-voronoi",
                name = "Fracture Cells",
                kind = MatLayerKind.Generator,
                opacity = 0.42f,
                baseR = 0.30f,
                baseG = 0.31f,
                baseB = 0.34f,
                roughness = 0.88f,
                height = 0.45f,
                generator = MatGeneratorKind.Voronoi,
                scale = 8f,
            ),
            MatLayer(
                id = "stone-moss",
                name = "Crevice Moss",
                kind = MatLayerKind.Generator,
                opacity = 0.58f,
                baseR = 0.24f,
                baseG = 0.42f,
                baseB = 0.20f,
                roughness = 0.92f,
                height = 0.22f,
                generator = MatGeneratorKind.DirtCavity,
                maskKind = MatMaskKind.AmbientOcclusion,
                scale = 8f,
            ),
        ),
    )

    private fun terracotta(): DittoMatData = DittoMatData(
        name = "Terracotta",
        layers = listOf(
            MatLayer(
                id = "terra-base",
                name = "Fired Clay",
                kind = MatLayerKind.Fill,
                baseR = 0.74f,
                baseG = 0.36f,
                baseB = 0.24f,
                roughness = 0.72f,
            ),
            MatLayer(
                id = "terra-speckle",
                name = "Kiln Texture",
                kind = MatLayerKind.Generator,
                opacity = 0.32f,
                baseR = 0.58f,
                baseG = 0.27f,
                baseB = 0.18f,
                roughness = 0.86f,
                height = 0.28f,
                generator = MatGeneratorKind.Noise,
                scale = 16f,
            ),
        ),
    )
}
