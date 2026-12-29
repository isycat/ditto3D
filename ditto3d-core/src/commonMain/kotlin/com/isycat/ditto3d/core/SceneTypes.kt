package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable
import kotlin.math.sqrt

@Serializable
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float): Vec3 = Vec3(x * scale, y * scale, z * scale)

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        x = y * other.z - z * other.y,
        y = z * other.x - x * other.z,
        z = x * other.y - y * other.x,
    )

    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val len = length()
        return if (len > EPSILON) Vec3(x / len, y / len, z / len) else ZERO
    }

    companion object {
        private const val EPSILON = 1e-8f
        val ZERO: Vec3 = Vec3(0f, 0f, 0f)
        val ONE: Vec3 = Vec3(1f, 1f, 1f)
        val UNIT_X: Vec3 = Vec3(1f, 0f, 0f)
        val UNIT_Y: Vec3 = Vec3(0f, 1f, 0f)
        val UNIT_Z: Vec3 = Vec3(0f, 0f, 1f)
    }
}

@Serializable
data class BoundingBox(val min: Vec3, val max: Vec3) {
    val center: Vec3
        get() = Vec3((min.x + max.x) * 0.5f, (min.y + max.y) * 0.5f, (min.z + max.z) * 0.5f)

    val size: Vec3
        get() = max - min

    val radius: Float
        get() = size.length() * 0.5f

    companion object {
        val UNIT: BoundingBox = BoundingBox(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f))
    }
}

enum class SceneObjectKind {
    Mesh,
    Group,
    Skeleton,
    Light,
    Camera,
    ConstructionPlane,
    ConstructionLine,
    ConstructionPoint,
}

enum class MacroMode {
    Model,
    Uv,
    Nodes,
    Rig,
}

enum class ModelToolMode {
    MeshEdit,
    Sculpt,
    Paint,
}

enum class EditContext {
    Scene,
    Object,
    Vertex,
    Edge,
    Face,
    Sculpt,
    Paint,
    Pose,
}

val EditContext.isSubElement: Boolean get() = this == EditContext.Vertex || this == EditContext.Edge || this == EditContext.Face

enum class GizmoMode {
    Select,
    Move,
    Rotate,
    Scale,
}

enum class SelectToolKind {
    Box,
    Circle,
    Lasso,
}

enum class SymmetryLinkMode {
    Linked,
    Custom,
    Off,
}

enum class SymmetryKind(val label: String) {
    Planar("Planar"),
    Radial("Radial"),
}

/**
 * Unified, configurable, resettable 3D symmetry shared across Sculpt, Paint, and Edit modes:
 * supports Planar mirroring across YZ (X), XZ (Y), and XY (Z) planes OR N-fold Radial symmetry
 * around X, Y, or Z (`0` = off, `2..16`), custom origin, and translucent 3D plane preview.
 */
data class SymmetrySettings(
    val kind: SymmetryKind = SymmetryKind.Planar,
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val mirrorZ: Boolean = false,
    val radialCount: Int = 0,
    val radialAxis: Int = 1,
    val origin: Vec3 = Vec3.ZERO,
    val showPlane: Boolean = true,
) {
    val axisMask: Int
        get() = if (kind == SymmetryKind.Planar) {
            (if (mirrorX) 1 else 0) or (if (mirrorY) 2 else 0) or (if (mirrorZ) 4 else 0)
        } else {
            0
        }

    val effectiveRadialCount: Int
        get() = if (kind == SymmetryKind.Radial && radialCount >= 2) radialCount else 1

    val anyActive: Boolean
        get() = axisMask != 0 || effectiveRadialCount > 1

    fun reset(): SymmetrySettings = SymmetrySettings()
}

enum class ShadingMode {
    StudioPbr,
    MatCap,
    Wireframe,
    XRay,
    SculptClay,
    SolidSimple,
}

enum class ProjectionMode {
    Perspective,
    Orthographic,
    PerspectiveWithOrthoFaces,
}

enum class OrbitAbout {
    Selection,
    Cursor,
    View,
}

enum class OrbitStyle {
    Turntable,
    Trackball,
}

private const val MM_IN_METERS = 0.001
private const val CM_IN_METERS = 0.01
private const val KM_IN_METERS = 1000.0
private const val INCH_IN_METERS = 0.0254

enum class LengthUnit(val suffix: String, val metersPerUnit: Double) {
    Millimeters("mm", MM_IN_METERS),
    Centimeters("cm", CM_IN_METERS),
    Meters("m", 1.0),
    Kilometers("km", KM_IN_METERS),
    Inches("in", INCH_IN_METERS),
    ;

    companion object {
        val METRIC_OPTIONS: List<LengthUnit> = listOf(Millimeters, Centimeters, Meters, Kilometers)
    }
}

enum class ActiveToolKind {
    None,
    Move,
    Rotate,
    Scale,
    Extrude,
    Bevel,
    LoopCut,
    SculptDraw,
    SculptClay,
    SculptSmooth,
    SculptGrab,
    PaintBrush,
}

data class ActiveToolState(val kind: ActiveToolKind = ActiveToolKind.None, val radius: Float = 0.25f, val strength: Float = 0.5f) {
    val isOpen: Boolean get() = kind != ActiveToolKind.None
}

/** One of the materials of a mesh. Faces of a material that [hidesBacks] don't show where they are seen from behind. */
data class MaterialSlot(val name: String, val hidesBacks: Boolean)

/** One way that a mesh is painted, such as a variant in other colors. Its [id] stays with it whatever becomes of the others. */
@Serializable
data class PaintLook(val id: Int, val name: String)

data class SceneObjectInfo(
    val id: Long,
    val name: String,
    val kind: SceneObjectKind = SceneObjectKind.Mesh,
    val parentId: Long? = null,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val collapsed: Boolean = false,
    val location: Vec3 = Vec3.ZERO,
    val rotationDeg: Vec3 = Vec3.ZERO,
    val scale: Vec3 = Vec3.ONE,
    val vertexCount: Int = 0,
    val triangleCount: Int = 0,
    val edgeCount: Int = 0,
    val bounds: BoundingBox = BoundingBox.UNIT,
    /** In the order of the mesh. A mesh without materials has one that has no name. */
    val materials: List<MaterialSlot> = emptyList(),
    val construction: ConstructionData? = null,
    val targetGroupId: Long? = null,
    /** Whether a skeleton was taken off its mesh. It then holds none, also not one that it shares a group with. */
    val detached: Boolean = false,
    /** The materials of a mesh that has paint layers for each of them. Empty where one set of layers covers the whole mesh. */
    val paintSlots: List<String> = emptyList(),
    /** The looks of a mesh, each painted by itself. Empty for a mesh with only one. */
    val looks: List<PaintLook> = emptyList(),
    /** The id of the look that shows. */
    val look: Int = 0,
) {
    val isMesh: Boolean get() = kind == SceneObjectKind.Mesh
    val isConstruction: Boolean
        get() = kind == SceneObjectKind.ConstructionPlane ||
            kind == SceneObjectKind.ConstructionLine ||
            kind == SceneObjectKind.ConstructionPoint
}

enum class TopMenuPlacement {
    NextToModePill,
    TopLeftAfterHierarchy,
}

@Serializable
data class ViewportPreferencesState(
    val projection: ProjectionMode = ProjectionMode.PerspectiveWithOrthoFaces,
    val orthoWhenFaceOn: Boolean = false,
    val orbitAbout: OrbitAbout = OrbitAbout.Selection,
    val shading: ShadingMode = ShadingMode.StudioPbr,
    val shadingEdit: ShadingMode = ShadingMode.SolidSimple,
    val shadingSculpt: ShadingMode = ShadingMode.SculptClay,
    val shadingPaint: ShadingMode = ShadingMode.StudioPbr,
    val shadingOther: ShadingMode = ShadingMode.StudioPbr,
    val showGrid: Boolean = true,
    val showGridEdit: Boolean = true,
    val showGridSculpt: Boolean = false,
    val showGridPaint: Boolean = false,
    val showGridRig: Boolean = true,
    /** Whether the grid shows only around the objects. */
    val dynamicGrid: Boolean = true,
    /** How strong the lines of every grid are, from 0, where none is drawn, to 1. */
    val gridOpacity: Float = 0.2f,
    /** Whether a soft light shows behind the model outside Sculpt and Paint, where a document does not say. */
    val showBackground: Boolean = false,
    val showBackgroundHere: Boolean? = null,
    val showBackgroundSculpt: Boolean = true,
    val showBackgroundPaint: Boolean = true,
    /** Whether meshes show their paint. Paint mode always does. */
    val showPaint: Boolean = true,
    val showPaintEdit: Boolean = true,
    val showPaintSculpt: Boolean = true,
    /** How strong the wireframe over the model is. UV mode shows it from the start, as seams are cut along the edges. */
    val wireframe: ModeShares = ModeShares(uv = 1f),
    /** What turning the wireframe on again comes back to. */
    val wireframeLastOn: ModeShares = ModeShares.everywhere(1f),
    /** How strong the bones over the model are. */
    val bones: ModeShares = ModeShares.everywhere(1f),
    /** Only read, from when the wireframe was on or off: in UV mode, and in all others. */
    val showWireframeOverlay: Boolean? = null,
    val showWireframeUv: Boolean? = null,
    val backfaceCulling: Boolean = false,
    val xraySelection: Boolean = false,
    val orbitStyle: OrbitStyle = OrbitStyle.Turntable,
    val gizmoScale: Float = 1.0f,
    val brushSelectRadiusPx: Float = 36f,
    val lengthUnit: LengthUnit = LengthUnit.Centimeters,
    val bloom: Boolean = true,
    val topMenuPlacement: TopMenuPlacement = TopMenuPlacement.NextToModePill,
) {
    fun shadingFor(macro: MacroMode, tool: ModelToolMode): ShadingMode = when (macro) {
        MacroMode.Model -> when (tool) {
            ModelToolMode.MeshEdit -> shadingEdit
            ModelToolMode.Sculpt -> shadingSculpt
            ModelToolMode.Paint -> shadingPaint
        }
        else -> shadingOther
    }

    fun withShadingFor(macro: MacroMode, tool: ModelToolMode, mode: ShadingMode): ViewportPreferencesState = when (macro) {
        MacroMode.Model -> when (tool) {
            ModelToolMode.MeshEdit -> copy(shadingEdit = mode, shading = mode)
            ModelToolMode.Sculpt -> copy(shadingSculpt = mode, shading = mode)
            ModelToolMode.Paint -> copy(shadingPaint = mode, shading = mode)
        }
        else -> copy(shadingOther = mode, shading = mode)
    }

    fun showGridFor(macro: MacroMode, tool: ModelToolMode): Boolean = when (macro) {
        MacroMode.Rig -> showGridRig
        MacroMode.Model -> when (tool) {
            ModelToolMode.MeshEdit -> showGridEdit
            ModelToolMode.Sculpt -> showGridSculpt
            ModelToolMode.Paint -> showGridPaint
        }
        else -> showGrid
    }

    fun withGridToggled(macro: MacroMode, tool: ModelToolMode): ViewportPreferencesState = when (macro) {
        MacroMode.Rig -> copy(showGridRig = !showGridRig)
        MacroMode.Model -> when (tool) {
            ModelToolMode.MeshEdit -> copy(showGridEdit = !showGridEdit, showGrid = !showGridEdit)
            ModelToolMode.Sculpt -> copy(showGridSculpt = !showGridSculpt)
            ModelToolMode.Paint -> copy(showGridPaint = !showGridPaint)
        }
        else -> copy(showGrid = !showGrid)
    }

    /** [preferred] is what Preferences say for the modes where the document has not been told otherwise. */
    fun showBackgroundFor(macro: MacroMode, tool: ModelToolMode, preferred: Boolean): Boolean = when {
        macro != MacroMode.Model || tool == ModelToolMode.MeshEdit -> showBackgroundHere ?: preferred
        tool == ModelToolMode.Sculpt -> showBackgroundSculpt
        else -> showBackgroundPaint
    }

    fun withBackgroundToggled(macro: MacroMode, tool: ModelToolMode, preferred: Boolean): ViewportPreferencesState {
        val next = !showBackgroundFor(macro, tool, preferred)
        return when {
            macro != MacroMode.Model || tool == ModelToolMode.MeshEdit -> copy(showBackgroundHere = next)
            tool == ModelToolMode.Sculpt -> copy(showBackgroundSculpt = next)
            else -> copy(showBackgroundPaint = next)
        }
    }

    /** The grid where it shows from the start: everywhere but in Sculpt and Paint, which have it off. */
    fun withGrid(on: Boolean): ViewportPreferencesState = copy(showGrid = on, showGridEdit = on, showGridRig = on)

    /** How the modes that show materials look. Edit and Sculpt keep looks of their own. */
    fun withMaterialShading(mode: ShadingMode): ViewportPreferencesState = copy(shading = mode, shadingPaint = mode, shadingOther = mode)
}

fun ViewportPreferencesState.showPaintFor(macro: MacroMode, tool: ModelToolMode): Boolean = when {
    macro != MacroMode.Model -> showPaint
    tool == ModelToolMode.MeshEdit -> showPaintEdit
    tool == ModelToolMode.Sculpt -> showPaintSculpt
    else -> true
}

fun ViewportPreferencesState.withPaintToggled(macro: MacroMode, tool: ModelToolMode): ViewportPreferencesState = when {
    macro != MacroMode.Model -> copy(showPaint = !showPaint)
    tool == ModelToolMode.MeshEdit -> copy(showPaintEdit = !showPaintEdit)
    tool == ModelToolMode.Sculpt -> copy(showPaintSculpt = !showPaintSculpt)
    else -> this
}

enum class SculptAlphaPreset {
    None,
    Soft,
    Hard,
    Slash,
    Star,
    Rivet,
    Scales,
    Cracks,
    Bricks,
    SkinPores,
    Weave,
}

data class ProportionalEditState(
    val enabled: Boolean = false,
    val radius: Float = 0.65f,
    val falloffOrdinal: Int = 0,
    val connectedOnly: Boolean = false,
)

/** How many edges of dynamic detail lie along the radius of a brush until a detail is set. */
private const val USUAL_EDGES_PER_RADIUS = 40f

data class BrushPreferencesState(
    val radius: Float = 0.35f,
    val strength: Float = 0.35f,
    val dyntopoEnabled: Boolean = false,
    /** The edge length of dynamic detail that was set, or null while it follows the size of the brush. */
    val dyntopoDetailSize: Float? = null,
    val remeshOnlyLowers: Boolean = false,
    /** The voxel size that was set, or null while it follows the size of the model. */
    val voxelRemeshSize: Float? = null,
    val falloffOrdinal: Int = 0,
    val falloffHardness: Float = 0f,
    val alphaPreset: SculptAlphaPreset = SculptAlphaPreset.None,
    val customAlphaName: String? = null,
    val pressureAffectsRadius: Boolean = true,
    val pressureAffectsStrength: Boolean = true,
    val lazyMouseSmoothing: Float = 0f,
    val sizeJitter: Float = 0f,
    val strengthJitter: Float = 0f,
    val scatter: Float = 0f,
    val topologyRake: Float = 0f,
    val cavityMaskFactor: Float = 2.5f,
    val meshFilterStrength: Float = 0.35f,
    val strokeSpacing: Float = 0.07f,
    val frontFacesOnly: Boolean = true,
    val maskErase: Boolean = false,
    val maskEnabled: Boolean = true,
    val autoMaskFlags: Int = 0,
    val symmetryX: Boolean = false,
    val symmetryY: Boolean = false,
    val symmetryZ: Boolean = false,
    val symmetryLink: SymmetryLinkMode = SymmetryLinkMode.Linked,
    val customSymmetry: SymmetrySettings = SymmetrySettings(),
) {
    val symmetryMask: Int
        get() = (if (symmetryX) 1 else 0) or (if (symmetryY) 2 else 0) or (if (symmetryZ) 4 else 0)

    /** The edge length that dynamic detail cuts to. */
    val detailEdge: Float
        get() = dyntopoDetailSize ?: (radius / USUAL_EDGES_PER_RADIUS)

    val lazyMouse: Boolean
        get() = lazyMouseSmoothing > 0.001f

    fun effectiveSymmetry(sceneSymmetry: SymmetrySettings): SymmetrySettings = when (symmetryLink) {
        SymmetryLinkMode.Linked -> sceneSymmetry
        SymmetryLinkMode.Custom -> customSymmetry
        SymmetryLinkMode.Off -> SymmetrySettings(showPlane = false)
    }
}

enum class PaintToolKind {
    Brush,
    Eraser,
    Smudge,
    Clone,
    Stencil,
    PolygonFill,
    MaskPaint,
    Eyedropper,
}

enum class PaintStencilPattern(val label: String) {
    Checker("Checker"),
    Vents("Slotted vents"),
    HexGrid("Hex grid"),
    Rivets("Rivets"),
    Stripes("Hazard stripes"),
    ;

    val code: Int get() = ordinal
}

enum class AnchorMaskChannel(val label: String) {
    Mask("Mask"),
    BaseColor("Base color"),
    Height("Height"),
    Roughness("Roughness"),
    Metallic("Metallic"),
    ;

    val code: Int get() = ordinal
}

enum class PaintColorDepth(val label: String) {
    Bit8("8-bit"),
    Bit16("16-bit"),
    Float32("32-bit HDR"),
    ;

    val code: Int get() = ordinal
}

enum class PaintColorSpace(val label: String) {
    Srgb("sRGB"),
    Linear("Linear"),
    AcesCg("ACEScg"),
    ;

    val code: Int get() = ordinal
}

/** All 24 Substance Painter / Photoshop blend modes mapped 1:1 to `dittomesh` `LayerBlendMode` ordinals `0..23`. */
enum class PaintBlendMode(val label: String) {
    Normal("Normal"),
    PassThrough("Pass through"),
    Multiply("Multiply"),
    Divide("Divide"),
    Add("Linear dodge (add)"),
    Subtract("Subtract"),
    Screen("Screen"),
    Overlay("Overlay"),
    SoftLight("Soft light"),
    HardLight("Hard light"),
    LinearLight("Linear light"),
    VividLight("Vivid light"),
    PinLight("Pin light"),
    ColorDodge("Color dodge"),
    ColorBurn("Color burn"),
    Darken("Darken"),
    Lighten("Lighten"),
    Difference("Difference"),
    Exclusion("Exclusion"),
    Hue("Hue"),
    Saturation("Saturation"),
    Color("Color"),
    Luminosity("Luminosity"),
    NormalCombine("Normal combine"),
    ;

    val code: Int get() = ordinal

    companion object {
        fun fromCode(code: Int): PaintBlendMode = entries.getOrElse(code) { Normal }

        /** Photoshop / Affinity ordering: normal, darken, lighten, contrast, inversion, component, normal-map. */
        val ordered: List<PaintBlendMode> = listOf(
            Normal, PassThrough,
            Darken, Multiply, ColorBurn,
            Lighten, Screen, ColorDodge, Add,
            Overlay, SoftLight, HardLight, VividLight, LinearLight, PinLight,
            Difference, Exclusion, Subtract, Divide,
            Hue, Saturation, Color, Luminosity,
            NormalCombine,
        )

        /** First mode of each category in [ordered]; a menu draws a separator before it. */
        val categoryStarts: Set<PaintBlendMode> = setOf(Darken, Lighten, Overlay, Difference, Hue, NormalCombine)
    }
}

enum class PaintAlphaPreset(val label: String) {
    None("Soft Round (default)"),
    HardRound("Hard Round"),
    Square("Square"),
    Grunge("Grunge"),
    Splatter("Splatter"),
    Scratches("Scratches"),
    Bolts("Bolts"),
    Weave("Weave"),
    Dirt("Dirt"),
    Specks("Specks"),
    Smears("Smears"),
    Bark("Bark"),
    BarkCracks("Bark Cracks"),
    Blot("Blot"),
    FineLines("Fine Lines"),
    Chalk("Chalk"),
    RoughPatch("Rough Patch"),
    Scales("Scales"),
    Splats("Splats"),
    Smoke("Smoke"),
    Grass("Grass"),
    Bristles("Bristles"),
    PittedRock("Pitted Rock"),
    Watercolor("Watercolor"),
    SpongeBlots("Sponge Blots"),
    Drops("Drops"),
    Stitch("Stitch"),
    CrossStitch("Cross Stitch"),
    Zigzag("Zigzag"),
    Zipper("Zipper"),
    Rope("Rope"),
    Chain("Chain"),
    Leaf("Leaf"),
    Twig("Twig"),
    Footprints("Footprints"),
    Nail("Nail"),
    Screw("Screw"),
    Arrow("Arrow"),
    Veins("Veins"),
    SkinPores("Skin Pores"),
    Wrinkles("Wrinkles"),
    Leaks("Leaks"),
    Fibers("Fibers"),
    Crystals("Crystals"),
    Dots("Dots"),
    Ink("Ink"),
    CrackedMud("Cracked Mud"),
    ConcreteCracks("Concrete Cracks"),
    RustPits("Rust Pits"),
    Stone("Stone"),
    Pebbles("Pebbles"),
    LeafLitter("Leaf Litter"),
    BarkPlates("Bark Plates"),
    BarkRidges("Bark Ridges"),
    Leather("Leather"),
    Linen("Linen"),
    Hatching("Hatching"),
    WornPaint("Worn Paint"),
    Painterly("Painterly"),
    Charcoal("Charcoal"),
    Scribbles("Scribbles"),
}

private const val EXPORT_STANDARD_CODE = -1
private const val EXPORT_EXR_CODE = -2
private const val EXPORT_WEBP_CODE = -3
private const val EXPORT_MTLX_CODE = -4
private const val EXPORT_ORM_CODE = 0
private const val EXPORT_MASKMAP_CODE = 1
private const val EXPORT_GLTF_CODE = 2

enum class PbrExportPreset(val label: String, val packCode: Int) {
    StandardPbr("Standard PBR (PNG)", EXPORT_STANDARD_CODE),
    StandardWebp("Standard PBR (WebP)", EXPORT_WEBP_CODE),
    UnrealOrm("Unreal Engine (ORM)", EXPORT_ORM_CODE),
    UnityMaskMap("Unity HDRP/URP (MaskMap)", EXPORT_MASKMAP_CODE),
    GltfMetallicRoughness("glTF 2.0 (MetalRough)", EXPORT_GLTF_CODE),
    OpenExr16("OpenEXR 16-bit HDR", EXPORT_EXR_CODE),
    OpenPbrMaterialX("OpenPBR MaterialX (.mtlx)", EXPORT_MTLX_CODE),
}

enum class SmartMaterialPreset(val label: String) {
    PaintedMetalEdgeWear("Painted Metal (Edge Wear)"),
    WeatheredRust("Weathered Rust"),
    WornLeather("Worn Leather"),
    MossyStone("Mossy Stone"),
    MuddySteel("Muddy Steel"),
    ScratchedChrome("Scratched Chrome"),
    StreakedConcrete("Rain-Streaked Concrete"),
    DustyPlastic("Dusty Plastic"),
}

enum class ParticleBrushKind {
    RainDrips,
    Leaks,
    Dust,
    Fracture,
    ;

    val code: Int get() = ordinal
}

enum class FillProjectionKind {
    Uv,
    Triplanar,
    Planar,
    Cylindrical,
    Spherical,
    ;

    val code: Int get() = ordinal
}

enum class BrushAlignmentMode {
    MaterialDefault,
    BrushAligned,
    ModelAligned,
    WorldAligned,
    Uv,
}

enum class PolygonFillModeKind(val label: String) {
    Triangle("Triangle"),
    Face("Polygon"),
    UvIsland("UV island"),
    ConnectedMesh("Connected shell"),
    FaceGroup("Face group"),
    ;

    val code: Int get() = ordinal
}

enum class Texture2dViewMode {
    Hidden,
    Docked,
    Expanded,
}

private const val EMISSIVE_CHANNEL_BIT = 1 shl 6
private const val OPACITY_CHANNEL_BIT = 1 shl 7

internal expect val defaultPaintResolution: Int

data class PaintBrushState(
    val tool: PaintToolKind = PaintToolKind.Brush,
    val radius: Float = 0.30f,
    val strength: Float = 0.85f,
    val flow: Float = 1.0f,
    val spacing: Float = 0.08f,
    val falloffOrdinal: Int = 0,
    val falloffHardness: Float = 0f,
    val frontFacesOnly: Boolean = true,
    val baseR: Float = 0.74f,
    val baseG: Float = 0.69f,
    val baseB: Float = 0.94f,
    val metallic: Float = 0.0f,
    val roughness: Float = 0.42f,
    val height: Float = 0.0f,
    val opacity: Float = 1.0f,
    val emissiveR: Float = 1.0f,
    val emissiveG: Float = 0.45f,
    val emissiveB: Float = 0.12f,
    val emissiveStrength: Float = 1.0f,
    val paintBaseColor: Boolean = true,
    val paintMetallic: Boolean = true,
    val paintRoughness: Boolean = true,
    val paintHeight: Boolean = true,
    val paintEmissive: Boolean = false,
    val paintOpacity: Boolean = false,
    val symmetryX: Boolean = false,
    val symmetryLink: SymmetryLinkMode = SymmetryLinkMode.Linked,
    val customSymmetry: SymmetrySettings = SymmetrySettings(),
    val materialPresetName: String? = null,
    val materialId: String? = null,
    val materialTiling: Float = 1.0f,
    val alignmentMode: BrushAlignmentMode = BrushAlignmentMode.MaterialDefault,
    val alphaPreset: PaintAlphaPreset = PaintAlphaPreset.None,
    val customAlphaName: String? = null,
    val angleDeg: Float = 0f,
    val lazySmoothing: Float = 0f,
    val sizeJitter: Float = 0f,
    val flowJitter: Float = 0f,
    val angleJitter: Float = 0f,
    /** The top of the tip points where the stroke goes. */
    val followsPath: Boolean = false,
    val scatter: Float = 0f,
    val maskPaintWhite: Boolean = true,
    val emissionMode: BrushEmissionMode = BrushEmissionMode.Standard,
    val particleKind: ParticleBrushKind = ParticleBrushKind.RainDrips,
    val polygonFillMode: PolygonFillModeKind = PolygonFillModeKind.Face,
    val seamBlendPx: Int = 0,
    val activeFaceGroupId: Int? = null,
    val textureResolution: Int = defaultPaintResolution,
    val displacementStrength: Float = 0.08f,
    val cloneSource: Vec3? = null,
    val stencilPattern: PaintStencilPattern = PaintStencilPattern.Checker,
    val stencilScale: Float = 0.5f,
    val colorDepth: PaintColorDepth = PaintColorDepth.Bit8,
    val colorSpace: PaintColorSpace = PaintColorSpace.Srgb,
    val hdrUnclamped: Boolean = false,
    val udimCols: Int = 1,
    val udimRows: Int = 1,
) {
    val channelMask: Int
        get() = (if (paintBaseColor) 1 else 0) or
            (if (paintMetallic) 2 else 0) or
            (if (paintRoughness) 4 else 0) or
            (if (paintHeight) 8 else 0) or
            (if (paintEmissive) EMISSIVE_CHANNEL_BIT else 0) or
            (if (paintOpacity) OPACITY_CHANNEL_BIT else 0)

    val materialLink: MaterialLink?
        get() = materialPresetName?.let { MaterialLink(materialId, it) }

    val lazyMouse: Boolean
        get() = lazySmoothing > 0.001f

    fun effectiveSymmetry(sceneSymmetry: SymmetrySettings): SymmetrySettings = when (symmetryLink) {
        SymmetryLinkMode.Linked -> sceneSymmetry
        SymmetryLinkMode.Custom -> customSymmetry
        SymmetryLinkMode.Off -> SymmetrySettings(showPlane = false)
    }
}

@kotlinx.serialization.Serializable
data class FillLayerConfig(
    val materialPresetName: String? = null,
    val materialId: String? = null,
    val baseR: Float = 0.72f,
    val baseG: Float = 0.72f,
    val baseB: Float = 0.75f,
    val metallic: Float = 0f,
    val roughness: Float = 0.48f,
    val height: Float = 0f,
    val opacity: Float = 1f,
    val emissiveR: Float = 0f,
    val emissiveG: Float = 0f,
    val emissiveB: Float = 0f,
    val emissiveStrength: Float = 1f,
    val tiling: Float = 1.0f,
    val offsetU: Float = 0f,
    val offsetV: Float = 0f,
    val rotationDeg: Float = 0f,
    val triplanarHardness: Float = 4f,
    val tileEdgeBlend: Float = 0f,
    val projection: FillProjectionKind = FillProjectionKind.Uv,
    val customValues: Map<String, Float> = emptyMap(),
) {
    val materialLink: MaterialLink?
        get() = materialPresetName?.let { MaterialLink(materialId, it) }
}

/** Points at a material by id. Scenes and brush presets saved before materials had ids only have the name. */
data class MaterialLink(val id: String?, val name: String)

enum class UvToolKind {
    Select,
    Move,
    Rotate,
    Scale,
    CutSeam,
    WeldSeam,
    SculptGrab,
    SculptRelax,
    SculptPinch,
}

enum class UvBackdropMode {
    Checker,
    Texture,
    Stretch,
    None,
}

enum class UvUnwrapMethod {
    Pelt,
    MinimumStretch,
    AngleBased,
    SmartProject,
    FollowActiveQuads,
    Cube,
    Cylinder,
    Sphere,
}

data class UvPreferencesState(
    val activeTool: UvToolKind = UvToolKind.Select,
    val unwrapMethod: UvUnwrapMethod = UvUnwrapMethod.SmartProject,
    val backdrop: UvBackdropMode = UvBackdropMode.Texture,
    val angleLimitDeg: Float = 55f,
    val islandMargin: Float = 0.015f,
    val relaxIterations: Int = 8,
    val peltTension: Float = 0f,
    val udimTiles: Int = 1,
)

data class SceneStats(val objectCount: Int, val totalVertices: Int, val totalTriangles: Int, val totalEdges: Int)

data class HierarchyRowEntry(val obj: SceneObjectInfo, val depth: Int, val hasChildren: Boolean)
