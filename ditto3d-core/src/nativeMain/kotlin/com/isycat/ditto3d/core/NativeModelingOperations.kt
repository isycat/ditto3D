@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.dm_edit_bisect_plane
import com.isycat.ditto3d.kernel.cinterop.dm_edit_bridge_selected_loops
import com.isycat.ditto3d.kernel.cinterop.dm_edit_edge_slide
import com.isycat.ditto3d.kernel.cinterop.dm_edit_grid_fill
import com.isycat.ditto3d.kernel.cinterop.dm_edit_knife_cut_polyline
import com.isycat.ditto3d.kernel.cinterop.dm_edit_loop_cut_multi
import com.isycat.ditto3d.kernel.cinterop.dm_edit_vertex_slide
import com.isycat.ditto3d.kernel.cinterop.dm_preview_edge_slide
import com.isycat.ditto3d.kernel.cinterop.dm_preview_loop_cut
import com.isycat.ditto3d.kernel.cinterop.dm_preview_vertex_slide
import com.isycat.ditto3d.kernel.cinterop.dm_snap_query
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned

private const val NATIVE_MOD_VEC3 = 3
private const val NATIVE_MOD_LINE = 6
private const val NATIVE_MOD_SNAP_OUT = 6
private const val NATIVE_MOD_SNAP_NX = 3
private const val NATIVE_MOD_SNAP_NY = 4
private const val NATIVE_MOD_SNAP_NZ = 5

internal class NativeModelingOperations(private val actor: NativeSceneActor) : SceneModelingOperations {
    override suspend fun loopCutMulti(meshId: Long, startEdge: Int, cuts: Int, offset: Float): Int = actor.runOnKernel { sc ->
        dm_edit_loop_cut_multi(sc, meshId.toULong(), startEdge.toUInt(), cuts.toUInt(), offset).useContents {
            face_count.toInt()
        }
    }

    override suspend fun edgeSlide(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): Int = actor.runOnKernel { sc ->
        dm_edit_edge_slide(sc, meshId.toULong(), factor, if (clamp) 1u else 0u, if (even) 1u else 0u).toInt()
    }

    override suspend fun vertexSlide(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): Int = actor.runOnKernel { sc ->
        dm_edit_vertex_slide(
            sc,
            meshId.toULong(),
            factor,
            guideDir.x,
            guideDir.y,
            guideDir.z,
            if (clamp) 1u else 0u,
        ).toInt()
    }

    override suspend fun loopCutLines(meshId: Long, startEdge: Int, cuts: Int, offset: Float): ToolLines = actor.runOnKernel { sc ->
        ToolLines(
            lines(NATIVE_MOD_LINE) { out, max ->
                dm_preview_loop_cut(sc, meshId.toULong(), startEdge.toUInt(), cuts.toUInt(), offset, out, max)
            },
        )
    }

    override suspend fun edgeSlideLines(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): ToolLines = actor.runOnKernel { sc ->
        ToolLines.slid(
            lines(NATIVE_MOD_LINE * 2) { out, max ->
                dm_preview_edge_slide(sc, meshId.toULong(), factor, if (clamp) 1u else 0u, if (even) 1u else 0u, out, max)
            },
        )
    }

    override suspend fun vertexSlideLines(meshId: Long, factor: Float, guideDir: Vec3, clamp: Boolean): ToolLines = actor.runOnKernel {
        ToolLines.slid(
            lines(NATIVE_MOD_LINE * 2) { out, max ->
                val clamped = if (clamp) 1u else 0u
                dm_preview_vertex_slide(it, meshId.toULong(), factor, guideDir.x, guideDir.y, guideDir.z, clamped, out, max)
            },
        )
    }

    /** Asks [read] how many lines there are, and then for the lines. */
    private fun lines(floatsPerLine: Int, read: (CPointer<FloatVar>?, UInt) -> UInt): FloatArray {
        val count = read(null, 0u)
        val out = FloatArray(count.toInt() * floatsPerLine)
        if (out.isNotEmpty()) out.usePinned { read(it.addressOf(0), count) }
        return out
    }

    override suspend fun knifeCutPolyline(meshId: Long, points: List<Vec3>, viewDir: Vec3): Int {
        if (points.size < 2) return 0
        val flat = FloatArray(points.size * NATIVE_MOD_VEC3)
        points.forEachIndexed { idx, p ->
            flat[idx * NATIVE_MOD_VEC3] = p.x
            flat[idx * NATIVE_MOD_VEC3 + 1] = p.y
            flat[idx * NATIVE_MOD_VEC3 + 2] = p.z
        }
        return actor.runOnKernel { sc ->
            flat.usePinned { pin ->
                dm_edit_knife_cut_polyline(
                    sc,
                    meshId.toULong(),
                    pin.addressOf(0),
                    points.size.toUInt(),
                    viewDir.x,
                    viewDir.y,
                    viewDir.z,
                ).useContents { face_count.toInt() }
            }
        }
    }

    override suspend fun bisectPlane(meshId: Long, params: BisectToolParams): Int = actor.runOnKernel { sc ->
        dm_edit_bisect_plane(
            sc,
            meshId.toULong(),
            params.origin.x,
            params.origin.y,
            params.origin.z,
            params.normal.x,
            params.normal.y,
            params.normal.z,
            if (params.clearInner) 1u else 0u,
            if (params.clearOuter) 1u else 0u,
            if (params.fillCap) 1u else 0u,
        ).useContents { face_count.toInt() }
    }

    override suspend fun bridgeEdgeLoops(meshId: Long, segments: Int): Int = actor.runOnKernel { sc ->
        dm_edit_bridge_selected_loops(sc, meshId.toULong(), segments.toUInt()).useContents { face_count.toInt() }
    }

    override suspend fun gridFill(meshId: Long, span: Int, offset: Int): Int = actor.runOnKernel { sc ->
        dm_edit_grid_fill(sc, meshId.toULong(), span.toUInt(), offset).useContents { face_count.toInt() }
    }

    override suspend fun snapQuery(ignoreMeshId: Long, point: Vec3, target: SnapTargetKind, maxDist: Float): SnapQueryHit? {
        if (target.mask == 0) return null
        return actor.runOnKernel { sc ->
            val out = FloatArray(NATIVE_MOD_SNAP_OUT)
            val kind = out.usePinned { pin ->
                dm_snap_query(
                    sc,
                    ignoreMeshId.toULong(),
                    point.x,
                    point.y,
                    point.z,
                    target.mask.toUInt(),
                    maxDist,
                    pin.addressOf(0),
                ).toInt()
            }
            if (kind > 0) {
                SnapQueryHit(
                    position = Vec3(out[0], out[1], out[2]),
                    normal = Vec3(out[NATIVE_MOD_SNAP_NX], out[NATIVE_MOD_SNAP_NY], out[NATIVE_MOD_SNAP_NZ]),
                    kind = SnapTargetKind.fromMask(kind),
                )
            } else {
                null
            }
        }
    }
}
