package com.isycat.dittomat

private const val OUT_BASE = 0
private const val OUT_METALLIC = 1
private const val OUT_ROUGHNESS = 2
private const val OUT_HEIGHT = 3
private const val OUT_NORMAL = 4
private const val OUT_AO = 5

private const val COL_0 = 40f
private const val COL_1 = 230f
private const val COL_2 = 420f
private const val COL_3 = 600f
private const val COL_OUT = 790f
private const val ROW_0 = 40f
private const val ROW_1 = 175f
private const val ROW_2 = 310f
private const val ROW_3 = 445f

private const val PARAM_OUT_LOW = 3
private const val PARAM_OUT_HIGH = 4

private const val COBBLE_ROUGH_LOW = 0.35f
private const val COBBLE_ROUGH_HIGH = 0.85f
private const val COBBLE_NORMAL = 3.0f
private const val COBBLE_AO_RAD = 6.0f
private const val COBBLE_AO_INT = 1.4f

private const val METAL_BASE_R = 0.72f
private const val METAL_BASE_G = 0.74f
private const val METAL_BASE_B = 0.78f
private const val METAL_METALLIC = 0.92f
private const val METAL_BLUR_LEN = 8f
private const val METAL_BLEND_SCREEN = 6f
private const val METAL_BLEND_OPACITY = 0.65f
private const val METAL_ROUGH_LOW = 0.18f
private const val METAL_ROUGH_HIGH = 0.55f
private const val METAL_NORMAL = 1.8f

private const val MUD_VOR_SCALE = 6f
private const val MUD_WARP_INT = 0.08f
private const val MUD_SLOPE_INT = 0.12f
private const val MUD_SCAN_POS = 0.22f
private const val MUD_SCAN_CONTRAST = 0.8f
private const val MUD_BEVEL_DIST = 0.06f
private const val MUD_NORMAL = 3.2f

private const val PEBBLE_SHAPE_PARABOLOID = 3f
private const val PEBBLE_SHAPE_SCALE = 0.8f
private const val PEBBLE_GRID = 5f
private const val PEBBLE_DIST_MAX = 0.25f
private const val PEBBLE_NORMAL = 2.8f

enum class MatGraphPreset(val label: String) {
    Cobblestone("Cobblestone Tiles"),
    ScratchedMetal("Scratched Metal"),
    CrackedMud("Cracked Mud"),
    ScatteredPebbles("Tile Sampler Pebbles"),
    WoodPlanks("Wood Planks"),
    WovenFabric("Woven Fabric"),
    ChippedPaint("Chipped Paint"),
    WeatheredMetal("Weathered Metal"),
    TreeBark("Tree Bark"),
    LooseDirt("Loose Dirt"),
    Grunge("Grunge"),
}

object DittoMatGraphPresets {
    fun build(preset: MatGraphPreset): DittoMatGraphData = when (preset) {
        MatGraphPreset.Cobblestone -> cobblestoneGraph()
        MatGraphPreset.ScratchedMetal -> scratchedMetalGraph()
        MatGraphPreset.CrackedMud -> crackedMudGraph()
        MatGraphPreset.ScatteredPebbles -> scatteredPebblesGraph()
        MatGraphPreset.WoodPlanks -> woodPlanksGraph()
        MatGraphPreset.WovenFabric -> wovenFabricGraph()
        MatGraphPreset.ChippedPaint -> chippedPaintGraph()
        MatGraphPreset.WeatheredMetal -> weatheredMetalGraph()
        MatGraphPreset.TreeBark -> treeBarkGraph()
        MatGraphPreset.LooseDirt -> looseDirtGraph()
        MatGraphPreset.Grunge -> grungeGraph()
    }

    private fun cobblestoneGraph(): DittoMatGraphData {
        var g = DittoMatGraphData(outputX = COL_OUT, outputY = ROW_1)
        val (g1, tiles) = g.addNode(MatGraphNodeKind.TileGenerator, COL_0, ROW_1)
        val (g2, ff) = g1.addNode(MatGraphNodeKind.FloodFill, COL_1, ROW_0)
        val (g3, ffGray) = g2.addNode(MatGraphNodeKind.FloodFillToRandomGrayscale, COL_2, ROW_0)
        val (g4, grad) = g3.addNode(MatGraphNodeKind.GradientMap, COL_3, ROW_0)
        val (g5, rough) = g4.addNode(MatGraphNodeKind.Levels, COL_2, ROW_1)
        val (g6, nrm) = g5.addNode(MatGraphNodeKind.HeightToNormal, COL_3, ROW_2)
        val (g7, ao) = g6.addNode(MatGraphNodeKind.AoFromHeight, COL_3, ROW_3)
        g = g7
            .updateNode(ff) { it.withInput(0, tiles) }
            .updateNode(ffGray) { it.withInput(0, ff) }
            .updateNode(grad) { it.withInput(0, ffGray) }
            .updateNode(rough) {
                it.withInput(0, ffGray).withParam(PARAM_OUT_LOW, COBBLE_ROUGH_LOW).withParam(PARAM_OUT_HIGH, COBBLE_ROUGH_HIGH)
            }
            .updateNode(nrm) { it.withInput(0, tiles).withParam(0, COBBLE_NORMAL) }
            .updateNode(ao) { it.withInput(0, tiles).withParam(0, COBBLE_AO_RAD).withParam(1, COBBLE_AO_INT) }
            .withOutput(OUT_BASE, grad)
            .withOutput(OUT_ROUGHNESS, rough)
            .withOutput(OUT_HEIGHT, tiles)
            .withOutput(OUT_NORMAL, nrm)
            .withOutput(OUT_AO, ao)
        return g
    }

    private fun scratchedMetalGraph(): DittoMatGraphData {
        var g = DittoMatGraphData(outputX = COL_OUT, outputY = ROW_1)
        val (g1, metalCol) = g.addNode(MatGraphNodeKind.UniformColor, COL_0, ROW_0)
        val (g2, scratches) = g1.addNode(MatGraphNodeKind.Scratches, COL_0, ROW_1)
        val (g3, fbm) = g2.addNode(MatGraphNodeKind.FbmNoise, COL_0, ROW_2)
        val (g4, blur) = g3.addNode(MatGraphNodeKind.DirectionalBlur, COL_1, ROW_2)
        val (g5, blend) = g4.addNode(MatGraphNodeKind.Blend, COL_2, ROW_1)
        val (g6, rough) = g5.addNode(MatGraphNodeKind.Levels, COL_3, ROW_1)
        val (g7, nrm) = g6.addNode(MatGraphNodeKind.HeightToNormal, COL_3, ROW_2)
        val (g8, met) = g7.addNode(MatGraphNodeKind.UniformColor, COL_3, ROW_0)
        g = g8
            .updateNode(metalCol) { it.withParam(0, METAL_BASE_R).withParam(1, METAL_BASE_G).withParam(2, METAL_BASE_B) }
            .updateNode(met) { it.withParam(0, METAL_METALLIC).withParam(1, METAL_METALLIC).withParam(2, METAL_METALLIC) }
            .updateNode(blur) { it.withInput(0, fbm).withParam(0, METAL_BLUR_LEN) }
            .updateNode(blend) {
                it.withInput(0, blur).withInput(1, scratches).withParam(0, METAL_BLEND_SCREEN).withParam(1, METAL_BLEND_OPACITY)
            }
            .updateNode(rough) {
                it.withInput(0, blend).withParam(PARAM_OUT_LOW, METAL_ROUGH_LOW).withParam(PARAM_OUT_HIGH, METAL_ROUGH_HIGH)
            }
            .updateNode(nrm) { it.withInput(0, blend).withParam(0, METAL_NORMAL) }
            .withOutput(OUT_BASE, metalCol)
            .withOutput(OUT_METALLIC, met)
            .withOutput(OUT_ROUGHNESS, rough)
            .withOutput(OUT_HEIGHT, blend)
            .withOutput(OUT_NORMAL, nrm)
        return g
    }

    private fun crackedMudGraph(): DittoMatGraphData {
        var g = DittoMatGraphData(outputX = COL_OUT, outputY = ROW_1)
        val (g1, vor) = g.addNode(MatGraphNodeKind.Voronoi, COL_0, ROW_0)
        val (g2, noise) = g1.addNode(MatGraphNodeKind.PerlinNoise, COL_0, ROW_2)
        val (g3, warp) = g2.addNode(MatGraphNodeKind.DirectionalWarp, COL_1, ROW_0)
        val (g4, slope) = g3.addNode(MatGraphNodeKind.SlopeBlur, COL_2, ROW_0)
        val (g5, scan) = g4.addNode(MatGraphNodeKind.HistogramScan, COL_2, ROW_1)
        val (g6, bevel) = g5.addNode(MatGraphNodeKind.Bevel, COL_3, ROW_1)
        val (g7, color) = g6.addNode(MatGraphNodeKind.GradientMap, COL_3, ROW_0)
        val (g8, nrm) = g7.addNode(MatGraphNodeKind.HeightToNormal, COL_3, ROW_2)
        g = g8
            .updateNode(vor) { it.withParam(0, MUD_VOR_SCALE).withParam(2, 2f) }
            .updateNode(warp) { it.withInput(0, vor).withInput(1, noise).withParam(0, MUD_WARP_INT) }
            .updateNode(slope) { it.withInput(0, warp).withInput(1, noise).withParam(0, MUD_SLOPE_INT) }
            .updateNode(scan) { it.withInput(0, slope).withParam(0, MUD_SCAN_POS).withParam(1, MUD_SCAN_CONTRAST) }
            .updateNode(bevel) { it.withInput(0, scan).withParam(0, MUD_BEVEL_DIST) }
            .updateNode(color) { it.withInput(0, bevel) }
            .updateNode(nrm) { it.withInput(0, bevel).withParam(0, MUD_NORMAL) }
            .withOutput(OUT_BASE, color)
            .withOutput(OUT_HEIGHT, bevel)
            .withOutput(OUT_NORMAL, nrm)
        return g
    }

    private fun scatteredPebblesGraph(): DittoMatGraphData {
        var g = DittoMatGraphData(outputX = COL_OUT, outputY = ROW_1)
        val (g1, shape) = g.addNode(MatGraphNodeKind.Shape, COL_0, ROW_0)
        val (g2, noise) = g1.addNode(MatGraphNodeKind.PerlinNoise, COL_0, ROW_2)
        val (g3, sampler) = g2.addNode(MatGraphNodeKind.TileSampler, COL_1, ROW_0)
        val (g4, dist) = g3.addNode(MatGraphNodeKind.Distance, COL_2, ROW_0)
        val (g5, edge) = g4.addNode(MatGraphNodeKind.EdgeDetect, COL_2, ROW_2)
        val (g6, color) = g5.addNode(MatGraphNodeKind.GradientMap, COL_3, ROW_0)
        val (g7, nrm) = g6.addNode(MatGraphNodeKind.HeightToNormal, COL_3, ROW_1)
        g = g7
            .updateNode(shape) { it.withParam(0, PEBBLE_SHAPE_PARABOLOID).withParam(1, PEBBLE_SHAPE_SCALE) }
            .updateNode(sampler) { it.withInput(0, shape).withInput(1, noise).withParam(0, PEBBLE_GRID).withParam(1, PEBBLE_GRID) }
            .updateNode(dist) { it.withInput(0, sampler).withParam(0, PEBBLE_DIST_MAX) }
            .updateNode(edge) { it.withInput(0, sampler) }
            .updateNode(color) { it.withInput(0, dist) }
            .updateNode(nrm) { it.withInput(0, dist).withParam(0, PEBBLE_NORMAL) }
            .withOutput(OUT_BASE, color)
            .withOutput(OUT_ROUGHNESS, edge)
            .withOutput(OUT_HEIGHT, dist)
            .withOutput(OUT_NORMAL, nrm)
        return g
    }
}
