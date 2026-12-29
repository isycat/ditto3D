package com.isycat.ditto3d.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val PROFILE_RIBBON = 2
private const val PROFILE_STAR = 3
private const val META_ELLIPSOID = 2
private const val DEFAULT_SPLINE_SAMPLES = 12
private const val DEFAULT_SPLINE_RADIUS = 0.14f
private const val DEFAULT_SPLINE_SIDES = 12
private const val DEFAULT_NURBS_DEGREE = 3
private const val DEFAULT_NURBS_RES = 16
private const val DEFAULT_DOME_HEIGHT = 0.85f
private const val DEFAULT_CENTER_WEIGHT = 1.5f
private const val DEFAULT_META_THRESH = 0.5f
private const val DEFAULT_META_VOXEL = 0.12f
private val DEFAULT_META_END_OR_RADII = Vec3(0.6f, 0.4f, 0.4f)
private const val DEFAULT_META_RADIUS = 0.55f

enum class CurveProfileKind(val code: Int) { Circle(0), Square(1), Ribbon(PROFILE_RIBBON), Star(PROFILE_STAR) }

enum class MetaballPrimKind(val code: Int) { Ball(0), Capsule(1), Ellipsoid(META_ELLIPSOID) }

@Serializable
data class BezierControlPoint(val pos: Vec3, val radius: Float = 1f, val tilt: Float = 0f)

@Serializable
data class BezierCurveSpec(
    val points: List<BezierControlPoint>,
    val cyclic: Boolean = false,
    val samplesPerSeg: Int = DEFAULT_SPLINE_SAMPLES,
    val baseRadius: Float = DEFAULT_SPLINE_RADIUS,
    val sides: Int = DEFAULT_SPLINE_SIDES,
    val profile: CurveProfileKind = CurveProfileKind.Circle,
    val fillCaps: Boolean = true,
)

data class NurbsControlPoint(val pos: Vec3, val weight: Float = 1f)

data class NurbsSurfaceSpec(
    val nu: Int,
    val nv: Int,
    val degreeU: Int = DEFAULT_NURBS_DEGREE,
    val degreeV: Int = DEFAULT_NURBS_DEGREE,
    val grid: List<NurbsControlPoint>,
    val resU: Int = DEFAULT_NURBS_RES,
    val resV: Int = DEFAULT_NURBS_RES,
)

@Serializable
data class MetaballElementSpec(
    val kind: MetaballPrimKind = MetaballPrimKind.Ball,
    val centerOrA: Vec3 = Vec3.ZERO,
    val endOrRadii: Vec3 = DEFAULT_META_END_OR_RADII,
    val radius: Float = DEFAULT_META_RADIUS,
    val negative: Boolean = false,
)

@Serializable
data class MetaballFieldSpec(
    val elements: List<MetaballElementSpec>,
    val threshold: Float = DEFAULT_META_THRESH,
    val voxelSize: Float = DEFAULT_META_VOXEL,
)

/** What a curve, surface or metaball object is made from. Its mesh is built again from this when it changes. */
@Serializable
sealed interface OrganicObjectData {
    @Serializable
    @SerialName("bezier")
    data class Bezier(val spec: BezierCurveSpec) : OrganicObjectData

    @Serializable
    @SerialName("nurbs")
    data class Nurbs(
        val domeHeight: Float = DEFAULT_DOME_HEIGHT,
        val centerWeight: Float = DEFAULT_CENTER_WEIGHT,
        val res: Int = DEFAULT_NURBS_RES,
    ) : OrganicObjectData

    @Serializable
    @SerialName("metaball")
    data class Metaball(val spec: MetaballFieldSpec) : OrganicObjectData
}

/** Cross-platform 3D Curves/Splines, Rational NURBS Surfaces, and Metaball implicit meshing (`D3D-36`). */
interface SceneOrganicBlockOperations {
    suspend fun evaluateBezierCurve(targetMeshId: Long, spec: BezierCurveSpec): Long = 0L
    suspend fun evaluateNurbsSurface(targetMeshId: Long, spec: NurbsSurfaceSpec): Long = 0L
    suspend fun evaluateMetaballField(targetMeshId: Long, spec: MetaballFieldSpec): Long = 0L
}

internal object NoOpOrganicBlockOperations : SceneOrganicBlockOperations
