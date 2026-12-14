package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.EditOverlayFlags

/** Views borrowed for a single construction command on the scene worker. */
class ConstructionMesh(val vertices: BinaryBufferView, val triangles: BinaryBufferView, val triangleFaces: BinaryBufferView)

class ConstructionSelection(
    private val edgePairs: BinaryBufferView,
    private val edgeFlags: BinaryBufferView,
    private val vertexBits: BinaryBufferView,
    private val faceBits: BinaryBufferView,
) {
    fun fit(mesh: ConstructionMesh, context: EditContext, kind: SceneObjectKind): ConstructionData? {
        val indices = linkedSetOf<Int>()
        when (context) {
            EditContext.Vertex -> for (v in 0 until (mesh.vertices.byteSize / VERTEX_BYTES).toInt()) {
                if (vertexBits.selected(v)) indices.add(v)
            }
            EditContext.Edge -> for (edge in 0L until edgeFlags.byteSize) {
                if ((edgeFlags.getByte(edge).toInt() and EditOverlayFlags.EDGE_SELECTED_BIT) != 0) {
                    indices.add(edgePairs.getInt(edge * EDGE_BYTES))
                    indices.add(edgePairs.getInt(edge * EDGE_BYTES + INDEX_BYTES))
                }
            }
            else -> Unit
        }
        val normal = if (context == EditContext.Face || kind == SceneObjectKind.ConstructionPlane) {
            selectedFaces(mesh, if (context == EditContext.Face) indices else null, kind == SceneObjectKind.ConstructionPlane)
        } else {
            null
        }
        val points = indices.mapNotNull { mesh.position(it) }
        return when (kind) {
            SceneObjectKind.ConstructionPlane -> ConstructionMath.fitPlaneFromPoints(points, normal)
            SceneObjectKind.ConstructionLine -> ConstructionMath.fitLineFromPoints(points)
            SceneObjectKind.ConstructionPoint -> points.takeIf {
                it.isNotEmpty()
            }?.let { ConstructionData.Point(ConstructionMath.averagePoints(it)) }
            else -> null
        }
    }

    private fun selectedFaces(mesh: ConstructionMesh, indices: MutableSet<Int>?, needNormal: Boolean): Vec3? {
        var sum = Vec3.ZERO
        val triCount = minOf(mesh.triangles.byteSize / TRIANGLE_BYTES, mesh.triangleFaces.byteSize / INDEX_BYTES)
        for (tri in 0L until triCount) {
            if (!faceBits.selected(mesh.triangleFaces.getInt(tri * INDEX_BYTES))) continue
            val a = mesh.triangles.getInt(tri * TRIANGLE_BYTES)
            val b = mesh.triangles.getInt(tri * TRIANGLE_BYTES + INDEX_BYTES)
            val c = mesh.triangles.getInt(tri * TRIANGLE_BYTES + 2 * INDEX_BYTES)
            indices?.add(a)
            indices?.add(b)
            indices?.add(c)
            if (needNormal) {
                sum += mesh.areaNormal(a, b, c)
            }
        }
        return sum.takeIf { it.length() > NORMAL_EPSILON }?.normalized()
    }
}

private fun ConstructionMesh.areaNormal(a: Int, b: Int, c: Int): Vec3 {
    val pa = position(a)
    val pb = position(b)
    val pc = position(c)
    return if (pa != null && pb != null && pc != null) (pb - pa).cross(pc - pa) else Vec3.ZERO
}

private const val INDEX_BYTES = 4L
private const val EDGE_BYTES = 2L * INDEX_BYTES
private const val TRIANGLE_BYTES = 3L * INDEX_BYTES
private const val VERTEX_BYTES = 48L
private const val NORMAL_EPSILON = 1e-6f

private fun ConstructionMesh.position(index: Int): Vec3? {
    val offset = index.toLong() * VERTEX_BYTES
    if (offset < 0 || offset + VERTEX_BYTES > vertices.byteSize) return null
    return Vec3(vertices.getFloat(offset), vertices.getFloat(offset + Float.SIZE_BYTES), vertices.getFloat(offset + 2 * Float.SIZE_BYTES))
}

private fun BinaryBufferView.selected(index: Int): Boolean {
    val byte = (index ushr 3).toLong()
    return byte < byteSize && (getByte(byte).toInt() and (1 shl (index and (Byte.SIZE_BITS - 1)))) != 0
}
