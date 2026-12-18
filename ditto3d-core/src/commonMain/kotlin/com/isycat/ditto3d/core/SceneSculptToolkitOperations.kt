package com.isycat.ditto3d.core

private const val PIVOT_MASK_BORDER = 2
private const val PIVOT_ACTIVE_VERT = 3
private const val PIVOT_SURFACE_PT = 4
private const val VDM_SCALE = 2
private const val VDM_RIVET = 3
private const val MAP_TILED = 2
private const val MAP_STENCIL = 3
private const val MAP_RAKE = 4
private const val STAMP_PORES = 2
private const val STAMP_BRICK = 3
private const val BND_EXPAND = 2
private const val BND_INFLATE = 3
private const val BND_SMOOTH = 4

enum class SculptPivotModeKind(val code: Int) {
    Origin(0),
    UnmaskedCenter(1),
    MaskBorder(PIVOT_MASK_BORDER),
    ActiveVertex(PIVOT_ACTIVE_VERT),
    SurfacePoint(PIVOT_SURFACE_PT),
}

enum class VdmStampPreset(val code: Int) { Horn(0), Ear(1), Scale(VDM_SCALE), Rivet(VDM_RIVET) }

enum class StencilMappingKind(val code: Int) {
    AreaPlane(0),
    ViewPlane(1),
    Tiled(MAP_TILED),
    Stencil(MAP_STENCIL),
    Rake(MAP_RAKE),
}

enum class StencilStampPreset(val code: Int) { RakeLines(0), Scales(1), Pores(STAMP_PORES), BrickTile(STAMP_BRICK) }

enum class BoundaryDeformKind(val code: Int) {
    Bend(0),
    Twist(1),
    Expand(BND_EXPAND),
    Inflate(BND_INFLATE),
    Smooth(BND_SMOOTH),
}

data class SculptTrimPlane(val origin: Vec3, val normal: Vec3, val fillCap: Boolean = true)

data class SculptLassoTrimParams(val polyUv: List<Pair<Float, Float>>, val axisU: Vec3, val axisV: Vec3, val invert: Boolean = false)

data class SculptMaskedTransform(
    val pivot: Vec3,
    val translate: Vec3 = Vec3.ZERO,
    val rotAxis: Vec3 = Vec3.UNIT_Y,
    val rotAngleRad: Float = 0f,
    val scale: Vec3 = Vec3(1f, 1f, 1f),
)

sealed interface SculptStampDabSpec {
    data class Vdm(
        val preset: VdmStampPreset,
        val center: Vec3,
        val normal: Vec3,
        val strokeDir: Vec3,
        val radius: Float,
        val strength: Float,
        val angle: Float = 0f,
        val invert: Boolean = false,
    ) : SculptStampDabSpec

    data class Textured(
        val preset: StencilStampPreset,
        val mapping: StencilMappingKind,
        val center: Vec3,
        val normal: Vec3,
        val strokeDir: Vec3,
        val radius: Float,
        val strength: Float,
        val angle: Float = 0f,
        val scale: Float = 1f,
        val invert: Boolean = false,
    ) : SculptStampDabSpec
}

sealed interface SculptAdvancedBrushDabSpec {
    data class MultiPlaneScrape(
        val center: Vec3,
        val normal: Vec3,
        val strokeDir: Vec3,
        val radius: Float,
        val strength: Float,
        val planeAngleRad: Float,
        val invert: Boolean = false,
    ) : SculptAdvancedBrushDabSpec

    data class Boundary(
        val center: Vec3,
        val normal: Vec3,
        val dragDelta: Vec3,
        val radius: Float,
        val strength: Float,
        val mode: BoundaryDeformKind,
    ) : SculptAdvancedBrushDabSpec

    data class SceneProject(
        val targetId: Long,
        val center: Vec3,
        val projectDir: Vec3,
        val radius: Float,
        val strength: Float,
        val maxDist: Float = 2.0f,
    ) : SculptAdvancedBrushDabSpec
}

/** Cross-platform Full Sculpt Asset Toolkit operations (`D3D-37`). */
interface SceneSculptToolkitOperations {
    suspend fun lineTrim(meshId: Long, plane: SculptTrimPlane): Int = 0
    suspend fun boxTrim(meshId: Long, min: Vec3, max: Vec3): Int = 0
    suspend fun lassoTrim(meshId: Long, params: SculptLassoTrimParams): Int = 0
    suspend fun lineProject(meshId: Long, origin: Vec3, normal: Vec3): Int = 0
    suspend fun maskExtract(meshId: Long, threshold: Float, thickness: Float): Long = 0L
    suspend fun maskSlice(meshId: Long, threshold: Float): Int = 0
    suspend fun computePivot(meshId: Long, mode: SculptPivotModeKind, surfacePoint: Vec3): Vec3? = null
    suspend fun sculptTransform(meshId: Long, spec: SculptMaskedTransform): Int = 0
    suspend fun applyStampDab(meshId: Long, spec: SculptStampDabSpec): Int = 0
    suspend fun applyBrushDab(meshId: Long, spec: SculptAdvancedBrushDabSpec): Int = 0
}

internal object NoOpSculptToolkitOperations : SceneSculptToolkitOperations
