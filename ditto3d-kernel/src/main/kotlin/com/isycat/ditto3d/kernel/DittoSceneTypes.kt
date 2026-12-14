package com.isycat.ditto3d.kernel

import java.lang.foreign.MemorySegment

enum class MeshMode {
    Object,
    Edit,
    Sculpt,
    UvEdit,
    Paint,
    WeightPaint,
    ;

    val code: Int get() = ordinal
}

enum class BrushKind {
    Draw,
    Clay,
    ClayStrips,
    Inflate,
    Smooth,
    Grab,
    Pinch,
    Crease,
    Flatten,
    Scrape,
    Fill,
    Mask,
    WeightPaint,
    Elastic,
    SnakeHook,
    Twist,
    SlideRelax,
    FaceSet,
    DrawSharp,
    Layer,
    Thumb,
    Nudge,
    Blob,
    Pose,
    Boundary,
    Cloth,
    VertexPaint,
    PaintSmear,
    MultiPlaneScrape,
    SceneProject,
    Simplify,
    ;

    val code: Int get() = ordinal
}

enum class FalloffCurve {
    Smooth,
    Sphere,
    Root,
    Sharp,
    Linear,
    Constant,
    ;

    val code: Int get() = ordinal
}

enum class SelectionDomain {
    Vertex,
    Edge,
    Face,
    ;

    val code: Int get() = ordinal
}

enum class SelectionOp {
    Replace,
    Add,
    Subtract,
    ;

    val code: Int get() = ordinal
}

data class DirtyRange(val start: Int, val count: Int)

data class DabResult(val touchedLeaves: Int, val modifiedVertices: Int)

data class EditResult(val vertCount: Int, val edgeCount: Int, val faceCount: Int, val triCount: Int)

data class RayQuery(
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val tMax: Float = DEFAULT_RAY_MAX,
) {
    private companion object {
        const val DEFAULT_RAY_MAX = 1e6f
    }
}

data class DabPoint(val cx: Float, val cy: Float, val cz: Float, val nx: Float, val ny: Float, val nz: Float)

data class BoxSelectQuery(
    val viewProjColMajor: FloatArray,
    val domain: SelectionDomain,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val op: SelectionOp = SelectionOp.Replace,
    val xray: Boolean = true,
)

data class CircleSelectQuery(
    val viewProjColMajor: FloatArray,
    val domain: SelectionDomain,
    val centerX: Float,
    val centerY: Float,
    val radiusNdc: Float,
    val aspect: Float,
    val op: SelectionOp = SelectionOp.Replace,
    val xray: Boolean = true,
)

data class LassoSelectQuery(
    val viewProjColMajor: FloatArray,
    val domain: SelectionDomain,
    val polygonNdcXY: FloatArray,
    val op: SelectionOp = SelectionOp.Replace,
    val xray: Boolean = true,
)

data class RayHit(
    val t: Float,
    val triIndex: Int,
    val faceIndex: Int,
    val posX: Float,
    val posY: Float,
    val posZ: Float,
    val normX: Float,
    val normY: Float,
    val normZ: Float,
)

data class SceneRayHit(val meshId: Long, val hit: RayHit)

data class BrushDabParams(
    val kind: BrushKind = BrushKind.Draw,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val radius: Float = 0.25f,
    val strength: Float = 0.5f,
    val secondary: Float = 0.5f,
    val invert: Boolean = false,
    val symmetryMask: Int = 0,
    val radialX: Int = 1,
    val radialY: Int = 1,
    val radialZ: Int = 1,
)

data class RenderGenerations(val geometry: Long, val topology: Long, val attribute: Long)

data class RenderPositions(val px: MemorySegment, val py: MemorySegment, val pz: MemorySegment)

data class RenderCounts(val vertexCount: Int, val triCount: Int)

class ZeroCopyRenderView(
    val positions: RenderPositions,
    val triIndices: MemorySegment,
    val moonshineVertices: MemorySegment,
    val dirtyRanges: List<DirtyRange>,
    val counts: RenderCounts,
    val generations: RenderGenerations,
) {
    val vertexCount: Int get() = counts.vertexCount
    val triCount: Int get() = counts.triCount

    inline fun forEachDirtyVertexSlice(upload: (dstByteOffset: Long, srcSegment: MemorySegment) -> Unit) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        for (range in dirtyRanges) {
            if (range.count <= 0) continue
            val offset = range.start.toLong() * stride
            val length = range.count.toLong() * stride
            upload(offset, moonshineVertices.asSlice(offset, length))
        }
    }
}

class EditOverlayEdges(val edgePairs: MemorySegment, val edgeFlags: MemorySegment, val edgeCount: Int)

class EditOverlaySelection(
    val vertSelectWords: MemorySegment,
    val vertSelectWordCount: Int,
    val faceSelectWords: MemorySegment,
    val faceSelectWordCount: Int,
)

class EditOverlayAttributes(
    val uv0Xy: MemorySegment?,
    val color0Rgba: MemorySegment?,
    val sculptMask: MemorySegment?,
    val faceSet: MemorySegment?,
)

class EditOverlayView(
    val edges: EditOverlayEdges,
    val selection: EditOverlaySelection,
    val attributes: EditOverlayAttributes,
    val vertexCount: Int,
    val faceCount: Int,
) {
    val edgeCount: Int get() = edges.edgeCount

    companion object {
        const val EDGE_SELECTED_BIT: Int = 1
        const val EDGE_SEAM_BIT: Int = 2
        const val EDGE_SHARP_BIT: Int = 4
        const val EDGE_BOUNDARY_BIT: Int = 8
        const val EDGE_UV_CUT_BIT: Int = 16
    }
}
