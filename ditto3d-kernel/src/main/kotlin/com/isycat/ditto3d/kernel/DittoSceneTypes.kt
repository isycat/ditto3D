package com.isycat.ditto3d.kernel

import java.lang.foreign.MemorySegment

data class RenderPositions(val px: MemorySegment, val py: MemorySegment, val pz: MemorySegment)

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
        const val EDGE_SELECTED_BIT: Int = EditOverlayFlags.EDGE_SELECTED_BIT
        const val EDGE_SEAM_BIT: Int = EditOverlayFlags.EDGE_SEAM_BIT
        const val EDGE_SHARP_BIT: Int = EditOverlayFlags.EDGE_SHARP_BIT
        const val EDGE_BOUNDARY_BIT: Int = EditOverlayFlags.EDGE_BOUNDARY_BIT
        const val EDGE_UV_CUT_BIT: Int = EditOverlayFlags.EDGE_UV_CUT_BIT
    }
}
