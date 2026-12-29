package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.SurfaceRenderView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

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
    private const val IDLE_DOT_SIZE_PX = 5.5f
    private const val SEL_DOT_SIZE_PX = 9.0f
    private const val IDLE_VERT_ALPHA = 0.80f
    private const val FACE_SEL_ALPHA = 0.55f
    private const val SEAM_RED_R = 1.0f
    private const val SEAM_RED_G = 0.22f
    private const val SEAM_RED_B = 0.22f
    private const val UV_CUT_ORANGE_R = 1.0f
    private const val UV_CUT_ORANGE_G = 0.56f
    private const val UV_CUT_ORANGE_B = 0.22f
    private const val UV_CUT_ALPHA = 0.92f
    private const val WIRE_DARK_SCALE = 0.5f
    private const val WIRE_SHADED_ALPHA = 0.78f
    private const val WIRE_SHADED_UNSEL_ALPHA = 0.48f
    private const val WIRE_VOID_ALPHA = 0.86f
    private const val WIRE_UNSEL_ALPHA = 0.45f
    private const val MAX_IDLE_VERTEX_MARKERS = 16384
    private const val WORD_SHIFT = 6
    private const val WORD_MASK = 63

    private fun wireDefaultRgba(): Rgba = Ditto3dTheme.colors.textMuted.let { Rgba(it.red, it.green, it.blue, WIRE_UNSEL_ALPHA) }
    private fun wireDarkRgba(alpha: Float): Rgba = Ditto3dTheme.colors.window.let {
        Rgba(it.red * WIRE_DARK_SCALE, it.green * WIRE_DARK_SCALE, it.blue * WIRE_DARK_SCALE, alpha)
    }

    /** The edges of the chosen meshes and of the others. Lavender marks what is chosen, so edges to choose from are grey. */
    private fun wireEdgeColors(onSolidMesh: Boolean, inSubEdit: Boolean): Pair<Rgba, Rgba> = if (onSolidMesh) {
        wireDarkRgba(WIRE_SHADED_ALPHA) to wireDarkRgba(WIRE_SHADED_UNSEL_ALPHA)
    } else {
        (if (inSubEdit) wireDefaultRgba().copy(a = WIRE_VOID_ALPHA) else accentRgba(WIRE_VOID_ALPHA)) to wireDefaultRgba()
    }

    private class WirePalette(val sel: Rgba, val idle: Rgba, val picked: Rgba, val seam: Rgba, val uvCut: Rgba)

    private fun buildWirePalette(onSolidMesh: Boolean, inSubEdit: Boolean, share: Float): WirePalette {
        val (selWire, idleWire) = wireEdgeColors(onSolidMesh, inSubEdit)
        return WirePalette(
            sel = selWire.copy(a = selWire.a * share),
            idle = idleWire.copy(a = idleWire.a * share),
            picked = accentRgba(),
            seam = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, share),
            uvCut = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, share),
        )
    }

    private fun resolveWireEdgeColor(edgeFlag: Int, highlightSelected: Boolean, baseCol: Rgba, palette: WirePalette): Rgba = when {
        highlightSelected && (edgeFlag and EditOverlayView.EDGE_SELECTED_BIT) != 0 -> palette.picked
        (edgeFlag and EditOverlayView.EDGE_SEAM_BIT) != 0 -> palette.seam
        (edgeFlag and EditOverlayView.EDGE_UV_CUT_BIT) != 0 -> palette.uvCut
        else -> baseCol
    }

    /** Builds 7-float `[x, y, z, r, g, b, a]` wireframe line vertices for `dittomesh-gpu` depth-tested overlays. */
    fun buildWireframeLines(
        meshes: List<RenderMeshInput>,
        onSolidMesh: Boolean = true,
        showSelectedEdges: Boolean = false,
        share: Float = 1f,
    ): FloatArray {
        val totalEdges = meshes.sumOf { it.overlayView?.edges?.edgeCount ?: 0 }
        if (totalEdges == 0) return FloatArray(0)
        val out = FloatBatch(totalEdges * LINE_VERTEX_FLOATS * 2)
        val palette = buildWirePalette(onSolidMesh, showSelectedEdges, share)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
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
                pushSegLine(out, rv.moonshineVertices, a, c, col)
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
                pushSegLine(out, rv.moonshineVertices, a, c, if (isSeam) seamCol else cutCol)
            }
        }
        return out.toArray()
    }

    /** Builds translucent filled triangles for every selected face mapped strictly through `triToFace`. */
    fun buildSelectedFaces(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val fillCol = accentRgba(FACE_SEL_ALPHA)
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
                pushSegVertex(out, vSeg, i0, col)
                pushSegVertex(out, vSeg, i1, col)
                pushSegVertex(out, vSeg, i2, col)
            }
        }
    }

    /** Builds crisp 2D circular vertex dots as screen-space billboard quads (`GL_TRIANGLES`). */
    fun buildIdleVertexPoints(meshes: List<RenderMeshInput>, editContext: EditContext, onSolidMesh: Boolean = true): FloatArray {
        if (editContext != EditContext.Vertex) return FloatArray(0)
        val totalVerts = meshes.sumOf { if (it.selected) minOf(it.overlayRenderView?.vertexCount ?: 0, MAX_IDLE_VERTEX_MARKERS) else 0 }
        if (totalVerts == 0) return FloatArray(0)
        val out = FloatBatch(totalVerts * QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        val idleCol = wireEdgeColors(onSolidMesh, inSubEdit = true).first.copy(a = IDLE_VERT_ALPHA)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val rv = mesh.overlayRenderView ?: continue
            val vSeg = rv.moonshineVertices
            val vCount = rv.vertexCount
            val step = ((vCount + MAX_IDLE_VERTEX_MARKERS - 1) / MAX_IDLE_VERTEX_MARKERS).coerceAtLeast(1)
            var vIdx = 0
            while (vIdx < vCount) {
                pushSegPointQuad(out, vSeg, vIdx, idleCol, IDLE_DOT_SIZE_PX)
                vIdx += step
            }
        }
        return out.toArray()
    }

    /** Builds bright circular vertex dots as screen-space billboard quads (`GL_TRIANGLES`). */
    fun buildSelectedVertexPoints(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val selVertCol = accentRgba()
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
        val vSeg = rv.moonshineVertices
        val words = ov.selection.vertSelectWords
        for (wIdx in 0 until ov.selection.vertSelectWordCount) {
            var bits = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits)
                if (vIdx in 0 until rv.vertexCount) {
                    pushSegPointQuad(out, vSeg, vIdx, col, SEL_DOT_SIZE_PX)
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    fun buildSelectedEdges(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(512)
        val selEdgeCol = accentRgba()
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
        val vSeg = rv.moonshineVertices
        val pairs = ov.edges.edgePairs
        val flags = ov.edges.edgeFlags
        for (e in 0 until ov.edges.edgeCount) {
            if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and EditOverlayView.EDGE_SELECTED_BIT) == 0) continue
            val base = e.toLong() * EDGE_PAIR_BYTES
            val a = pairs.get(ValueLayout.JAVA_INT, base)
            val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            if (a in 0 until rv.vertexCount && c in 0 until rv.vertexCount) {
                pushSegLine(out, vSeg, a, c, col)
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
        val selEdgeCol = accentRgba()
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
        val vSeg = rv.moonshineVertices
        tallySelectedFaces(mesh, ov, rv).forEachOnce { a, b ->
            pushSegLine(out, vSeg, a, b, col)
        }
    }

    private fun tallySelectedFaces(mesh: RenderMeshInput, ov: EditOverlayView, rv: ZeroCopyRenderView): EdgeTally {
        val tris = rv.triIndices
        val words = ov.selection.faceSelectWords
        val wordCount = ov.selection.faceSelectWordCount
        val t2f = mesh.triToFace
        val t2fCount = mesh.triToFaceCount
        val outline = EdgeTally()
        for (t in 0 until rv.triCount) {
            val faceIdx = if (t2f != null && t < t2fCount) t2f.get(ValueLayout.JAVA_INT, t.toLong() * INT_BYTES) else t
            if (!isFaceBitSelected(words, wordCount, faceIdx)) continue
            val base = t.toLong() * TRI_STRIDE_BYTES
            val i0 = tris.get(ValueLayout.JAVA_INT, base)
            val i1 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            val i2 = tris.get(ValueLayout.JAVA_INT, base + INT_BYTES * 2L)
            if (i0 in 0 until rv.vertexCount && i1 in 0 until rv.vertexCount && i2 in 0 until rv.vertexCount) outline.add(i0, i1, i2)
        }
        return outline
    }

    /** The lines where [cuts] cross the meshes. */
    fun buildCuts(meshes: List<RenderMeshInput>, cuts: List<PlaneCut>): FloatArray {
        val out = FloatBatch()
        for (mesh in meshes) {
            val crossing = cuts.filter { it.crosses(mesh.id) }
            if (crossing.isNotEmpty()) appendCuts(out, mesh.surfaceView, crossing)
        }
        return out.toArray()
    }

    private fun appendCuts(out: FloatBatch, surface: SurfaceRenderView, cuts: List<PlaneCut>) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = surface.moonshineVertices
        val tris = surface.triIndices
        for (t in 0 until surface.triCount) {
            val base = t.toLong() * TRI_STRIDE_BYTES
            val a = readPos(vSeg, tris.get(ValueLayout.JAVA_INT, base), stride)
            val b = readPos(vSeg, tris.get(ValueLayout.JAVA_INT, base + INT_BYTES), stride)
            val c = readPos(vSeg, tris.get(ValueLayout.JAVA_INT, base + INT_BYTES * 2L), stride)
            for (cut in cuts) cut.through(a, b, c)?.let { (from, to) -> pushLine(out, from, to, cut.ink) }
        }
    }

    private fun isFaceBitSelected(words: MemorySegment, wordCount: Int, faceIdx: Int): Boolean {
        val wIdx = faceIdx ushr WORD_SHIFT
        if (wIdx !in 0 until wordCount) return false
        val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
        return (word and (1L shl (faceIdx and WORD_MASK))) != 0L
    }

    private fun readPos(vSeg: MemorySegment, idx: Int, stride: Long): Vec3 {
        val base = idx.toLong() * stride
        return Vec3(
            vSeg.get(ValueLayout.JAVA_FLOAT, base),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES * 2L),
        )
    }

    private fun pushSegVertex(out: FloatBatch, vSeg: MemorySegment, idx: Int, col: Rgba) {
        val base = idx.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        out.ensure(LINE_VERTEX_FLOATS)
        out.put(vSeg.get(ValueLayout.JAVA_FLOAT, base))
        out.put(vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES))
        out.put(vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES * 2L))
        out.put(col.r)
        out.put(col.g)
        out.put(col.b)
        out.put(col.a)
    }

    private fun pushSegLine(out: FloatBatch, vSeg: MemorySegment, a: Int, b: Int, col: Rgba) {
        pushSegVertex(out, vSeg, a, col)
        pushSegVertex(out, vSeg, b, col)
    }

    private fun pushSegPointQuad(out: FloatBatch, vSeg: MemorySegment, idx: Int, col: Rgba, sizePx: Float) {
        val base = idx.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val px = vSeg.get(ValueLayout.JAVA_FLOAT, base)
        val py = vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES)
        val pz = vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES * 2L)
        out.ensure(QUAD_VERTS_PER_POINT * POINT_VERTEX_FLOATS)
        val corners = QUAD_CORNERS
        for (i in 0 until QUAD_VERTS_PER_POINT) {
            out.put(px)
            out.put(py)
            out.put(pz)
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
