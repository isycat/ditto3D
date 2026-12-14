package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SymmetryKind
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

/** Optional 3D symmetry plane / radial sector indicator drawn depth-tested through meshes. */
data class SymmetryPlaneOverlay(
    val kind: SymmetryKind = SymmetryKind.Planar,
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val mirrorZ: Boolean = false,
    val radialCount: Int = 0,
    val radialAxis: Int = 1,
    val origin: Vec3 = Vec3.ZERO,
    val extent: Float = 1.6f,
    val showPlane: Boolean = false,
) {
    val anyActive: Boolean
        get() = showPlane && (
            (kind == SymmetryKind.Planar && (mirrorX || mirrorY || mirrorZ)) ||
                (kind == SymmetryKind.Radial && radialCount >= 2)
            )
}

/**
 * Builds packed GPU overlay batches:
 * - Wireframe edges `[x, y, z, nx, ny, nz, r, g, b, a]` with vertex normals for backface culling
 * - Circular screen-space vertex dots `[x, y, z, nx, ny, nz, r, g, b, a, size]` (GL_POINTS, no 3D crosses)
 * - Selected faces mapped via `triToFace` (exact even after dissolves/deletes)
 * - Selected edges, 3D brush rings, and symmetry mirror plane frames
 */
internal object GpuOverlayBatch {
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
    private const val TWO_PI = 2.0 * PI
    private const val NORMAL_EPS = 1e-8f
    private const val CURSOR_SEGMENTS = 36
    private const val CURSOR_LIFT_RATIO = 0.02f
    private const val CURSOR_INNER_RATIO = 0.45f
    private const val CURSOR_NORMAL_RATIO = 0.35f
    private const val IDLE_DOT_SIZE_PX = 5.5f
    private const val SEL_DOT_SIZE_PX = 9.0f
    private const val IDLE_VERT_ALPHA = 0.80f
    private const val CURSOR_INNER_ALPHA = 0.55f
    private const val CURSOR_STROKE_ALPHA = 0.92f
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

    private data class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f)

    private class CircleFrame(val center: Vec3, val u: Vec3, val v: Vec3, val radius: Float)

    private class FloatBatch(initialCap: Int = 256) {
        private var buf: FloatArray = FloatArray(initialCap.coerceAtLeast(16))
        var size: Int = 0
            private set

        fun ensure(extra: Int) {
            val need = size + extra
            if (need <= buf.size) return
            var next = buf.size
            while (next < need) next = next shl 1
            buf = buf.copyOf(next)
        }

        fun put(v: Float) {
            buf[size++] = v
        }

        fun toArray(): FloatArray = if (size == buf.size) buf else buf.copyOf(size)
    }

    private fun accentRgba(alpha: Float = 1f): Rgba = Ditto3dTheme.colors.accent.let { Rgba(it.red, it.green, it.blue, alpha) }
    private fun selectionMagentaRgba(alpha: Float = 1f): Rgba = Rgba(SELECTION_MAGENTA_R, SELECTION_MAGENTA_G, SELECTION_MAGENTA_B, alpha)
    private fun errorRgba(alpha: Float = 1f): Rgba = Ditto3dTheme.colors.error.let { Rgba(it.red, it.green, it.blue, alpha) }
    private fun wireDefaultRgba(): Rgba = Ditto3dTheme.colors.textMuted.let { Rgba(it.red, it.green, it.blue, WIRE_UNSEL_ALPHA) }
    private fun wireDarkRgba(alpha: Float): Rgba = Ditto3dTheme.colors.window.let {
        Rgba(it.red * WIRE_DARK_SCALE, it.green * WIRE_DARK_SCALE, it.blue * WIRE_DARK_SCALE, alpha)
    }

    private fun wireEdgeColors(onSolidMesh: Boolean): Pair<Rgba, Rgba> = if (onSolidMesh) {
        wireDarkRgba(WIRE_SHADED_ALPHA) to wireDarkRgba(WIRE_SHADED_UNSEL_ALPHA)
    } else {
        accentRgba(WIRE_VOID_ALPHA) to wireDefaultRgba()
    }

    fun buildWireframe(meshes: List<RenderMeshInput>, onSolidMesh: Boolean = true): FloatArray {
        val totalEdges = meshes.sumOf { it.overlayView?.edges?.edgeCount ?: 0 }
        if (totalEdges == 0) return FloatArray(0)
        val out = FloatBatch(totalEdges * WIRE_VERTEX_FLOATS * 2)
        // High-contrast dark charcoal edges over shaded surfaces (like Blender) so lines never fade
        // into mid-grey highlights; bright lavender wires when viewing pure Wireframe over dark void.
        val (selWire, idleWire) = wireEdgeColors(onSolidMesh)
        val pickedEdge = selectionMagentaRgba(1f)
        val seamEdge = Rgba(SEAM_RED_R, SEAM_RED_G, SEAM_RED_B, 1f)
        val uvCutEdge = Rgba(UV_CUT_ORANGE_R, UV_CUT_ORANGE_G, UV_CUT_ORANGE_B, 1f)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val pairs = ov.edges.edgePairs
            val flags = ov.edges.edgeFlags
            val baseCol = if (mesh.selected) selWire else idleWire
            for (e in 0 until ov.edges.edgeCount) {
                val base = e.toLong() * EDGE_PAIR_BYTES
                val a = pairs.get(ValueLayout.JAVA_INT, base)
                val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
                if (a !in 0 until rv.vertexCount || c !in 0 until rv.vertexCount) continue
                val edgeFlag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
                val col = when {
                    (edgeFlag and EditOverlayView.EDGE_SELECTED_BIT) != 0 -> pickedEdge
                    (edgeFlag and EditOverlayView.EDGE_SEAM_BIT) != 0 -> seamEdge
                    (edgeFlag and EditOverlayView.EDGE_UV_CUT_BIT) != 0 -> uvCutEdge
                    else -> baseCol
                }
                pushWireVertex(out, readPos(vSeg, a, stride), readOctNormal(vSeg, a, stride), col)
                pushWireVertex(out, readPos(vSeg, c, stride), readOctNormal(vSeg, c, stride), col)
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
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            appendSelectedVertexPoints(out, ov, rv, selVertCol)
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
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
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
                    pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), selEdgeCol)
                }
            }
            if (ov.selection.faceSelectWordCount > 0) {
                appendSelectedFaceBoundaryEdges(out, mesh, ov, rv, selEdgeCol)
            }
        }
        return out.toArray()
    }

    /**
     * Emits only the outer boundary edges of selected face regions (edges touched by exactly one
     * selected triangle), skipping both internal quad/n-gon diagonals and shared interior seams.
     */
    fun buildSelectedFaceBoundaryEdges(meshes: List<RenderMeshInput>): FloatArray {
        val out = FloatBatch(256)
        val selEdgeCol = selectionMagentaRgba(1f)
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            if (ov.selection.faceSelectWordCount > 0) {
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

    fun buildForeground(cursor: SculptCursorState?): FloatArray {
        if (cursor == null) return FloatArray(0)
        val out = FloatBatch(1024)
        appendSculptCursor(cursor, out)
        return out.toArray()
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
        return if (len > NORMAL_EPS) Vec3(nx / len, ny / len, nz / len) else Vec3.UNIT_Y
    }

    private fun appendSculptCursor(cursor: SculptCursorState, out: FloatBatch) {
        val n = if (cursor.normal.length() > NORMAL_EPS) cursor.normal.normalized() else Vec3.UNIT_Y
        val ref = if (abs(n.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        val center = cursor.center + n * (cursor.radius * CURSOR_LIFT_RATIO)
        val col = when {
            cursor.inverted -> errorRgba()
            cursor.stroking -> accentRgba(CURSOR_STROKE_ALPHA)
            else -> accentRgba()
        }
        appendCircle(out, CircleFrame(center, u, v, cursor.radius), col)
        appendCircle(out, CircleFrame(center, u, v, cursor.radius * CURSOR_INNER_RATIO), accentRgba(CURSOR_INNER_ALPHA))
        pushLine(out, center, center + n * (cursor.radius * CURSOR_NORMAL_RATIO), col)
    }

    private fun appendCircle(out: FloatBatch, frame: CircleFrame, col: Rgba) {
        var prev = frame.center + frame.u * frame.radius
        for (i in 1..CURSOR_SEGMENTS) {
            val ang = (i.toDouble() / CURSOR_SEGMENTS * TWO_PI).toFloat()
            val next = frame.center + frame.u * (cos(ang) * frame.radius) + frame.v * (sin(ang) * frame.radius)
            pushLine(out, prev, next, col)
            prev = next
        }
    }

    private fun pushLine(out: FloatBatch, a: Vec3, b: Vec3, col: Rgba) {
        pushVertex(out, a, col)
        pushVertex(out, b, col)
    }

    private fun pushVertex(out: FloatBatch, p: Vec3, col: Rgba) {
        out.ensure(LINE_VERTEX_FLOATS)
        out.put(p.x)
        out.put(p.y)
        out.put(p.z)
        out.put(col.r)
        out.put(col.g)
        out.put(col.b)
        out.put(col.a)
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
