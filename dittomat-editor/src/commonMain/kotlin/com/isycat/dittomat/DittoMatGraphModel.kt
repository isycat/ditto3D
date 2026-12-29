package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_OUTPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_PARAM_SLOTS
import kotlinx.serialization.Serializable

enum class MatGraphCategory(val title: String) {
    Generators("Generators"),
    FloodFill("Flood fill"),
    Adjustments("Adjustments"),
    BlursAndWarps("Blurs & warps"),
    Surface("Surface & utility"),
    Graphs("Graphs"),
}

data class MatGraphParamDef(
    val index: Int,
    val label: String,
    val min: Float,
    val max: Float,
    val defaultVal: Float,
    val decimals: Int = 2,
    /** Names of the values 0, 1, 2 and so on, when the parameter picks one of several options. */
    val choices: List<String> = emptyList(),
    /** Whether it is a share, which shows in percent. */
    val share: Boolean = false,
)

private fun choice(index: Int, label: String, default: Int, names: List<String>) =
    MatGraphParamDef(index, label, 0f, names.lastIndex.toFloat(), default.toFloat(), 0, names)

private fun toggle(index: Int, label: String, default: Int = 0) = choice(index, label, default, listOf("Off", "On"))

private val MATERIAL_OUTPUT_NAMES = listOf("Base color", "Metallic", "Roughness", "Height", "Normal", "AO", "Emissive")

private val PARAMS_UNIFORM = listOf(
    MatGraphParamDef(0, "Red", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Green", 0f, 1f, 0.5f),
    MatGraphParamDef(2, "Blue", 0f, 1f, 0.5f),
    MatGraphParamDef(3, "Alpha", 0f, 1f, 1f),
)
private val PARAMS_PERLIN = listOf(
    MatGraphParamDef(0, "Scale", 1f, 64f, 6f, 0),
    MatGraphParamDef(1, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_FBM = listOf(
    MatGraphParamDef(0, "Scale", 1f, 64f, 6f, 0),
    MatGraphParamDef(1, "Octaves", 1f, 8f, 4f, 0),
    MatGraphParamDef(2, "Persistence", 0.1f, 0.95f, 0.5f),
    toggle(3, "Ridged"),
    MatGraphParamDef(4, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_VORONOI = listOf(
    MatGraphParamDef(0, "Scale", 1f, 64f, 6f, 0),
    MatGraphParamDef(1, "Jitter", 0f, 1f, 0.85f),
    choice(2, "Mode", 2, listOf("Nearest point", "Second nearest point", "Edges", "Cells")),
    MatGraphParamDef(3, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_TILE_GEN = listOf(
    MatGraphParamDef(0, "Cols", 1f, 32f, 4f, 0),
    MatGraphParamDef(1, "Rows", 1f, 32f, 4f, 0),
    MatGraphParamDef(2, "Row offset", 0f, 1f, 0.5f),
    MatGraphParamDef(3, "Gap X", 0f, 0.4f, 0.06f),
    MatGraphParamDef(4, "Gap Y", 0f, 0.4f, 0.06f),
    MatGraphParamDef(5, "Bevel", 0f, 0.4f, 0.1f),
    MatGraphParamDef(6, "Lum random", 0f, 1f, 0.25f),
    MatGraphParamDef(7, "Slope random", 0f, 1f, 0.1f),
    MatGraphParamDef(8, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_TILE_SAMPLER = listOf(
    MatGraphParamDef(0, "Cols", 1f, 32f, 4f, 0),
    MatGraphParamDef(1, "Rows", 1f, 32f, 4f, 0),
    MatGraphParamDef(2, "Scale", 0.1f, 2f, 0.9f),
    MatGraphParamDef(3, "Scale rand", 0f, 1f, 0.15f),
    MatGraphParamDef(4, "Rot rand", 0f, 1f, 0.25f),
    MatGraphParamDef(5, "Pos rand", 0f, 1f, 0.15f),
    MatGraphParamDef(6, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_SHAPE = listOf(
    choice(0, "Shape", 0, listOf("Disc", "Square", "Cone", "Paraboloid", "Bell", "Stripes", "Checker", "Hexagon")),
    MatGraphParamDef(1, "Scale", 0.05f, 2f, 0.85f),
    MatGraphParamDef(2, "Sharpness", 0f, 1f, 0.5f),
    MatGraphParamDef(3, "Tiling", 1f, 16f, 1f, 0),
)
private val PARAMS_GRADIENT = listOf(
    choice(0, "Shape", 0, listOf("Linear", "Radial", "Reflected")),
    MatGraphParamDef(1, "Angle deg", 0f, 360f, 0f, 0),
    MatGraphParamDef(2, "Repeat", 0.25f, 16f, 1f),
)
private val PARAMS_SCRATCHES = listOf(
    MatGraphParamDef(0, "Count", 1f, 400f, 90f, 0),
    MatGraphParamDef(1, "Len min", 0.01f, 1f, 0.06f),
    MatGraphParamDef(2, "Len max", 0.02f, 1f, 0.28f),
    MatGraphParamDef(3, "Width", 0.001f, 0.05f, 0.004f, 3),
    MatGraphParamDef(4, "Angle deg", 0f, 360f, 0f, 0),
    MatGraphParamDef(5, "Spread deg", 0f, 180f, 25f, 0),
    MatGraphParamDef(6, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_SPLATTER = listOf(
    MatGraphParamDef(0, "Count", 1f, 300f, 64f, 0),
    MatGraphParamDef(1, "Radius min", 0.005f, 0.3f, 0.02f, 3),
    MatGraphParamDef(2, "Radius max", 0.01f, 0.4f, 0.08f, 3),
    MatGraphParamDef(3, "Lum var", 0f, 1f, 0.4f),
    MatGraphParamDef(4, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_FLOOD_FILL = listOf(MatGraphParamDef(0, "Threshold", 0.01f, 0.99f, 0.25f))
private val PARAMS_SEED_ONLY = listOf(MatGraphParamDef(0, "Seed", 0f, 999f, 7f, 0))
private val PARAMS_FF_GRADIENT = listOf(
    MatGraphParamDef(0, "Angle deg", 0f, 360f, 0f, 0),
    MatGraphParamDef(1, "Angle rand", 0f, 1f, 0.5f),
    MatGraphParamDef(2, "Seed", 0f, 999f, 7f, 0),
)
private val PARAMS_BLEND = listOf(
    choice(
        index = 0,
        label = "Mode",
        default = 0,
        names = listOf(
            "Normal", "Pass through", "Multiply", "Divide", "Add", "Subtract", "Screen", "Overlay",
            "Soft light", "Hard light", "Linear light", "Vivid light", "Pin light", "Color dodge", "Color burn", "Darken",
            "Lighten", "Difference", "Exclusion", "Hue", "Saturation", "Color", "Luminosity", "Normal combine",
        ),
    ),
    MatGraphParamDef(1, "Opacity", 0f, 1f, 1f, share = true),
)
private val PARAMS_LEVELS = listOf(
    MatGraphParamDef(0, "In low", 0f, 0.98f, 0f),
    MatGraphParamDef(1, "In mid", 0.05f, 4f, 0.5f),
    MatGraphParamDef(2, "In high", 0.02f, 1f, 1f),
    MatGraphParamDef(3, "Out low", 0f, 1f, 0f),
    MatGraphParamDef(4, "Out high", 0f, 1f, 1f),
)
private val PARAMS_HIST_SCAN = listOf(
    MatGraphParamDef(0, "Position", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Contrast", 0f, 1f, 0.5f),
)
private val PARAMS_HIST_RANGE = listOf(
    MatGraphParamDef(0, "Range", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Position", 0f, 1f, 0.5f),
)
private val PARAMS_CURVE = listOf(
    MatGraphParamDef(0, "Start Y", 0f, 1f, 0f),
    MatGraphParamDef(1, "Mid1 Y", 0f, 1f, 0.25f),
    MatGraphParamDef(2, "Mid2 Y", 0f, 1f, 0.75f),
    MatGraphParamDef(3, "End Y", 0f, 1f, 1f),
)
private val PARAMS_COLOR_MASK = listOf(
    MatGraphParamDef(0, "Target R", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Target G", 0f, 1f, 0.5f),
    MatGraphParamDef(2, "Target B", 0f, 1f, 0.5f),
    MatGraphParamDef(3, "Range", 0.01f, 1.5f, 0.25f),
    MatGraphParamDef(4, "Softness", 0f, 1f, 0.1f),
)
private val PARAMS_GRADIENT_MAP = listOf(
    MatGraphParamDef(0, "Dark R", 0f, 1f, 0.14f),
    MatGraphParamDef(1, "Dark G", 0f, 1f, 0.12f),
    MatGraphParamDef(2, "Dark B", 0f, 1f, 0.11f),
    MatGraphParamDef(3, "Mid R", 0f, 1f, 0.48f),
    MatGraphParamDef(4, "Mid G", 0f, 1f, 0.42f),
    MatGraphParamDef(5, "Mid B", 0f, 1f, 0.36f),
    MatGraphParamDef(6, "Light R", 0f, 1f, 0.84f),
    MatGraphParamDef(7, "Light G", 0f, 1f, 0.78f),
    MatGraphParamDef(8, "Light B", 0f, 1f, 0.70f),
    MatGraphParamDef(9, "Mid pos", 0.05f, 0.95f, 0.5f),
)
private val PARAMS_HSL = listOf(
    MatGraphParamDef(0, "Hue", -1f, 1f, 0f),
    MatGraphParamDef(1, "Saturation", -1f, 1f, 0f),
    MatGraphParamDef(2, "Lightness", -1f, 1f, 0f),
)
private val PARAMS_SHARPEN = listOf(MatGraphParamDef(0, "Intensity", 0f, 4f, 0.6f))
private val PARAMS_QUANTIZE = listOf(MatGraphParamDef(0, "Steps", 2f, 64f, 6f, 0))
private val PARAMS_MATH = listOf(
    choice(0, "Operation", 2, listOf("Add", "Subtract", "Multiply", "Divide", "Power", "Min", "Max", "Clamp")),
    MatGraphParamDef(1, "Scalar", -4f, 4f, 1f),
)
private val PARAMS_BLUR = listOf(MatGraphParamDef(0, "Radius", 0f, 24f, 2f, 1))
private val PARAMS_DIR_BLUR = listOf(
    MatGraphParamDef(0, "Length", 0f, 32f, 6f, 1),
    MatGraphParamDef(1, "Angle deg", 0f, 360f, 0f, 0),
)
private val PARAMS_NONUNIFORM_BLUR = listOf(MatGraphParamDef(0, "Max radius", 0f, 24f, 6f, 1))
private val PARAMS_SLOPE_BLUR = listOf(
    MatGraphParamDef(0, "Intensity", 0f, 1.5f, 0.15f),
    MatGraphParamDef(1, "Samples", 1f, 24f, 8f, 0),
    MatGraphParamDef(2, "Mode (0-2)", 0f, 2f, 0f, 0),
)
private val PARAMS_WARP = listOf(MatGraphParamDef(0, "Intensity", -0.5f, 0.5f, 0.08f))
private val PARAMS_DIR_WARP = listOf(
    MatGraphParamDef(0, "Intensity", -0.5f, 0.5f, 0.08f),
    MatGraphParamDef(1, "Angle deg", 0f, 360f, 0f, 0),
)
private val PARAMS_MULTI_WARP = listOf(
    MatGraphParamDef(0, "Intensity", 0f, 0.5f, 0.08f),
    MatGraphParamDef(1, "Directions", 2f, 8f, 4f, 0),
    MatGraphParamDef(2, "Mode (0-2)", 0f, 2f, 0f, 0),
)
private val PARAMS_TRANSFORM_2D = listOf(
    MatGraphParamDef(0, "Scale X", 0.1f, 8f, 1f),
    MatGraphParamDef(1, "Scale Y", 0.1f, 8f, 1f),
    MatGraphParamDef(2, "Rotate deg", 0f, 360f, 0f, 0),
    MatGraphParamDef(3, "Offset X", -1f, 1f, 0f),
    MatGraphParamDef(4, "Offset Y", -1f, 1f, 0f),
)
private val PARAMS_DISTANCE = listOf(
    MatGraphParamDef(0, "Max dist", 0.01f, 1.5f, 0.25f),
    toggle(1, "Combine"),
)
private val PARAMS_EDGE_DETECT = listOf(
    MatGraphParamDef(0, "Width", 0.25f, 12f, 1.5f),
    MatGraphParamDef(1, "Roundness", 0f, 1f, 0.2f),
    toggle(2, "Invert"),
)
private val PARAMS_BEVEL = listOf(
    MatGraphParamDef(0, "Distance", 0.005f, 0.5f, 0.08f, 3),
    MatGraphParamDef(1, "Smooth", 0f, 1f, 0.2f),
)
private val PARAMS_HEIGHT_NORMAL = listOf(MatGraphParamDef(0, "Strength", 0f, 12f, 2.5f))
private val PARAMS_CURVATURE = listOf(MatGraphParamDef(0, "Intensity", 0f, 6f, 1.5f))
private val PARAMS_AO_HEIGHT = listOf(
    MatGraphParamDef(0, "Radius", 1f, 24f, 6f, 1),
    MatGraphParamDef(1, "Intensity", 0f, 4f, 1.2f),
)
private val PARAMS_CH_SPLIT = listOf(choice(0, "Channel", 0, listOf("Red", "Green", "Blue", "Alpha")))
private val PARAMS_SUBGRAPH = listOf(
    choice(0, "Preset", 0, listOf("Cobblestone", "Scratched Metal", "Cracked Mud")),
    MatGraphParamDef(1, "Scale", 1f, 16f, 4f, 0),
    MatGraphParamDef(2, "Seed", 0f, 999f, 1f, 0),
    choice(3, "Output", 0, MATERIAL_OUTPUT_NAMES),
)

private val PARAMS_WEAVE = listOf(
    choice(0, "Pattern", 0, listOf("Plain", "Basket", "Twill", "Satin")),
    MatGraphParamDef(1, "Cols", 2f, 256f, 24f, 0),
    MatGraphParamDef(2, "Rows", 2f, 256f, 24f, 0),
    MatGraphParamDef(3, "Gap", 0f, 0.9f, 0.08f),
    MatGraphParamDef(4, "Roundness", 0f, 1f, 0.8f),
    MatGraphParamDef(5, "Fibers", 0f, 1f, 0.3f),
    choice(6, "Output", 0, listOf("Height", "Lengthwise threads", "Thread tone")),
    MatGraphParamDef(7, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_WOOD_GRAIN = listOf(
    MatGraphParamDef(0, "Rings", 1f, 64f, 10f, 0),
    MatGraphParamDef(1, "Waviness", 0f, 1f, 0.4f),
    MatGraphParamDef(2, "Knots", 0f, 16f, 1f, 0),
    MatGraphParamDef(3, "Knot size", 0.01f, 0.4f, 0.08f),
    MatGraphParamDef(4, "Fibers", 0f, 1f, 0.5f),
    MatGraphParamDef(5, "Seed", 0f, 999f, 1f, 0),
)
private val PARAMS_HIST_SELECT = listOf(
    MatGraphParamDef(0, "Position", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Range", 0f, 1f, 0.25f),
    MatGraphParamDef(2, "Contrast", 0f, 1f, 0.5f),
)
private val PARAMS_HEIGHT_BLEND = listOf(
    MatGraphParamDef(0, "Balance", 0f, 1f, 0.5f),
    MatGraphParamDef(1, "Contrast", 0f, 1f, 0.8f),
    choice(2, "Output", 0, listOf("Color", "Mask")),
)
private val PARAMS_FUNCTION = List(FORMULA_VALUE_COUNT) { MatGraphParamDef(FORMULA_VALUE_START + it, "p${it + 1}", -10f, 10f, 0f) }
private val PARAMS_NORMAL_COMBINE = listOf(MatGraphParamDef(0, "Opacity", 0f, 1f, 1f, share = true))
private val PARAMS_MESH_MAP = listOf(
    choice(
        index = 0,
        label = "Map",
        default = 0,
        names = listOf(
            "Ambient occlusion",
            "Curvature",
            "World normal",
            "Tangent normal",
            "Position",
            "Thickness",
            "Bent normal",
            "ID",
            "Height",
        ),
    ),
)
private val PARAMS_NESTED_GRAPH = listOf(choice(0, "Output", 0, MATERIAL_OUTPUT_NAMES))
private val PARAMS_GRAPH_INPUT = listOf(choice(0, "Input", 0, listOf("1", "2", "3", "4", "5")))

private const val CODE_UNIFORM = 0
private const val CODE_PERLIN = 1
private const val CODE_FBM = 2
private const val CODE_VORONOI = 3
private const val CODE_TILE_GEN = 4
private const val CODE_TILE_SAMPLER = 5
private const val CODE_SHAPE = 6
private const val CODE_GRADIENT = 7
private const val CODE_SCRATCHES = 8
private const val CODE_SPLATTER = 9
private const val CODE_FLOOD_FILL = 10
private const val CODE_FF_GRAY = 11
private const val CODE_FF_COLOR = 12
private const val CODE_FF_GRADIENT = 13
private const val CODE_FF_BBOX = 14
private const val CODE_FF_POS = 15
private const val CODE_BLEND = 16
private const val CODE_LEVELS = 17
private const val CODE_AUTO_LEVELS = 18
private const val CODE_HIST_SCAN = 19
private const val CODE_HIST_RANGE = 20
private const val CODE_CURVE = 21
private const val CODE_COLOR_MASK = 22
private const val CODE_GRADIENT_MAP = 23
private const val CODE_HSL = 24
private const val CODE_INVERT = 25
private const val CODE_SHARPEN = 26
private const val CODE_QUANTIZE = 27
private const val CODE_MATH = 28
private const val CODE_BLUR = 29
private const val CODE_DIR_BLUR = 30
private const val CODE_NONUNIFORM_BLUR = 31
private const val CODE_SLOPE_BLUR = 32
private const val CODE_WARP = 33
private const val CODE_DIR_WARP = 34
private const val CODE_MULTI_WARP = 35
private const val CODE_TRANSFORM_2D = 36
private const val CODE_DISTANCE = 37
private const val CODE_EDGE_DETECT = 38
private const val CODE_BEVEL = 39
private const val CODE_HEIGHT_NORMAL = 40
private const val CODE_CURVATURE = 41
private const val CODE_AO_HEIGHT = 42
private const val CODE_CH_SPLIT = 43
private const val CODE_RGBA_MERGE = 44
private const val CODE_SUBGRAPH = 45
private const val CODE_WEAVE = 46
private const val CODE_WOOD_GRAIN = 47
private const val CODE_HIST_SELECT = 48
private const val CODE_HEIGHT_BLEND = 49
private const val CODE_FUNCTION = 50
private const val CODE_NORMAL_COMBINE = 51
private const val CODE_MESH_MAP = 52

// These two never reach the kernel: MatGraphCompiler replaces them by what they contain or stand for.
private const val CODE_NESTED_GRAPH = -1
private const val CODE_GRAPH_INPUT = -2

/** Every node that a material graph can contain. Files store the names, so they must not change. */
@Serializable
enum class MatGraphNodeKind(
    val code: Int,
    val category: MatGraphCategory,
    val label: String,
    val inputs: List<String>,
    val params: List<MatGraphParamDef>,
) {
    UniformColor(CODE_UNIFORM, MatGraphCategory.Generators, "Uniform color", emptyList(), PARAMS_UNIFORM),
    PerlinNoise(CODE_PERLIN, MatGraphCategory.Generators, "Perlin noise", emptyList(), PARAMS_PERLIN),
    FbmNoise(CODE_FBM, MatGraphCategory.Generators, "FBM noise", emptyList(), PARAMS_FBM),
    Voronoi(CODE_VORONOI, MatGraphCategory.Generators, "Voronoi cells", emptyList(), PARAMS_VORONOI),
    TileGenerator(CODE_TILE_GEN, MatGraphCategory.Generators, "Tile generator", emptyList(), PARAMS_TILE_GEN),
    TileSampler(
        CODE_TILE_SAMPLER,
        MatGraphCategory.Generators,
        "Tile sampler",
        listOf("Pattern", "Scale map", "Rot map", "Mask map", "Color map"),
        PARAMS_TILE_SAMPLER,
    ),
    Shape(CODE_SHAPE, MatGraphCategory.Generators, "Shape", emptyList(), PARAMS_SHAPE),
    Gradient(CODE_GRADIENT, MatGraphCategory.Generators, "Gradient", emptyList(), PARAMS_GRADIENT),
    Scratches(CODE_SCRATCHES, MatGraphCategory.Generators, "Scratches", emptyList(), PARAMS_SCRATCHES),
    Splatter(CODE_SPLATTER, MatGraphCategory.Generators, "Splatter", emptyList(), PARAMS_SPLATTER),
    FloodFill(CODE_FLOOD_FILL, MatGraphCategory.FloodFill, "Flood fill", listOf("Mask"), PARAMS_FLOOD_FILL),
    FloodFillToRandomGrayscale(CODE_FF_GRAY, MatGraphCategory.FloodFill, "Flood fill gray", listOf("Flood fill"), PARAMS_SEED_ONLY),
    FloodFillToRandomColor(CODE_FF_COLOR, MatGraphCategory.FloodFill, "Flood fill color", listOf("Flood fill"), PARAMS_SEED_ONLY),
    FloodFillToGradient(CODE_FF_GRADIENT, MatGraphCategory.FloodFill, "Flood fill gradient", listOf("Flood fill"), PARAMS_FF_GRADIENT),
    FloodFillToBBoxSize(CODE_FF_BBOX, MatGraphCategory.FloodFill, "Flood fill size", listOf("Flood fill"), emptyList()),
    FloodFillToPosition(CODE_FF_POS, MatGraphCategory.FloodFill, "Flood fill pos", listOf("Flood fill"), emptyList()),
    Blend(CODE_BLEND, MatGraphCategory.Adjustments, "Blend", listOf("Base", "Top", "Mask"), PARAMS_BLEND),
    Levels(CODE_LEVELS, MatGraphCategory.Adjustments, "Levels", listOf("Input"), PARAMS_LEVELS),
    AutoLevels(CODE_AUTO_LEVELS, MatGraphCategory.Adjustments, "Auto levels", listOf("Input"), emptyList()),
    HistogramScan(CODE_HIST_SCAN, MatGraphCategory.Adjustments, "Histogram scan", listOf("Input"), PARAMS_HIST_SCAN),
    HistogramRange(CODE_HIST_RANGE, MatGraphCategory.Adjustments, "Histogram range", listOf("Input"), PARAMS_HIST_RANGE),
    Curve(CODE_CURVE, MatGraphCategory.Adjustments, "Curve", listOf("Input"), PARAMS_CURVE),
    ColorToMask(CODE_COLOR_MASK, MatGraphCategory.Adjustments, "Color to mask", listOf("Input"), PARAMS_COLOR_MASK),
    GradientMap(CODE_GRADIENT_MAP, MatGraphCategory.Adjustments, "Gradient map", listOf("Input"), PARAMS_GRADIENT_MAP),
    Hsl(CODE_HSL, MatGraphCategory.Adjustments, "HSL", listOf("Input"), PARAMS_HSL),
    Invert(CODE_INVERT, MatGraphCategory.Adjustments, "Invert", listOf("Input"), emptyList()),
    Sharpen(CODE_SHARPEN, MatGraphCategory.Adjustments, "Sharpen", listOf("Input"), PARAMS_SHARPEN),
    Quantize(CODE_QUANTIZE, MatGraphCategory.Adjustments, "Quantize", listOf("Input"), PARAMS_QUANTIZE),
    MathOp(CODE_MATH, MatGraphCategory.Adjustments, "Math op", listOf("A", "B"), PARAMS_MATH),
    Blur(CODE_BLUR, MatGraphCategory.BlursAndWarps, "Blur", listOf("Input"), PARAMS_BLUR),
    DirectionalBlur(CODE_DIR_BLUR, MatGraphCategory.BlursAndWarps, "Directional blur", listOf("Input"), PARAMS_DIR_BLUR),
    NonUniformBlur(
        CODE_NONUNIFORM_BLUR,
        MatGraphCategory.BlursAndWarps,
        "Non-uniform blur",
        listOf("Input", "Intensity map"),
        PARAMS_NONUNIFORM_BLUR,
    ),
    SlopeBlur(CODE_SLOPE_BLUR, MatGraphCategory.BlursAndWarps, "Slope blur", listOf("Input", "Slope"), PARAMS_SLOPE_BLUR),
    Warp(CODE_WARP, MatGraphCategory.BlursAndWarps, "Warp", listOf("Input", "Gradient"), PARAMS_WARP),
    DirectionalWarp(CODE_DIR_WARP, MatGraphCategory.BlursAndWarps, "Directional warp", listOf("Input", "Intensity map"), PARAMS_DIR_WARP),
    MultiDirectionalWarp(
        CODE_MULTI_WARP,
        MatGraphCategory.BlursAndWarps,
        "Multi-dir warp",
        listOf("Input", "Intensity map"),
        PARAMS_MULTI_WARP,
    ),
    Transform2D(CODE_TRANSFORM_2D, MatGraphCategory.Surface, "Transform 2D", listOf("Input"), PARAMS_TRANSFORM_2D),
    Distance(CODE_DISTANCE, MatGraphCategory.Surface, "Distance", listOf("Mask", "Source"), PARAMS_DISTANCE),
    EdgeDetect(CODE_EDGE_DETECT, MatGraphCategory.Surface, "Edge detect", listOf("Input"), PARAMS_EDGE_DETECT),
    Bevel(CODE_BEVEL, MatGraphCategory.Surface, "Bevel", listOf("Input"), PARAMS_BEVEL),
    HeightToNormal(CODE_HEIGHT_NORMAL, MatGraphCategory.Surface, "Height to normal", listOf("Height"), PARAMS_HEIGHT_NORMAL),
    CurvatureFromNormal(CODE_CURVATURE, MatGraphCategory.Surface, "Curvature", listOf("Normal"), PARAMS_CURVATURE),
    AoFromHeight(CODE_AO_HEIGHT, MatGraphCategory.Surface, "AO from height", listOf("Height"), PARAMS_AO_HEIGHT),
    ChannelSplit(CODE_CH_SPLIT, MatGraphCategory.Surface, "Channel split", listOf("Input"), PARAMS_CH_SPLIT),
    RgbaMerge(CODE_RGBA_MERGE, MatGraphCategory.Surface, "RGBA merge", listOf("R", "G", "B", "A"), emptyList()),
    SubGraph(CODE_SUBGRAPH, MatGraphCategory.Surface, "Sub-graph", emptyList(), PARAMS_SUBGRAPH),
    Weave(CODE_WEAVE, MatGraphCategory.Generators, "Weave", emptyList(), PARAMS_WEAVE),
    WoodGrain(CODE_WOOD_GRAIN, MatGraphCategory.Generators, "Wood grain", emptyList(), PARAMS_WOOD_GRAIN),
    MeshMap(CODE_MESH_MAP, MatGraphCategory.Generators, "Mesh map", emptyList(), PARAMS_MESH_MAP),
    HistogramSelect(CODE_HIST_SELECT, MatGraphCategory.Adjustments, "Histogram select", listOf("Input"), PARAMS_HIST_SELECT),
    HeightBlend(
        CODE_HEIGHT_BLEND,
        MatGraphCategory.Adjustments,
        "Height blend",
        listOf("Base", "Top", "Base height", "Top height"),
        PARAMS_HEIGHT_BLEND,
    ),
    Function(CODE_FUNCTION, MatGraphCategory.Adjustments, "Function", listOf("a", "b", "c", "d"), PARAMS_FUNCTION),
    NormalCombine(CODE_NORMAL_COMBINE, MatGraphCategory.Surface, "Normal combine", listOf("Base", "Detail"), PARAMS_NORMAL_COMBINE),
    NestedGraph(CODE_NESTED_GRAPH, MatGraphCategory.Graphs, "Nested graph", emptyList(), PARAMS_NESTED_GRAPH),
    GraphInput(CODE_GRAPH_INPUT, MatGraphCategory.Graphs, "Graph input", emptyList(), PARAMS_GRAPH_INPUT),
}

val MAT_GRAPH_OUTPUT_LABELS: List<String> = MATERIAL_OUTPUT_NAMES

@Serializable
data class MatGraphNode(
    val id: Int,
    val kind: MatGraphNodeKind,
    val x: Float = 0f,
    val y: Float = 0f,
    val inputs: List<Int> = List(MAT_GRAPH_INPUT_SLOTS) { -1 },
    val params: List<Float> = List(MAT_GRAPH_PARAM_SLOTS) { 0f },
    /** A name of the artist's own; blank shows the kind. */
    val name: String = "",
    /** What a function node computes. */
    val formula: String = "",
    /** What a nested graph contains. */
    val graph: DittoMatGraphData? = null,
    /** Parameters that can also be changed from outside the nested graph that holds this node. */
    val exposed: List<Int> = emptyList(),
) {
    fun paramValue(index: Int, fallback: Float): Float = params.getOrElse(index) { fallback }

    fun withParam(index: Int, value: Float): MatGraphNode {
        val next = params.toMutableList()
        while (next.size < MAT_GRAPH_PARAM_SLOTS) next.add(0f)
        if (index in next.indices) next[index] = value
        return copy(params = next)
    }

    fun withInput(slot: Int, sourceNodeId: Int): MatGraphNode {
        val next = inputs.toMutableList()
        while (next.size < MAT_GRAPH_INPUT_SLOTS) next.add(-1)
        if (slot in next.indices) next[slot] = sourceNodeId
        return copy(inputs = next)
    }

    companion object {
        private const val DEFAULT_FORMULA = "a"

        fun defaultFor(id: Int, kind: MatGraphNodeKind, x: Float, y: Float): MatGraphNode {
            val ps = MutableList(MAT_GRAPH_PARAM_SLOTS) { 0f }
            for (pd in kind.params) {
                if (pd.index in ps.indices) ps[pd.index] = pd.defaultVal
            }
            return MatGraphNode(
                id = id,
                kind = kind,
                x = x,
                y = y,
                params = ps,
                formula = if (kind == MatGraphNodeKind.Function) DEFAULT_FORMULA else "",
                graph = if (kind == MatGraphNodeKind.NestedGraph) newNestedGraph() else null,
            )
        }
    }
}

@Serializable
data class DittoMatGraphData(
    val nodes: List<MatGraphNode> = emptyList(),
    val outputs: List<Int> = List(MAT_GRAPH_OUTPUT_SLOTS) { -1 },
    val outputX: Float = DEFAULT_OUT_X,
    val outputY: Float = DEFAULT_OUT_Y,
    val nextId: Int = 1,
) {
    fun withOutput(slot: Int, sourceNodeId: Int): DittoMatGraphData {
        val next = outputs.toMutableList()
        while (next.size < MAT_GRAPH_OUTPUT_SLOTS) next.add(-1)
        if (slot in next.indices) next[slot] = sourceNodeId
        return copy(outputs = next)
    }

    fun addNode(kind: MatGraphNodeKind, x: Float, y: Float): Pair<DittoMatGraphData, Int> {
        val id = nextId
        val node = MatGraphNode.defaultFor(id, kind, x, y)
        return copy(nodes = nodes + node, nextId = id + 1) to id
    }

    fun updateNode(id: Int, transform: (MatGraphNode) -> MatGraphNode): DittoMatGraphData =
        copy(nodes = nodes.map { if (it.id == id) transform(it) else it })

    fun removeNode(id: Int): DittoMatGraphData = copy(
        nodes = nodes.filter { it.id != id }.map { node ->
            node.copy(inputs = node.inputs.map { src -> if (src == id) -1 else src })
        },
        outputs = outputs.map { src -> if (src == id) -1 else src },
    )

    companion object {
        private const val DEFAULT_OUT_X = 760f
        private const val DEFAULT_OUT_Y = 140f
    }
}
