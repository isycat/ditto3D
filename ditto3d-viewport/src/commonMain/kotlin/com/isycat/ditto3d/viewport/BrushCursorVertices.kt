package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val LINE_COMPONENTS = 7
private const val TWO_PI = 2.0 * PI
internal const val OVERLAY_NORMAL_EPS = 1e-8f
private const val CURSOR_SEGMENTS = 36
private const val CURSOR_LIFT_RATIO = 0.02f
private const val CURSOR_INNER_MIN_RATIO = 0.02f
private const val CURSOR_INNER_MAX_RATIO = 0.98f
private const val CURSOR_NORMAL_RATIO = 0.35f
private const val CURSOR_INNER_ALPHA = 0.55f
private const val CURSOR_STROKE_ALPHA = 0.92f

internal data class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f)

private class CircleFrame(val center: Vec3, val u: Vec3, val v: Vec3, val radius: Float)

internal class FloatBatch(initialCap: Int = 256) {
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

private val CURSOR_COS = FloatArray(CURSOR_SEGMENTS + 1) { i ->
    cos(i.toDouble() / CURSOR_SEGMENTS * TWO_PI).toFloat()
}
private val CURSOR_SIN = FloatArray(CURSOR_SEGMENTS + 1) { i ->
    sin(i.toDouble() / CURSOR_SEGMENTS * TWO_PI).toFloat()
}

internal fun accentRgba(alpha: Float = 1f): Rgba = ViewportPalette.accent.let { Rgba(it.red, it.green, it.blue, alpha) }
private fun errorRgba(alpha: Float = 1f): Rgba = ViewportPalette.error.let { Rgba(it.red, it.green, it.blue, alpha) }
internal fun brushCursorVertices(cursor: SculptCursorState?): FloatArray {
    if (cursor == null) return FloatArray(0)
    val inner = cursor.innerRatio.coerceIn(0f, 1f)
    val hasInner = inner in CURSOR_INNER_MIN_RATIO..CURSOR_INNER_MAX_RATIO
    val rings = if (hasInner) 2 else 1
    val out = FloatBatch((rings * CURSOR_SEGMENTS + 1) * 2 * LINE_COMPONENTS)
    appendSculptCursor(cursor, inner, hasInner, out)
    return out.toArray()
}

private fun appendSculptCursor(cursor: SculptCursorState, inner: Float, hasInner: Boolean, out: FloatBatch) {
    val n = if (cursor.normal.length() > OVERLAY_NORMAL_EPS) cursor.normal.normalized() else Vec3.UNIT_Y
    val ref = if (abs(n.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
    val u = ref.cross(n).normalized()
    val v = n.cross(u).normalized()
    val lift = cursor.shownRadius * CURSOR_LIFT_RATIO
    val cx = cursor.center.x + n.x * lift
    val cy = cursor.center.y + n.y * lift
    val cz = cursor.center.z + n.z * lift
    val col = when {
        cursor.inverted -> errorRgba()
        cursor.stroking -> accentRgba(CURSOR_STROKE_ALPHA)
        else -> accentRgba()
    }
    appendCircle(out, CircleFrame(Vec3(cx, cy, cz), u, v, cursor.shownRadius), col)
    if (hasInner) {
        appendCircle(out, CircleFrame(Vec3(cx, cy, cz), u, v, cursor.shownRadius * inner), accentRgba(CURSOR_INNER_ALPHA))
    }
    val tipLen = cursor.shownRadius * CURSOR_NORMAL_RATIO
    out.ensure(2 * LINE_COMPONENTS)
    putVertexUnchecked(out, cx, cy, cz, col)
    putVertexUnchecked(out, cx + n.x * tipLen, cy + n.y * tipLen, cz + n.z * tipLen, col)
}

private fun appendCircle(out: FloatBatch, frame: CircleFrame, col: Rgba) {
    val cx = frame.center.x
    val cy = frame.center.y
    val cz = frame.center.z
    val ux = frame.u.x * frame.radius
    val uy = frame.u.y * frame.radius
    val uz = frame.u.z * frame.radius
    val vx = frame.v.x * frame.radius
    val vy = frame.v.y * frame.radius
    val vz = frame.v.z * frame.radius
    out.ensure(CURSOR_SEGMENTS * 2 * LINE_COMPONENTS)
    var px = cx + ux
    var py = cy + uy
    var pz = cz + uz
    for (i in 1..CURSOR_SEGMENTS) {
        val ca = CURSOR_COS[i]
        val sa = CURSOR_SIN[i]
        val nx = cx + ux * ca + vx * sa
        val ny = cy + uy * ca + vy * sa
        val nz = cz + uz * ca + vz * sa
        putVertexUnchecked(out, px, py, pz, col)
        putVertexUnchecked(out, nx, ny, nz, col)
        px = nx
        py = ny
        pz = nz
    }
}

private fun putVertexUnchecked(out: FloatBatch, x: Float, y: Float, z: Float, col: Rgba) {
    out.put(x)
    out.put(y)
    out.put(z)
    out.put(col.r)
    out.put(col.g)
    out.put(col.b)
    out.put(col.a)
}

internal fun pushLine(out: FloatBatch, a: Vec3, b: Vec3, col: Rgba) {
    pushVertex(out, a, col)
    pushVertex(out, b, col)
}

internal fun pushVertex(out: FloatBatch, p: Vec3, col: Rgba) {
    out.ensure(LINE_COMPONENTS)
    out.put(p.x)
    out.put(p.y)
    out.put(p.z)
    out.put(col.r)
    out.put(col.g)
    out.put(col.b)
    out.put(col.a)
}
