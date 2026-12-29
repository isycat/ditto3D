package com.isycat.ditto3d.core

private const val SNAP_MASK_VERTEX = 1
private const val SNAP_MASK_EDGE = 2
private const val SNAP_MASK_FACE = 4

/** Geometry snapping target mode for interactive transforms and modeling tools (`D3D-35`). */
enum class SnapTargetKind(val mask: Int) {
    Grid(0),
    Vertex(SNAP_MASK_VERTEX),
    Edge(SNAP_MASK_EDGE),
    Face(SNAP_MASK_FACE),
    ;

    companion object {
        fun fromMask(mask: Int): SnapTargetKind = when (mask) {
            SNAP_MASK_VERTEX -> Vertex
            SNAP_MASK_EDGE -> Edge
            SNAP_MASK_FACE -> Face
            else -> Grid
        }
    }
}

private const val DEFAULT_SNAP_GRID_STEP = 0.25f
private const val DEFAULT_SNAP_MAX_DIST = 0.6f

/** Persistent viewport snapping preferences (`Shift+Tab` toggle + target selector). */
data class SnapSettings(
    val enabled: Boolean = false,
    val target: SnapTargetKind = SnapTargetKind.Grid,
    val gridStep: Float = DEFAULT_SNAP_GRID_STEP,
    val maxDistance: Float = DEFAULT_SNAP_MAX_DIST,
)

/** Exact geometry snap query result returned by `SceneModelingOperations.snapQuery`. */
data class SnapQueryHit(val position: Vec3, val normal: Vec3, val kind: SnapTargetKind)

/** Plane & cap configuration for interactive Bisect / Planar Cut (`D3D-35`). */
data class BisectToolParams(
    val origin: Vec3,
    val normal: Vec3,
    val clearInner: Boolean = false,
    val clearOuter: Boolean = false,
    val fillCap: Boolean = true,
)

private const val FLOATS_PER_LINE = 6

/** Lines on a model, as x, y and z of both ends of each: where a tool would put edges, and where the ones that it moves lie now. */
class ToolLines(val new: FloatArray, val old: FloatArray = FloatArray(0)) {
    companion object {
        /** From lines that alternate between an edge as it lies and the same edge as it would lie. */
        fun slid(oldAndNew: FloatArray): ToolLines {
            fun half(second: Int) = FloatArray(oldAndNew.size / 2) { at ->
                oldAndNew[(at / FLOATS_PER_LINE * 2 + second) * FLOATS_PER_LINE + at % FLOATS_PER_LINE]
            }
            return ToolLines(new = half(1), old = half(0))
        }
    }
}

/** What loop cuts and slides would draw. Asking changes nothing. */
interface ToolLineQueries {
    /** The edges that [SceneModelingOperations.loopCutMulti] would add. Without [startEdge] or a selected edge there are none. */
    suspend fun loopCutLines(meshId: Long, startEdge: Int, cuts: Int, offset: Float): ToolLines = ToolLines(FloatArray(0))

    /** The selected edges, and where [SceneModelingOperations.edgeSlide] would put them. */
    suspend fun edgeSlideLines(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): ToolLines = ToolLines(FloatArray(0))

    /** The edges at the selected vertices, and where [SceneModelingOperations.vertexSlide] would put them. */
    suspend fun vertexSlideLines(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): ToolLines = ToolLines(FloatArray(0))
}

/** Cross-platform modeling operators & scene snap queries (`D3D-35`). */
interface SceneModelingOperations : ToolLineQueries {
    suspend fun loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float): Int = 0
    suspend fun edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): Int = 0
    suspend fun vertexSlide(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): Int = 0
    suspend fun knifeCutPolyline(meshId: Long, points: List<Vec3>, viewDir: Vec3): Int = 0
    suspend fun bisectPlane(meshId: Long, params: BisectToolParams): Int = 0
    suspend fun bridgeEdgeLoops(meshId: Long, segments: Int): Int = 0
    suspend fun gridFill(meshId: Long, span: Int, offset: Int): Int = 0
    suspend fun snapQuery(ignoreMeshId: Long, point: Vec3, target: SnapTargetKind, maxDist: Float): SnapQueryHit? = null
}

internal object NoOpModelingOperations : SceneModelingOperations
