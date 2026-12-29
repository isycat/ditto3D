@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import cnames.structs.DmMaterialStack
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.cinterop.dm_edit_subdivide_catmull_clark
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_fill_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_add_paint_layer
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_begin_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_create_udim
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_end_paint_stroke
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_pack_dirty_pbr_tiles_argb_flipped
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_material_ribbon
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_front_face
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_brush_hardness
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_seam_blend
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_sync_uv_gutter
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_cube
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_raycast
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_uv_smart_project
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NativePaintSparsePerformanceTest {
    @Test
    fun sparsePaintRibbonStaysBoundedAt2kAnd4kAndSkipsFlatNormalPack() {
        val scene = assertNotNull(dm_scene_create())
        val bridge = NativeViewportBridge()
        try {
            val meshId = dm_mesh_create_cube(scene, CUBE_SIZE)
            dm_edit_subdivide_catmull_clark(scene, meshId, SUBDIV_LEVELS)
            dm_uv_smart_project(scene, meshId, SMART_ANGLE_RAD, SMART_MARGIN)

            verifyResolution(scene, bridge, meshId, RES_2K, MAX_AVG_DIRTY_PX_2K)
            verifyResolution(scene, bridge, meshId, RES_4K, MAX_AVG_DIRTY_PX_4K)
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private fun verifyResolution(
        scene: CPointer<cnames.structs.DmScene>,
        bridge: NativeViewportBridge,
        meshId: ULong,
        res: Int,
        maxAvgDirtyPx: Long,
    ) {
        val stack = assertNotNull(dm_mat_stack_create_udim(res.toUInt(), res.toUInt(), 1u, 1u))
        try {
            dm_mat_stack_set_seam_blend(stack, 0u)
            dm_mat_stack_add_fill_layer(stack, FILL_R, FILL_G, FILL_B, 1f, 0f, FILL_ROUGH, FLAT_HEIGHT)
            val paintLayer = dm_mat_stack_add_paint_layer(stack)
            dm_mat_stack_sync_uv_gutter(stack, scene, meshId)
            dm_mat_stack_evaluate_dirty(stack)

            val pxCount = res * res
            val pbr = PbrTextureSet(
                baseColor = Texture2D(res, res, IntArray(pxCount)),
                aorm = Texture2D(res, res, IntArray(pxCount)),
                emissive = Texture2D(res, res, IntArray(pxCount)),
                normal = Texture2D(res, res, IntArray(pxCount)),
            )
            val rects = IntArray(MAX_RECTS * RECT_STRIDE)
            packInto(stack, pbr, rects, full = true)
            val req = NativeViewportRenderRequest(
                width = VIEWPORT_W,
                height = VIEWPORT_H,
                camera = OrbitCamera(),
                meshes = listOf(NativeMeshDrawRequest(meshId.toLong(), selected = true, materialTextures = listOf(pbr))),
            )
            assertNotNull(bridge.render(scene, req))

            dm_mat_stack_begin_paint_stroke(stack, paintLayer)
            dm_mat_stack_set_brush_hardness(stack, 0f)
            dm_mat_stack_set_brush_front_face(stack, 1, 0f, 0f, -1f)

            var totalExactPx = 0L
            var normalDirtiedSteps = 0
            var lastX = 0f
            var lastY = 0f
            var lastZ = 1f
            val pts = FloatArray(RIBBON_SUBSTEPS * VEC3_STRIDE)

            for (s in 0 until STROKE_STEPS) {
                val nx = DRAG_START_X + (s.toFloat() / STROKE_STEPS) * DRAG_SPAN_X
                val ny = DRAG_START_Y + (s.toFloat() / STROKE_STEPS) * DRAG_SPAN_Y
                val ray = req.camera.screenRay(nx, ny, VIEWPORT_W.toFloat() / VIEWPORT_H.toFloat())
                val hit = dm_mesh_raycast(
                    scene,
                    meshId,
                    ray.origin.x,
                    ray.origin.y,
                    ray.origin.z,
                    ray.direction.x,
                    ray.direction.y,
                    ray.direction.z,
                    RAY_MAX_DIST,
                )
                var hx = lastX
                var hy = lastY
                var hz = lastZ
                hit.useContents {
                    if (this.hit != 0u) {
                        hx = pos_x
                        hy = pos_y
                        hz = pos_z
                    }
                }
                if (s == 0) {
                    lastX = hx
                    lastY = hy
                    lastZ = hz
                }
                for (k in 1..RIBBON_SUBSTEPS) {
                    val t = k.toFloat() / RIBBON_SUBSTEPS.toFloat()
                    val o = (k - 1) * VEC3_STRIDE
                    pts[o] = lastX + (hx - lastX) * t
                    pts[o + 1] = lastY + (hy - lastY) * t
                    pts[o + 2] = lastZ + (hz - lastZ) * t
                }
                lastX = hx
                lastY = hy
                lastZ = hz

                pts.usePinned { pPin ->
                    dm_mat_stack_paint_3d_material_ribbon(
                        stack,
                        scene,
                        meshId,
                        paintLayer,
                        pPin.addressOf(0),
                        RIBBON_SUBSTEPS.toUInt(),
                        DEFAULT_PAINT_CH_MASK,
                        BRUSH_R,
                        BRUSH_G,
                        BRUSH_B,
                        1f,
                        0f,
                        BRUSH_ROUGH,
                        FLAT_HEIGHT,
                        BRUSH_RADIUS,
                        BRUSH_STRENGTH,
                        0u,
                        0u,
                        0f,
                        0f,
                        0f,
                        1u,
                        1u,
                        0u,
                        1f,
                        0u,
                        0u,
                        null,
                        null,
                        null,
                    )
                }

                val (exactPx, chMask) = packInto(stack, pbr, rects, full = false)
                totalExactPx += exactPx
                if ((chMask and PACK_CH_NORMAL) != 0) normalDirtiedSteps++
                assertNotNull(bridge.render(scene, req))
            }
            dm_mat_stack_end_paint_stroke(stack)

            val avgDirtyPx = totalExactPx / STROKE_STEPS
            assertTrue(
                avgDirtyPx in 1..maxAvgDirtyPx,
                "Expected sparse dirty pixels at ${res}px to stay <= $maxAvgDirtyPx, got $avgDirtyPx",
            )
            assertEquals(
                0,
                normalDirtiedSteps,
                "Flat-height paint stroke matching fill height must skip normal packing at ${res}px",
            )
        } finally {
            dm_mat_stack_destroy(stack)
        }
    }

    private fun packInto(stack: CPointer<DmMaterialStack>, pbr: PbrTextureSet, rects: IntArray, full: Boolean): Pair<Long, Int> {
        val base = requireNotNull(pbr.baseColor)
        val aorm = requireNotNull(pbr.aorm)
        val nrm = requireNotNull(pbr.normal)
        val em = requireNotNull(pbr.emissive)
        val count = base.width * base.height
        var chMask = 0
        val rc = memScoped {
            val outCh = alloc<IntVar>()
            val n = base.pixels.usePinned { bp ->
                aorm.pixels.usePinned { ap ->
                    nrm.pixels.usePinned { np ->
                        em.pixels.usePinned { ep ->
                            rects.usePinned { rp ->
                                dm_mat_stack_pack_dirty_pbr_tiles_argb_flipped(
                                    stack,
                                    bp.addressOf(0),
                                    ap.addressOf(0),
                                    np.addressOf(0),
                                    ep.addressOf(0),
                                    count.toUInt(),
                                    if (full) 1 else 0,
                                    rp.addressOf(0),
                                    MAX_RECTS.toUInt(),
                                    outCh.ptr,
                                )
                            }
                        }
                    }
                }
            }
            chMask = outCh.value
            n
        }
        var exactPx = 0L
        for (i in 0 until rc) {
            val rw = rects[i * RECT_STRIDE + 2]
            val rh = rects[i * RECT_STRIDE + RECT_H_IDX]
            exactPx += rw.toLong() * rh.toLong()
        }
        if (rc > 0) {
            val ch = if (full) -1 else chMask
            if ((ch and PACK_CH_BASE) != 0) if (full) base.bumpRevision() else base.markDirtyRects(rects, rc)
            if ((ch and PACK_CH_AORM) != 0) if (full) aorm.bumpRevision() else aorm.markDirtyRects(rects, rc)
            if ((ch and PACK_CH_NORMAL) != 0) if (full) nrm.bumpRevision() else nrm.markDirtyRects(rects, rc)
            if ((ch and PACK_CH_EMISSIVE) != 0) if (full) em.bumpRevision() else em.markDirtyRects(rects, rc)
        }
        return exactPx to chMask
    }

    private companion object {
        const val CUBE_SIZE = 2f
        const val SUBDIV_LEVELS = 4u
        const val SMART_ANGLE_RAD = 0.95f
        const val SMART_MARGIN = 0.02f
        const val RES_2K = 2048
        const val RES_4K = 4096
        const val MAX_AVG_DIRTY_PX_2K = 200_000L
        const val MAX_AVG_DIRTY_PX_4K = 500_000L
        const val FILL_R = 0.46f
        const val FILL_G = 0.48f
        const val FILL_B = 0.51f
        const val FILL_ROUGH = 0.48f

        // The kernel stores height in 0..1 with 0.5 as flat; the paint controller maps the panel's 0 to it.
        const val FLAT_HEIGHT = 0.5f
        const val MAX_RECTS = 64
        const val RECT_STRIDE = 4
        const val RECT_H_IDX = 3
        const val VIEWPORT_W = 1600
        const val VIEWPORT_H = 900
        const val STROKE_STEPS = 12
        const val RIBBON_SUBSTEPS = 16
        const val VEC3_STRIDE = 3
        const val DRAG_START_X = 0.28f
        const val DRAG_SPAN_X = 0.44f
        const val DRAG_START_Y = 0.35f
        const val DRAG_SPAN_Y = 0.30f
        const val RAY_MAX_DIST = 100f
        const val DEFAULT_PAINT_CH_MASK = 15u
        const val BRUSH_R = 0.74f
        const val BRUSH_G = 0.69f
        const val BRUSH_B = 0.94f
        const val BRUSH_ROUGH = 0.42f
        const val BRUSH_RADIUS = 0.30f
        const val BRUSH_STRENGTH = 0.85f
        const val PACK_CH_BASE = 1
        const val PACK_CH_AORM = 2
        const val PACK_CH_NORMAL = 4
        const val PACK_CH_EMISSIVE = 8
    }
}
