package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class BoneOverlayBatches(val lines: FloatArray, val jointPoints: FloatArray)

/**
 * Builds packed GPU overlay batches:
 * - Wireframe edges `[x, y, z, nx, ny, nz, r, g, b, a]` with vertex normals for backface culling
 * - Circular screen-space vertex dots `[x, y, z, nx, ny, nz, r, g, b, a, size]` (GL_POINTS, no 3D crosses)
 * - Selected faces mapped via `triToFace` (exact even after dissolves/deletes)
 * - Selected edges, 3D brush rings, and symmetry mirror plane frames
 */
internal object GpuOverlayBatch {
    fun buildForeground(cursor: SculptCursorState?): FloatArray = brushCursorVertices(cursor)

    const val LINE_VERTEX_FLOATS: Int = 7
    const val LINE_VERTEX_BYTES: Int = 28
    const val LINE_COLOR_OFFSET: Long = 12L

    const val WIRE_VERTEX_FLOATS: Int = 10
    const val WIRE_VERTEX_BYTES: Int = 40
    const val WIRE_NORMAL_OFFSET: Long = 12L
    const val WIRE_COLOR_OFFSET: Long = 24L

    const val POINT_VERTEX_FLOATS: Int = 10
    const val POINT_VERTEX_BYTES: Int = 40
    const val POINT_CORNER_OFFSET: Long = 12L
    const val POINT_COLOR_OFFSET: Long = 20L
    const val POINT_SIZE_OFFSET: Long = 36L
    const val QUAD_VERTS_PER_POINT: Int = 6

    private const val INT_BYTES = 4L
    private const val LONG_BYTES = 8L
    private const val EDGE_PAIR_BYTES = 8L
    private const val TRI_STRIDE_BYTES = 12L
    private const val OCT_NORMAL_OFFSET = 12L
    private const val SHORT_BYTES = 2L
    private const val SNORM16_INV = 1f / 32767f
    private const val IDLE_DOT_SIZE_PX = 5.5f
    private const val SEL_DOT_SIZE_PX = 9.0f
    private const val IDLE_VERT_ALPHA = 0.80f
    private const val FACE_SEL_ALPHA = 0.50f
    private const val SELECTION_MAGENTA_R = 1.0f
    private const val SELECTION_MAGENTA_G = 0.22f
    private const val SELECTION_MAGENTA_B = 0.84f
    private const val SEAM_RED_R = 1.0f
    private const val SEAM_RED_G = 0.22f
    private const val SEAM_RED_B = 0.22f
    private const val UV_CUT_ORANGE_R = 1.0f
    private const val UV_CUT_ORANGE_G = 0.56f
    private const val UV_CUT_ORANGE_B = 0.22f
    private const val UV_CUT_ALPHA = 0.92f
    private const val EDGE_KEY_SHIFT = 32
    private const val EDGE_KEY_MASK = 0xFFFFFFFFL
    private const val WIRE_DARK_SCALE = 0.5f
    private const val WIRE_SHADED_ALPHA = 0.78f
    private const val WIRE_SHADED_UNSEL_ALPHA = 0.48f
    private const val WIRE_VOID_ALPHA = 0.86f
    private const val WIRE_UNSEL_ALPHA = 0.45f
    private const val MAX_IDLE_VERTEX_MARKERS = 16384
    private const val WORD_SHIFT = 6
    private const val WORD_MASK = 63
    private const val BONE_LEN_EPS = 1e-5f
    private const val BONE_ORTHO_THRESH = 0.9f
    private const val BONE_SHOULDER_T = 0.22f
    private const val BONE_SEL_WIDTH_RATIO = 0.135f
    private const val BONE_IDLE_WIDTH_RATIO = 0.095f
    private const val BONE_CHEVRON_T1 = 0.56f
    private const val BONE_CHEVRON_T2 = 0.78f
    private const val BONE_CHEVRON_BACK = 0.10f
    private const val BONE_CHEVRON_WING = 0.55f
    private const val BONE_HEAD_SPHERE_RATIO = 0.72f
    private const val BONE_TAIL_SPHERE_RATIO = 0.44f
    private const val BONE_RING_SEGS = 10
    private const val BONE_OCT_SIDES = 4
    private const val BONE_HEAD_DOT_SEL_PX = 11.5f
    private const val BONE_TAIL_DOT_SEL_PX = 8.5f
    private const val BONE_HEAD_DOT_IDLE_PX = 6.0f
    private const val BONE_TAIL_DOT_IDLE_PX = 4.5f
    private const val BONE_FLOATS_PER_SEG_EST = 512
    private const val BONE_SEL_EDGE_G = 0.80f
    private const val BONE_SEL_EDGE_B = 0.16f
    private const val BONE_SEL_SPINE_G = 0.96f
    private const val BONE_SEL_SPINE_B = 0.74f
    private const val BONE_SEL_HEAD_G = 0.95f
    private const val BONE_SEL_HEAD_B = 0.66f
    private const val BONE_SEL_TAIL_G = 0.60f
    private const val BONE_SEL_TAIL_B = 0.14f
    private const val BONE_IDLE_EDGE_R = 0.46f
    private const val BONE_IDLE_EDGE_G = 0.78f
    private const val BONE_IDLE_EDGE_B = 0.98f
    private const val BONE_IDLE_EDGE_A = 0.74f
    private const val BONE_IDLE_SPINE_R = 0.76f
    private const val BONE_IDLE_SPINE_G = 0.90f
    private const val BONE_IDLE_SPINE_A = 0.84f
    private const val BONE_IDLE_TAIL_R = 0.52f
    private const val BONE_IDLE_TAIL_A = 0.78f

    private val boneSelEdgeCol = Rgba(1f, BONE_SEL_EDGE_G, BONE_SEL_EDGE_B, 1f)
    private val boneSelSpineCol = Rgba(1f, BONE_SEL_SPINE_G, BONE_SEL_SPINE_B, 1f)
    private val boneSelHeadCol = Rgba(1f, BONE_SEL_HEAD_G, BONE_SEL_HEAD_B, 1f)
    private val boneSelTailCol = Rgba(1f, BONE_SEL_TAIL_G, BONE_SEL_TAIL_B, 1f)
    private val boneIdleEdgeCol = Rgba(BONE_IDLE_EDGE_R, BONE_IDLE_EDGE_G, BONE_IDLE_EDGE_B, BONE_IDLE_EDGE_A)
    private val boneIdleSpineCol = Rgba(BONE_IDLE_SPINE_R, BONE_IDLE_SPINE_G, 1f, BONE_IDLE_SPINE_A)
    private val boneIdleTailCol = Rgba(BONE_IDLE_TAIL_R, BONE_IDLE_EDGE_G, BONE_IDLE_EDGE_B, BONE_IDLE_TAIL_A)
    private val boneTwoPi = (2.0 * PI).toFloat()
    private val boneRingCos = FloatArray(BONE_RING_SEGS) { i -> cos((i.toFloat() / BONE_RING_SEGS) * boneTwoPi) }
    private val boneRingSin = FloatArray(BONE_RING_SEGS) { i -> sin((i.toFloat() / BONE_RING_SEGS) * boneTwoPi) }

    private class BoneFrame(val head: Vec3, val dir: Vec3, val u: Vec3, val v: Vec3, val len: Float, val width: Float)

    private fun selectionMagentaRgba(alpha: Float = 1f): Rgba = Rgba(SELECTION_MAGENTA_R, SELECTION_MAGENTA_G, SELECTION_MAGENTA_B, alpha)
    private fun wireDefaultRgba(): Rgba = Ditto3dTheme.colors.textMuted.let { Rgba(it.red, it.green, it.blue, WIRE_UNSEL_ALPHA) }
    private fun wireDarkRgba(alpha: Float): Rgba = Ditto3dTheme.colors.window.let {
        Rgba(it.red * WIRE_DARK_SCALE, it.green * WIRE_DARK_SCALE, it.blue * WIRE_DARK_SCALE, alpha)
    }

    private fun wireEdgeColors(onSolidMesh: Boolean): Pair<Rgba, Rgba> = if (onSolidMesh) {
        wireDarkRgba(WIRE_SHADED_ALPHA) to wireDarkRgba(WIRE_SHADED_UNSEL_ALPHA)
    } else {
        accentRgba(WIRE_VOID_ALPHA) to wireDefaultRgba()
    }

    private class WirePalette(val sel: Rgba, val idle: Rgba, val picked: Rgba, val seam: Rgba, val uvCut: Rgba)

    private fun buildWirePalette(onSolidMesh: Boolean): WirePalette {
        val (selWire, idleWire) = wireEdgeColors(onSolidMesh)
        return WirePalette(
            sel = selWire,
            idle = idleWire,
            picked = selectionMagentaRgba(1f),
            seam = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, 1f),
            uvCut = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, 1f),
        )
    }

    private fun resolveWireEdgeColor(edgeFlag: Int, highlightSelected: Boolean, baseCol: Rgba, palette: WirePalette): Rgba = when {
        highlightSelected && (edgeFlag and EditOverlayView.EDGE_SELECTED_BIT) != 0 -> palette.picked
        (edgeFlag and EditOverlayView.EDGE_SEAM_BIT) != 0 -> palette.seam
        (edgeFlag and EditOverlayView.EDGE_UV_CUT_BIT) != 0 -> palette.uvCut
        else -> baseCol
    }

    fun buildWireframe(meshes: List<RenderMeshInput>, onSolidMesh: Boolean = true, showSelectedEdges: Boolean = false): FloatArray {
        val totalEdges = meshes.sumOf { it.overlayView?.edges?.edgeCount ?: 0 }
        if (totalEdges == 0) return FloatArray(0)
        val out = FloatBatch(totalEdges * WIRE_VERTEX_FLOATS * 2)
        // High-contrast dark charcoal edges over shaded surfaces so lines never fade
        // into mid-grey highlights; bright lavender wires when viewing pure Wireframe over dark void.
        val palette = buildWirePalette(onSolidMesh)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val pairs = ov.edges.edgePairs
            val flags = ov.edges.edgeFlags
            val baseCol = if (mesh.selected) palette.sel else palette.idle
            val highlightSelected = showSelectedEdges && mesh.selected
            for (e in 0 until ov.edges.edgeCount) {
                val base = e.toLong() * EDGE_PAIR_BYTES
                val a = pairs.get(ValueLayout.JAVA_INT, base)
                val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
                if (a !in 0 until rv.vertexCount || c !in 0 until rv.vertexCount) continue
                val edgeFlag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
                val col = resolveWireEdgeColor(edgeFlag, highlightSelected, baseCol, palette)
                pushWireVertex(out, readPos(vSeg, a, stride), readOctNormal(vSeg, a, stride), col)
                pushWireVertex(out, readPos(vSeg, c, stride), readOctNormal(vSeg, c, stride), col)
            }
        }
        return out.toArray()
    }

    /** Builds 7-float `[x, y, z, r, g, b, a]` wireframe line vertices for `dittomesh-gpu` depth-tested overlays. */
    fun buildWireframeLines(meshes: List<RenderMeshInput>, onSolidMesh: Boolean = true, showSelectedEdges: Boolean = false): FloatArray {
        val totalEdges = meshes.sumOf { it.overlayView?.edges?.edgeCount ?: 0 }
        if (totalEdges == 0) return FloatArray(0)
        val out = FloatBatch(totalEdges * LINE_VERTEX_FLOATS * 2)
        val palette = buildWirePalette(onSolidMesh)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val pairs = ov.edges.edgePairs
            val flags = ov.edges.edgeFlags
            val baseCol = if (mesh.selected) palette.sel else palette.idle
            val highlightSelected = showSelectedEdges && mesh.selected
            for (e in 0 until ov.edges.edgeCount) {
                val base = e.toLong() * EDGE_PAIR_BYTES
                val a = pairs.get(ValueLayout.JAVA_INT, base)
                val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
                if (a !in 0 until rv.vertexCount || c !in 0 until rv.vertexCount) continue
                val edgeFlag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
                val col = resolveWireEdgeColor(edgeFlag, highlightSelected, baseCol, palette)
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), col)
            }
        }
        return out.toArray()
    }

    /** Builds bright 3D UV seam & active UV-cut boundary edges rendered clearly on top of meshes. */
    fun buildUvSeamEdges(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(256)
        val seamCol = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, 1f)
        val cutCol = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, UV_CUT_ALPHA)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val pairs = ov.edges.edgePairs
            val flags = ov.edges.edgeFlags
            for (e in 0 until ov.edges.edgeCount) {
                val edgeFlag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
                val isSeam = (edgeFlag and EditOverlayView.EDGE_SEAM_BIT) != 0
                val isCut = (edgeFlag and EditOverlayView.EDGE_UV_CUT_BIT) != 0
                if (!isSeam && !isCut) continue
                val base = e.toLong() * EDGE_PAIR_BYTES
                val a = pairs.get(ValueLayout.JAVA_INT, base)
                val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
                if (a !in 0 until rv.vertexCount || c !in 0 until rv.vertexCount) continue
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), if (isSeam) seamCol else cutCol)
            }
        }
        return out.toArray()
    }

    /** Builds translucent filled triangles for every selected face mapped strictly through `triToFace`. */
    fun buildSelectedFaces(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val fillCol = selectionMagentaRgba(FACE_SEL_ALPHA)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val ov = mesh.overlayView
            val rv = mesh.overlayRenderView
            if (ov != null && rv != null && ov.selection.faceSelectWordCount > 0) {
                appendSelectedFaces(out, mesh, ov, rv, fillCol)
            }
        }
        return out.toArray()
    }

    private fun appendSelectedFaces(out: FloatBatch, mesh: RenderMeshInput, ov: EditOverlayView, rv: ZeroCopyRenderView, col: Rgba) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val tris = rv.triIndices
        val words = ov.selection.faceSelectWords
        val wordCount = ov.selection.faceSelectWordCount
        val t2f = mesh.triToFace
        val t2fCount = mesh.triToFaceCount
        for (t in 0 until rv.triCount) {
            val faceIdx = if (t2f != null && t < t2fCount) {
                t2f.get(ValueLayout.JAVA_INT, t.toLong() * INT_BYTES)
            } else {
                t
            }
            val wIdx = faceIdx ushr WORD_SHIFT
            if (wIdx !in 0 until wordCount) continue
            val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            if ((word and (1L shl (faceIdx and WORD_MASK))) == 0L) continue
            val base = t.toLong() * TRI_STRIDE_BYTES
            val i0 = tris.get(ValueLayout.JAVA_INT, base)
            val i1 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            val i2 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES * 2L)
            if (i0 in 0 until rv.vertexCount && i1 in 0 until rv.vertexCount && i2 in 0 until rv.vertexCount) {
                pushVertex(out, readPos(vSeg, i0, stride), col)
                pushVertex(out, readPos(vSeg, i1, stride), col)
                pushVertex(out, readPos(vSeg, i2, stride), col)
            }
        }
    }

    /** Builds crisp 2D circular vertex dots as screen-space billboard quads (`GL_TRIANGLES`). */
    fun buildIdleVertexPoints(meshes: List<RenderMeshInput>, editContext: EditContext): FloatArray {
        if (editContext != EditContext.Vertex) return FloatArray(0)
        val totalVerts = meshes.sumOf { if (it.selected) minOf(it.overlayRenderView?.vertexCount ?: 0, MAX_IDLE_VERTEX_MARKERS) else 0 }
        if (totalVerts == 0) return FloatArray(0)
        val out = FloatBatch(totalVerts * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        val idleCol = accentRgba(IDLE_VERT_ALPHA)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val vCount = rv.vertexCount
            val step = ((vCount + MAX_IDLE_VERTEX_MARKERS - 1) / MAX_IDLE_VERTEX_MARKERS).coerceAtLeast(1)
            var vIdx = 0
            while (vIdx < vCount) {
                pushPointQuad(out, readPos(vSeg, vIdx, stride), idleCol, IDLE_DOT_SIZE_PX)
                vIdx += step
            }
        }
        return out.toArray()
    }

    /** Builds bright circular vertex dots as screen-space billboard quads (`GL_TRIANGLES`). */
    fun buildSelectedVertexPoints(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val selVertCol = selectionMagentaRgba(1f)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val ov = mesh.overlayView
            val rv = mesh.overlayRenderView
            if (ov != null && rv != null) {
                appendSelectedVertexPoints(out, ov, rv, selVertCol)
            }
        }
        return out.toArray()
    }

    private fun appendSelectedVertexPoints(out: FloatBatch, ov: EditOverlayView, rv: ZeroCopyRenderView, col: Rgba) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val words = ov.selection.vertSelectWords
        for (wIdx in 0 until ov.selection.vertSelectWordCount) {
            var bits = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits)
                if (vIdx in 0 until rv.vertexCount) {
                    pushPointQuad(out, readPos(vSeg, vIdx, stride), col, SEL_DOT_SIZE_PX)
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    fun buildSelectedEdges(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val selEdgeCol = selectionMagentaRgba(1f)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val ov = mesh.overlayView
            val rv = mesh.overlayRenderView
            if (ov != null && rv != null) {
                appendSelectedEdges(out, mesh, ov, rv, selEdgeCol)
            }
        }
        return out.toArray()
    }

    private fun appendSelectedEdges(out: FloatBatch, mesh: RenderMeshInput, ov: EditOverlayView, rv: ZeroCopyRenderView, col: Rgba) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val pairs = ov.edges.edgePairs
        val flags = ov.edges.edgeFlags
        for (e in 0 until ov.edges.edgeCount) {
            if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and EditOverlayView.EDGE_SELECTED_BIT) == 0) continue
            val base = e.toLong() * EDGE_PAIR_BYTES
            val a = pairs.get(ValueLayout.JAVA_INT, base)
            val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            if (a in 0 until rv.vertexCount && c in 0 until rv.vertexCount) {
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), col)
            }
        }
        if (ov.selection.faceSelectWordCount > 0) {
            appendSelectedFaceBoundaryEdges(out, mesh, ov, rv, col)
        }
    }

    /**
     * Emits only the outer boundary edges of selected face regions (edges touched by exactly one
     * selected triangle), skipping both internal quad/n-gon diagonals and shared interior seams.
     */
    fun buildSelectedFaceBoundaryEdges(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(256)
        val selEdgeCol = selectionMagentaRgba(1f)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val ov = mesh.overlayView
            val rv = mesh.overlayRenderView
            if (ov != null && rv != null && ov.selection.faceSelectWordCount > 0) {
                appendSelectedFaceBoundaryEdges(out, mesh, ov, rv, selEdgeCol)
            }
        }
        return out.toArray()
    }

    private fun appendSelectedFaceBoundaryEdges(
        out: FloatBatch,
        mesh: RenderMeshInput,
        ov: EditOverlayView,
        rv: ZeroCopyRenderView,
        col: Rgba,
    ) {
        val edgeCounts = countSelectedFaceTriEdges(mesh, ov, rv)
        if (edgeCounts.isEmpty()) return
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        for ((key, count) in edgeCounts) {
            if (count != 1) continue
            val a = (key ushr EDGE_KEY_SHIFT).toInt()
            val b = (key and EDGE_KEY_MASK).toInt()
            pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, b, stride), col)
        }
    }

    private fun countSelectedFaceTriEdges(mesh: RenderMeshInput, ov: EditOverlayView, rv: ZeroCopyRenderView): HashMap<Long, Int> {
        val tris = rv.triIndices
        val words = ov.selection.faceSelectWords
        val wordCount = ov.selection.faceSelectWordCount
        val t2f = mesh.triToFace
        val t2fCount = mesh.triToFaceCount
        val edgeCounts = HashMap<Long, Int>()
        for (t in 0 until rv.triCount) {
            val faceIdx = if (t2f != null && t < t2fCount) t2f.get(ValueLayout.JAVA_INT, t.toLong() * INT_BYTES) else t
            if (!isFaceBitSelected(words, wordCount, faceIdx)) continue
            val base = t.toLong() * TRI_STRIDE_BYTES
            val i0 = tris.get(ValueLayout.JAVA_INT, base)
            val i1 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            val i2 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES * 2L)
            if (i0 in 0 until rv.vertexCount && i1 in 0 until rv.vertexCount && i2 in 0 until rv.vertexCount) {
                bumpUndirectedEdge(edgeCounts, i0, i1)
                bumpUndirectedEdge(edgeCounts, i1, i2)
                bumpUndirectedEdge(edgeCounts, i2, i0)
            }
        }
        return edgeCounts
    }

    private fun isFaceBitSelected(words: MemorySegment, wordCount: Int, faceIdx: Int): Boolean {
        val wIdx = faceIdx ushr WORD_SHIFT
        if (wIdx !in 0 until wordCount) return false
        val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
        return (word and (1L shl (faceIdx and WORD_MASK))) != 0L
    }

    private fun bumpUndirectedEdge(counts: HashMap<Long, Int>, u: Int, v: Int) {
        val lo = minOf(u, v).toLong()
        val hi = maxOf(u, v).toLong()
        val key = (lo shl EDGE_KEY_SHIFT) or (hi and EDGE_KEY_MASK)
        counts[key] = (counts[key] ?: 0) + 1
    }

    private fun readPos(vSeg: MemorySegment, idx: Int, stride: Long): Vec3 {
        val base = idx.toLong() * stride
        return Vec3(
            vSeg.get(ValueLayout.JAVA_FLOAT, base),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES * 2L),
        )
    }

    private fun readOctNormal(vSeg: MemorySegment, idx: Int, stride: Long): Vec3 {
        val base = idx.toLong() * stride + OCT_NORMAL_OFFSET
        val ex = (vSeg.get(ValueLayout.JAVA_SHORT, base).toFloat() * SNORM16_INV).coerceIn(-1f, 1f)
        val ez = (vSeg.get(ValueLayout.JAVA_SHORT, base + SHORT_BYTES).toFloat() * SNORM16_INV).coerceIn(-1f, 1f)
        val ny = 1f - abs(ex) - abs(ez)
        val nx = if (ny < 0f) (1f - abs(ez)) * (if (ex >= 0f) 1f else -1f) else ex
        val nz = if (ny < 0f) (1f - abs(ex)) * (if (ez >= 0f) 1f else -1f) else ez
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > OVERLAY_NORMAL_EPS) Vec3(nx / len, ny / len, nz / len) else Vec3.UNIT_Y
    }

    private fun pushWireVertex(out: FloatBatch, p: Vec3, n: Vec3, col: Rgba) {
        out.ensure(WIRE_VERTEX_FLOATS)
        out.put(p.x)
        out.put(p.y)
        out.put(p.z)
        out.put(n.x)
        out.put(n.y)
        out.put(n.z)
        out.put(col.r)
        out.put(col.g)
        out.put(col.b)
        out.put(col.a)
    }

    /**
     * Builds polished bone overlay batches: 7-float octahedral bone lines with selected-bone gold
     * highlight, head-to-tail direction chevrons, 3D wireframe joint spheres, and circular joint dots.
     */
    fun buildBoneOverlays(bones: List<BoneOverlaySegment>): BoneOverlayBatches {
        if (bones.isEmpty()) return BoneOverlayBatches(FloatArray(0), FloatArray(0))
        return BoneOverlayBatches(
            lines = buildBoneLines(bones),
            jointPoints = buildBoneJointPoints(bones),
        )
    }

    private fun buildBoneLines(bones: List<BoneOverlaySegment>): FloatArray {
        val out = FloatBatch(bones.size * BONE_FLOATS_PER_SEG_EST)
        for (bone in bones) if (!bone.selected) appendBoneLines(out, bone)
        for (bone in bones) if (bone.selected) appendBoneLines(out, bone)
        return out.toArray()
    }

    private fun buildBoneJointPoints(bones: List<BoneOverlaySegment>): FloatArray {
        val out = FloatBatch(bones.size * 2 * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        for (bone in bones) {
            if (bone.selected) continue
            pushPointQuad(out, bone.head, boneIdleSpineCol, BONE_HEAD_DOT_IDLE_PX)
            pushPointQuad(out, bone.tail, boneIdleTailCol, BONE_TAIL_DOT_IDLE_PX)
        }
        for (bone in bones) {
            if (!bone.selected) continue
            pushPointQuad(out, bone.head, boneSelHeadCol, BONE_HEAD_DOT_SEL_PX)
            pushPointQuad(out, bone.tail, boneSelTailCol, BONE_TAIL_DOT_SEL_PX)
        }
        return out.toArray()
    }

    private fun appendBoneLines(out: FloatBatch, bone: BoneOverlaySegment) {
        val delta = bone.tail - bone.head
        val len = delta.length()
        if (len <= BONE_LEN_EPS) return
        val dir = delta * (1f / len)
        val (u, v) = boneBasis(dir)
        val w = len * if (bone.selected) BONE_SEL_WIDTH_RATIO else BONE_IDLE_WIDTH_RATIO
        val frame = BoneFrame(bone.head, dir, u, v, len, w)
        val shoulder = bone.head + dir * (len * BONE_SHOULDER_T)
        val edgeCol = if (bone.selected) boneSelEdgeCol else boneIdleEdgeCol
        val spineCol = if (bone.selected) boneSelSpineCol else boneIdleSpineCol
        val corners = arrayOf(shoulder + u * w, shoulder + v * w, shoulder - u * w, shoulder - v * w)
        for (i in 0 until BONE_OCT_SIDES) {
            val cur = corners[i]
            val nxt = corners[(i + 1) % BONE_OCT_SIDES]
            pushLine(out, bone.head, cur, edgeCol)
            pushLine(out, cur, bone.tail, edgeCol)
            pushLine(out, cur, nxt, edgeCol)
        }
        pushLine(out, bone.head, bone.tail, spineCol)
        appendBoneChevron(out, frame, BONE_CHEVRON_T1, spineCol)
        if (bone.selected) {
            appendBoneChevron(out, frame, BONE_CHEVRON_T2, boneSelHeadCol)
            appendBoneJointSphere(out, bone.head, w * BONE_HEAD_SPHERE_RATIO, frame, boneSelHeadCol)
            appendBoneJointSphere(out, bone.tail, w * BONE_TAIL_SPHERE_RATIO, frame, boneSelTailCol)
        } else {
            appendBoneJointRing(out, bone.head, w * BONE_TAIL_SPHERE_RATIO, u to v, boneIdleSpineCol)
        }
    }

    private fun appendBoneChevron(out: FloatBatch, f: BoneFrame, tPos: Float, col: Rgba) {
        val tip = f.head + f.dir * (f.len * tPos)
        val back = tip - f.dir * (f.len * BONE_CHEVRON_BACK)
        val wing = f.width * BONE_CHEVRON_WING
        pushLine(out, tip, back + f.u * wing, col)
        pushLine(out, tip, back - f.u * wing, col)
        pushLine(out, tip, back + f.v * wing, col)
        pushLine(out, tip, back - f.v * wing, col)
    }

    private fun appendBoneJointSphere(out: FloatBatch, center: Vec3, radius: Float, f: BoneFrame, col: Rgba) {
        appendBoneJointRing(out, center, radius, f.u to f.v, col)
        appendBoneJointRing(out, center, radius, f.u to f.dir, col)
        appendBoneJointRing(out, center, radius, f.v to f.dir, col)
    }

    private fun appendBoneJointRing(out: FloatBatch, center: Vec3, radius: Float, axes: Pair<Vec3, Vec3>, col: Rgba) {
        val (axA, axB) = axes
        for (i in 0 until BONE_RING_SEGS) {
            val j = (i + 1) % BONE_RING_SEGS
            val p0 = center + axA * (boneRingCos[i] * radius) + axB * (boneRingSin[i] * radius)
            val p1 = center + axA * (boneRingCos[j] * radius) + axB * (boneRingSin[j] * radius)
            pushLine(out, p0, p1, col)
        }
    }

    private fun boneBasis(n: Vec3): Pair<Vec3, Vec3> {
        val ref = if (abs(n.y) < BONE_ORTHO_THRESH) Vec3.UNIT_Y else Vec3.UNIT_X
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        return u to v
    }

    private fun pushPointQuad(out: FloatBatch, p: Vec3, col: Rgba, sizePx: Float) {
        out.ensure(QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        val corners = QUAD_CORNERS
        for (i in 0 until QUAD_VERTS_PER_POINT) {
            out.put(p.x)
            out.put(p.y)
            out.put(p.z)
            out.put(corners[i * 2])
            out.put(corners[i * 2 + 1])
            out.put(col.r)
            out.put(col.g)
            out.put(col.b)
            out.put(col.a)
            out.put(sizePx)
        }
    }

    private val QUAD_CORNERS = floatArrayOf(
        -1f, -1f,
        1f, -1f,
        1f, 1f,
        -1f, -1f,
        1f, 1f,
        -1f, 1f,
    )
}
