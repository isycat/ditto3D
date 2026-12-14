package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds depth-tested soft-edged translucent mirror-like symmetry plane quads (`GL_TRIANGLES`):
 * - Planar mode: YZ (X mirror), XZ (Y mirror), and XY (Z mirror) mirror sheets cutting through meshes
 * - Radial mode: N-fold soft radial half-planes radiating from the symmetry axis + spine line
 *
 * Vertex layout (12 floats = 48 bytes): `[px, py, pz, nx, ny, nz, u, v, r, g, b, a]`.
 */
internal object GpuSymmetryPlaneBatch {
    const val VERTEX_FLOATS: Int = 12
    const val VERTEX_BYTES: Int = 48
    const val NORMAL_OFFSET: Long = 12L
    const val UV_OFFSET: Long = 24L
    const val COLOR_OFFSET: Long = 32L

    private const val PLANAR_BASE_ALPHA = 0.14f
    private const val RADIAL_BASE_ALPHA = 0.10f
    private const val TWO_PI = 2.0 * PI
    private const val INITIAL_FLOATS = 256

    fun buildTriangles(sym: SymmetryPlaneOverlay?): FloatArray {
        if (sym == null || !sym.anyActive) return FloatArray(0)
        val out = FloatBatch(INITIAL_FLOATS)
        val c = Ditto3dTheme.colors
        val o = sym.origin
        val e = sym.extent
        if (sym.kind == SymmetryKind.Planar) {
            if (sym.mirrorX) {
                val col = Rgba(c.axisX.red, c.axisX.green, c.axisX.blue, PLANAR_BASE_ALPHA)
                pushMirrorQuad(out, QuadSpec(o, Vec3.UNIT_Y * e, Vec3.UNIT_Z * e, Vec3.UNIT_X, col))
            }
            if (sym.mirrorY) {
                val col = Rgba(c.axisY.red, c.axisY.green, c.axisY.blue, PLANAR_BASE_ALPHA)
                pushMirrorQuad(out, QuadSpec(o, Vec3.UNIT_X * e, Vec3.UNIT_Z * e, Vec3.UNIT_Y, col))
            }
            if (sym.mirrorZ) {
                val col = Rgba(c.axisZ.red, c.axisZ.green, c.axisZ.blue, PLANAR_BASE_ALPHA)
                pushMirrorQuad(out, QuadSpec(o, Vec3.UNIT_X * e, Vec3.UNIT_Y * e, Vec3.UNIT_Z, col))
            }
        } else if (sym.radialCount >= 2) {
            appendRadialSectors(sym, out)
        }
        return out.toArray()
    }

    private fun appendRadialSectors(sym: SymmetryPlaneOverlay, out: FloatBatch) {
        val c = Ditto3dTheme.colors
        val (axisDir, basisU, basisV, axisCol) = when (sym.radialAxis) {
            0 -> RadialFrame(Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z, Rgba(c.axisX.red, c.axisX.green, c.axisX.blue, RADIAL_BASE_ALPHA))
            2 -> RadialFrame(Vec3.UNIT_Z, Vec3.UNIT_X, Vec3.UNIT_Y, Rgba(c.axisZ.red, c.axisZ.green, c.axisZ.blue, RADIAL_BASE_ALPHA))
            else -> RadialFrame(Vec3.UNIT_Y, Vec3.UNIT_X, Vec3.UNIT_Z, Rgba(c.axisY.red, c.axisY.green, c.axisY.blue, RADIAL_BASE_ALPHA))
        }
        val n = sym.radialCount.coerceIn(2, MAX_RADIAL_SECTORS)
        val e = sym.extent
        val o = sym.origin
        for (i in 0 until n) {
            val ang = i * (TWO_PI / n.toDouble())
            val ca = cos(ang).toFloat()
            val sa = sin(ang).toFloat()
            val dirR = basisU * ca + basisV * sa
            val nrm = axisDir.cross(dirR).normalized()
            pushHalfPlane(out, QuadSpec(o, dirR * e, axisDir * e, nrm, axisCol))
        }
    }

    private fun pushMirrorQuad(out: FloatBatch, q: QuadSpec) {
        val p0 = q.o - q.u - q.v
        val p1 = q.o + q.u - q.v
        val p2 = q.o + q.u + q.v
        val p3 = q.o - q.u + q.v
        pushVert(out, p0, -1f, -1f, q)
        pushVert(out, p1, 1f, -1f, q)
        pushVert(out, p2, 1f, 1f, q)
        pushVert(out, p0, -1f, -1f, q)
        pushVert(out, p2, 1f, 1f, q)
        pushVert(out, p3, -1f, 1f, q)
    }

    private fun pushHalfPlane(out: FloatBatch, q: QuadSpec) {
        val p0 = q.o - q.v
        val p1 = q.o + q.u - q.v
        val p2 = q.o + q.u + q.v
        val p3 = q.o + q.v
        pushVert(out, p0, 0f, -1f, q)
        pushVert(out, p1, 1f, -1f, q)
        pushVert(out, p2, 1f, 1f, q)
        pushVert(out, p0, 0f, -1f, q)
        pushVert(out, p2, 1f, 1f, q)
        pushVert(out, p3, 0f, 1f, q)
    }

    private fun pushVert(out: FloatBatch, p: Vec3, u: Float, v: Float, q: QuadSpec) {
        out.add(p.x, p.y, p.z)
        out.add(q.n.x, q.n.y, q.n.z)
        out.add(u, v)
        out.add(q.col.r, q.col.g, q.col.b, q.col.a)
    }

    private class QuadSpec(val o: Vec3, val u: Vec3, val v: Vec3, val n: Vec3, val col: Rgba)

    private data class RadialFrame(val axis: Vec3, val u: Vec3, val v: Vec3, val col: Rgba)

    private data class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f)

    private class FloatBatch(initialCap: Int = 256) {
        private var buf = FloatArray(initialCap)
        private var size = 0

        fun add(a: Float, b: Float) {
            ensure(2)
            buf[size++] = a
            buf[size++] = b
        }

        fun add(a: Float, b: Float, c: Float) {
            ensure(VEC3_COUNT)
            buf[size++] = a
            buf[size++] = b
            buf[size++] = c
        }

        fun add(a: Float, b: Float, c: Float, d: Float) {
            ensure(VEC4_COUNT)
            buf[size++] = a
            buf[size++] = b
            buf[size++] = c
            buf[size++] = d
        }

        fun toArray(): FloatArray = buf.copyOf(size)

        private fun ensure(extra: Int) {
            val needed = size + extra
            if (needed <= buf.size) return
            buf = buf.copyOf(maxOf(buf.size * 2, needed))
        }
    }

    private const val VEC3_COUNT = 3
    private const val VEC4_COUNT = 4
    private const val MAX_RADIAL_SECTORS = 16
}
