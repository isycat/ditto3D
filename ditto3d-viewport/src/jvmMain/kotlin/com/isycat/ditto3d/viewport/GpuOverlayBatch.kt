package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import java.lang.foreign.ValueLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds packed `[x, y, z, r, g, b, a]` line vertex batches for hardware OpenGL overlays
 * (wireframe edges, highlighted selected edges/vertices in Edit mode, and 3D sculpt brush rings).
 */
internal object GpuOverlayBatch {
    const val LINE_VERTEX_FLOATS: Int = 7
    const val LINE_VERTEX_BYTES: Int = 28
    const val LINE_COLOR_OFFSET: Long = 12L

    private const val INT_BYTES = 4L
    private const val LONG_BYTES = 8L
    private const val EDGE_PAIR_BYTES = 8L
    private const val TWO_PI = 2.0 * PI
    private const val NORMAL_EPS = 1e-8f
    private const val CURSOR_SEGMENTS = 36
    private const val CURSOR_LIFT_RATIO = 0.02f
    private const val CURSOR_INNER_RATIO = 0.45f
    private const val CURSOR_NORMAL_RATIO = 0.35f
    private const val VERT_CROSS_SIZE = 0.028f
    private const val MIN_VERT_CROSS = 0.015f
    private const val MAX_VERT_CROSS = 0.25f

    // Aligned with EditorColors (moonshine / toolkit-ui).
    private const val ACCENT_R = 0.541f
    private const val ACCENT_G = 0.706f
    private const val ACCENT_B = 1.0f
    private const val WARN_R = 0.949f
    private const val WARN_G = 0.710f
    private const val WARN_B = 0.239f
    private const val ERR_R = 0.937f
    private const val ERR_G = 0.357f
    private const val ERR_B = 0.357f
    private const val WIRE_SEL_R = 0.541f
    private const val WIRE_SEL_G = 0.706f
    private const val WIRE_SEL_B = 1.0f
    private const val WIRE_DEF_R = 0.26f
    private const val WIRE_DEF_G = 0.28f
    private const val WIRE_DEF_B = 0.33f
    private const val CURSOR_IN_R = 0.36f
    private const val CURSOR_IN_G = 0.52f
    private const val CURSOR_IN_B = 0.85f

    private data class Rgb(val r: Float, val g: Float, val b: Float)

    private class CircleFrame(val center: Vec3, val u: Vec3, val v: Vec3, val radius: Float)

    fun buildWireframe(meshes: List<RenderMeshInput>): FloatArray {
        val out = ArrayList<Float>()
        for (mesh in meshes) {
            val ov = mesh.overlayView ?: continue
            val rv = mesh.overlayRenderView ?: continue
            val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
            val vSeg = rv.moonshineVertices
            val pairs = ov.edges.edgePairs
            val flags = ov.edges.edgeFlags
            val baseCol = if (mesh.selected) Rgb(WIRE_SEL_R, WIRE_SEL_G, WIRE_SEL_B) else Rgb(WIRE_DEF_R, WIRE_DEF_G, WIRE_DEF_B)
            val selCol = Rgb(WARN_R, WARN_G, WARN_B)
            for (e in 0 until ov.edges.edgeCount) {
                val base = e.toLong() * EDGE_PAIR_BYTES
                val a = pairs.get(ValueLayout.JAVA_INT, base)
                val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
                if (a !in 0 until rv.vertexCount || c !in 0 until rv.vertexCount) continue
                val edgeFlag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
                val col = if ((edgeFlag and 1) != 0) selCol else baseCol
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), col)
            }
        }
        return out.toFloatArray()
    }

    fun buildSelectedElements(meshes: List<RenderMeshInput>, cameraDistance: Float): FloatArray {
        val out = ArrayList<Float>()
        val half = (cameraDistance * VERT_CROSS_SIZE).coerceIn(MIN_VERT_CROSS, MAX_VERT_CROSS)
        val selVertCol = Rgb(WARN_R, WARN_G, WARN_B)
        val selEdgeCol = Rgb(ACCENT_R, ACCENT_G, ACCENT_B)
        for (mesh in meshes) {
            appendMeshSelectedElements(out, mesh, half, selVertCol, selEdgeCol)
        }
        return out.toFloatArray()
    }

    private fun appendMeshSelectedElements(out: ArrayList<Float>, mesh: RenderMeshInput, half: Float, selVertCol: Rgb, selEdgeCol: Rgb) {
        val ov = mesh.overlayView ?: return
        val rv = mesh.overlayRenderView ?: return
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        appendSelectedVertices(out, ov, rv, half, selVertCol)
        val pairs = ov.edges.edgePairs
        val flags = ov.edges.edgeFlags
        for (e in 0 until ov.edges.edgeCount) {
            if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and 1) == 0) continue
            val base = e.toLong() * EDGE_PAIR_BYTES
            val a = pairs.get(ValueLayout.JAVA_INT, base)
            val c = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
            if (a in 0 until rv.vertexCount && c in 0 until rv.vertexCount) {
                pushLine(out, readPos(vSeg, a, stride), readPos(vSeg, c, stride), selEdgeCol)
            }
        }
    }

    private fun appendSelectedVertices(
        out: ArrayList<Float>,
        ov: com.isycat.ditto3d.kernel.EditOverlayView,
        rv: com.isycat.ditto3d.kernel.ZeroCopyRenderView,
        half: Float,
        col: Rgb,
    ) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vSeg = rv.moonshineVertices
        val words = ov.selection.vertSelectWords
        for (wIdx in 0 until ov.selection.vertSelectWordCount) {
            var bits = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
            while (bits != 0L) {
                val vIdx = wIdx * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits)
                if (vIdx in 0 until rv.vertexCount) {
                    val p = readPos(vSeg, vIdx, stride)
                    pushLine(out, p - Vec3(half, 0f, 0f), p + Vec3(half, 0f, 0f), col)
                    pushLine(out, p - Vec3(0f, half, 0f), p + Vec3(0f, half, 0f), col)
                    pushLine(out, p - Vec3(0f, 0f, half), p + Vec3(0f, 0f, half), col)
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

    private fun readPos(vSeg: java.lang.foreign.MemorySegment, idx: Int, stride: Long): Vec3 {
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
            cursor.inverted -> Rgb(ERR_R, ERR_G, ERR_B)
            cursor.stroking -> Rgb(WARN_R, WARN_G, WARN_B)
            else -> Rgb(ACCENT_R, ACCENT_G, ACCENT_B)
        }
        appendCircle(out, CircleFrame(center, u, v, cursor.radius), col)
        appendCircle(out, CircleFrame(center, u, v, cursor.radius * CURSOR_INNER_RATIO), Rgb(CURSOR_IN_R, CURSOR_IN_G, CURSOR_IN_B))
        pushLine(out, center, center + n * (cursor.radius * CURSOR_NORMAL_RATIO), col)
    }

    private fun appendCircle(out: ArrayList<Float>, frame: CircleFrame, col: Rgb) {
        var prev = frame.center + frame.u * frame.radius
        for (i in 1..CURSOR_SEGMENTS) {
            val ang = (i.toDouble() / CURSOR_SEGMENTS * TWO_PI).toFloat()
            val next = frame.center + frame.u * (cos(ang) * frame.radius) + frame.v * (sin(ang) * frame.radius)
            pushLine(out, prev, next, col)
            prev = next
        }
    }

    private fun pushLine(out: ArrayList<Float>, a: Vec3, b: Vec3, col: Rgb) {
        out.add(a.x)
        out.add(a.y)
        out.add(a.z)
        out.add(col.r)
        out.add(col.g)
        out.add(col.b)
        out.add(1f)
        out.add(b.x)
        out.add(b.y)
        out.add(b.z)
        out.add(col.r)
        out.add(col.g)
        out.add(col.b)
        out.add(1f)
    }
}
