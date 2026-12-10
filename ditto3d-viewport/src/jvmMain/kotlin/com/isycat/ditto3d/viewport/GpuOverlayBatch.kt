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

/**
 * Builds packed `[x, y, z, r, g, b, a]` line and triangle batches for hardware OpenGL overlays:
 * wireframe edges, Edit Mode vertices (all + selected), selected edges, selected faces, and 3D brush rings.
 */
internal object GpuOverlayBatch {
    const val LINE_VERTEX_FLOATS: Int = 7
    const val LINE_VERTEX_BYTES: Int = 28
    const val LINE_COLOR_OFFSET: Long = 12L

    private const val INT_BYTES = 4L
    private const val LONG_BYTES = 8L
    private const val EDGE_PAIR_BYTES = 8L
    private const val TRI_STRIDE_BYTES = 12L
    private const val TWO_PI = 2.0 * PI
    private const val NORMAL_EPS = 1e-8f
    private const val CURSOR_SEGMENTS = 36
    private const val CURSOR_LIFT_RATIO = 0.02f
    private const val CURSOR_INNER_RATIO = 0.45f
    private const val CURSOR_NORMAL_RATIO = 0.35f
    private const val VERT_SEL_CROSS = 0.020f
    private const val VERT_IDLE_CROSS = 0.011f
    private const val MIN_VERT_CROSS = 0.010f
    private const val MAX_VERT_CROSS = 0.18f
    private const val IDLE_VERT_SCALE = 0.6f
    private const val IDLE_VERT_ALPHA = 0.65f
    private const val CURSOR_INNER_ALPHA = 0.55f
    private const val FACE_SEL_ALPHA = 0.34f
    private const val WIRE_ALPHA = 0.72f
    private const val WIRE_UNSEL_ALPHA = 0.42f

    private data class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f)

    private class CircleFrame(val center: Vec3, val u: Vec3, val v: Vec3, val radius: Float)

    private fun accentRgba(alpha: Float = 1f): Rgba = Ditto3dTheme.colors.accent.let { Rgba(it.red, it.green, it.blue, alpha) }
    private fun warningRgba(alpha: Float = 1f): Rgba = Ditto3dTheme.colors.warning.let { Rgba(it.red, it.green, it.blue, alpha) }
    private fun errorRgba(alpha: Float = 1f): Rgba = Ditto3dTheme.colors.error.let { Rgba(it.red, it.green, it.blue, alpha) }
    private fun wireDefaultRgba(): Rgba = Ditto3dTheme.colors.textMuted.let { Rgba(it.red, it.green, it.blue, WIRE_UNSEL_ALPHA) }

    fun buildWireframe(meshes: List<RenderMeshInput>): FloatArray {
        val out = ArrayList<Float>()
        val selWire = accentRgba(WIRE_ALPHA)
        val idleWire = wireDefaultRgba()
        val pickedEdge = warningRgba(1f)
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
                val col = if ((edgeFlag and EditOverlayView.EDGE_SELECTED_BIT) != 0) pickedEdge else baseCol
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), col)
            }
        }
        return out.toFloatArray()
    }

    /** Builds translucent filled triangles for every selected face in Face Edit Mode (dittoCAD highlight style). */
    fun buildSelectedFaces(meshes: List<RenderMeshInput>): FloatArray {
        val out = ArrayList<Float>()
        val fillCol = accentRgba(FACE_SEL_ALPHA)
        for (mesh in meshes) {
            val ov = mesh.overlayView
            val rv = mesh.overlayRenderView
            if (ov != null && rv != null && ov.selection.faceSelectWordCount > 0) {
                appendSelectedFaces(out, ov, rv, fillCol)
            }
        }
        return out.toFloatArray()
    }

    private fun appendSelectedFaces(out: ArrayList<Float>, ov: EditOverlayView, rv: ZeroCopyRenderView, col: Rgba) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val tris = rv.triIndices
        val words = ov.selection.faceSelectWords
        val wordCount = ov.selection.faceSelectWordCount
        val maxTri = minOf(rv.triCount, wordCount * Long.SIZE_BITS)
        for (t in 0 until maxTri) {
            val wIdx = t ushr WORD_SHIFT
            val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            if ((word and (1L shl (t and WORD_MASK))) == 0L) continue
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

    /** Builds unselected vertex markers in Vertex Edit Mode so every vertex is clearly visible to pick. */
    fun buildIdleVertices(meshes: List<RenderMeshInput>, cameraDistance: Float, editContext: EditContext): FloatArray {
        if (editContext != EditContext.Vertex) return FloatArray(0)
        val out = ArrayList<Float>()
        val half = (cameraDistance * VERT_IDLE_CROSS).coerceIn(MIN_VERT_CROSS * IDLE_VERT_SCALE, MAX_VERT_CROSS * IDLE_VERT_SCALE)
        val idleCol = accentRgba(IDLE_VERT_ALPHA)
        for (mesh in meshes) {
            if (!mesh.selected) continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val limit = minOf(rv.vertexCount, MAX_IDLE_VERTEX_MARKERS)
            for (vIdx in 0 until limit) {
                pushCross(out, readPos(vSeg, vIdx, stride), half, idleCol)
            }
        }
        return out.toFloatArray()
    }

    fun buildSelectedElements(meshes: List<RenderMeshInput>, cameraDistance: Float): FloatArray {
        val out = ArrayList<Float>()
        val half = (cameraDistance * VERT_SEL_CROSS).coerceIn(MIN_VERT_CROSS, MAX_VERT_CROSS)
        val selVertCol = warningRgba(1f)
        val selEdgeCol = warningRgba(1f)
        for (mesh in meshes) {
            appendMeshSelectedElements(out, mesh, half, selVertCol, selEdgeCol)
        }
        return out.toFloatArray()
    }

    private fun appendMeshSelectedElements(out: ArrayList<Float>, mesh: RenderMeshInput, half: Float, selVertCol: Rgba, selEdgeCol: Rgba) {
        val ov = mesh.overlayView ?: return
        val rv = mesh.overlayRenderView ?: return
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        appendSelectedVertices(out, ov, rv, half, selVertCol)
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
    }

    private fun appendSelectedVertices(out: ArrayList<Float>, ov: EditOverlayView, rv: ZeroCopyRenderView, half: Float, col: Rgba) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val words = ov.selection.vertSelectWords
        for (wIdx in 0 until ov.selection.vertSelectWordCount) {
            var bits = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits)
                if (vIdx in 0 until rv.vertexCount) {
                    pushCross(out, readPos(vSeg, vIdx, stride), half, col)
                }
                bits = bits and (bits - 1L)
            }
        }
    }

    fun buildForeground(cursor: SculptCursorState?): FloatArray {
        if (cursor == null) return FloatArray(0)
        val out = ArrayList<Float>()
        appendSculptCursor(cursor, out)
        return out.toFloatArray()
    }

    private fun readPos(vSeg: MemorySegment, idx: Int, stride: Long): Vec3 {
        val base = idx.toLong() * stride
        return Vec3(
            vSeg.get(ValueLayout.JAVA_FLOAT, base),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES),
            vSeg.get(ValueLayout.JAVA_FLOAT, base + INT_BYTES * 2L),
        )
    }

    private fun appendSculptCursor(cursor: SculptCursorState, out: ArrayList<Float>) {
        val n = if (cursor.normal.length() > NORMAL_EPS) cursor.normal.normalized() else Vec3.UNIT_Y
        val ref = if (abs(n.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        val center = cursor.center + n * (cursor.radius * CURSOR_LIFT_RATIO)
        val col = when {
            cursor.inverted -> errorRgba()
            cursor.stroking -> warningRgba()
            else -> accentRgba()
        }
        appendCircle(out, CircleFrame(center, u, v, cursor.radius), col)
        appendCircle(out, CircleFrame(center, u, v, cursor.radius * CURSOR_INNER_RATIO), accentRgba(CURSOR_INNER_ALPHA))
        pushLine(out, center, center + n * (cursor.radius * CURSOR_NORMAL_RATIO), col)
    }

    private fun appendCircle(out: ArrayList<Float>, frame: CircleFrame, col: Rgba) {
        var prev = frame.center + frame.u * frame.radius
        for (i in 1..CURSOR_SEGMENTS) {
            val ang = (i.toDouble() / CURSOR_SEGMENTS * TWO_PI).toFloat()
            val next = frame.center + frame.u * (cos(ang) * frame.radius) + frame.v * (sin(ang) * frame.radius)
            pushLine(out, prev, next, col)
            prev = next
        }
    }

    private fun pushCross(out: ArrayList<Float>, p: Vec3, half: Float, col: Rgba) {
        pushLine(out, p - Vec3(half, 0f, 0f), p + Vec3(half, 0f, 0f), col)
        pushLine(out, p - Vec3(0f, half, 0f), p + Vec3(0f, half, 0f), col)
        pushLine(out, p - Vec3(0f, 0f, half), p + Vec3(0f, 0f, half), col)
    }

    private fun pushLine(out: ArrayList<Float>, a: Vec3, b: Vec3, col: Rgba) {
        pushVertex(out, a, col)
        pushVertex(out, b, col)
    }

    private fun pushVertex(out: ArrayList<Float>, p: Vec3, col: Rgba) {
        out.add(p.x)
        out.add(p.y)
        out.add(p.z)
        out.add(col.r)
        out.add(col.g)
        out.add(col.b)
        out.add(col.a)
    }

    private const val MAX_IDLE_VERTEX_MARKERS = 8192
    private const val WORD_SHIFT = 6
    private const val WORD_MASK = 63
}
