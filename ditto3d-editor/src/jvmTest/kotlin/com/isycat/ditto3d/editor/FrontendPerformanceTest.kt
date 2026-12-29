package com.isycat.ditto3d.editor

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.Ditto3dViewport
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.ViewportInteractions
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FrontendPerformanceTest {
    @Test
    fun cameraOrbitAndBrushHoverTriggerZeroViewportRecompositions() {
        var camState by mutableStateOf(OrbitCamera())
        val bridge = DirectViewportBridge()
        val compositions = AtomicInteger(0)
        val interactions = ViewportInteractions(
            onViewportResize = { _, _ -> },
            onOrbit = { _, _ -> },
            onPan = { _, _ -> },
            onZoom = {},
            onTurn = { _, _ -> },
        )
        val scene = ImageComposeScene(width = TEST_VIEWPORT_W, height = TEST_VIEWPORT_H, density = Density(1f)) {
            Ditto3dTheme {
                SideEffect { compositions.incrementAndGet() }
                Ditto3dViewport(
                    frameBitmap = null,
                    cameraProvider = { camState },
                    interactions = interactions,
                    directViewport = bridge,
                )
            }
        }
        try {
            scene.render(0L)
            val baseline = compositions.get()
            assertEquals(1, baseline, "Expected single initial composition")

            val initialSceneVersion = bridge.currentSceneVersion
            repeat(ORBIT_FRAMES) { step ->
                camState = camState.orbit(ORBIT_STEP_RAD, 0f)
                scene.render((step + 1L) * FRAME_NS)
            }
            assertEquals(
                baseline,
                compositions.get(),
                "Orbiting camera across $ORBIT_FRAMES frames must trigger 0 viewport recompositions",
            )

            repeat(HOVER_FRAMES) { step ->
                val x = (step - HOVER_HALF) * HOVER_STEP
                bridge.updateBrushCursor(SculptCursorState(Vec3(x, 0f, 1f), Vec3.UNIT_Z, BRUSH_RADIUS, stroking = false))
                scene.render((ORBIT_FRAMES + step + 1L) * FRAME_NS)
            }
            assertEquals(
                baseline,
                compositions.get(),
                "Moving brush cursor across $HOVER_FRAMES hover frames must trigger 0 viewport recompositions",
            )
            assertEquals(
                initialSceneVersion,
                bridge.currentSceneVersion,
                "Hovering the brush cursor must not invalidate the 3D scene version",
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun consecutiveSculptDabsStayLocalizedForPartialVboUpload() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(CUBE_SIZE)
            scene.edit.subdivideCatmullClark(id, levels = SUBDIV_LEVELS)
            scene.setMode(id, MeshMode.Sculpt)
            val initial = scene.surface.syncSurfaceRenderView(id)
            assertTrue(initial.vertexCount >= MIN_SUBDIV_VERTS)
            // Initial rebuild requires a full VBO upload (null signals full upload).
            initial.consumeDirtyRanges?.invoke()

            val params = BrushDabParams(
                kind = BrushKind.Draw,
                radius = SCULPT_RADIUS,
                strength = SCULPT_STRENGTH,
                falloff = FalloffCurve.Smooth,
                invert = false,
                symmetryMask = 0,
            )
            scene.sculpt.beginStroke(id, BrushKind.Draw, 0f, 0f, 1f)
            var totalDirtyVerts = 0L
            val t0 = System.nanoTime()
            repeat(SCULPT_DABS) { step ->
                val angle = step * DAB_ANGLE_STEP
                val px = sin(angle)
                val pz = cos(angle)
                scene.sculpt.strokeTo(id, DabPoint(px, 0f, pz, px, 0f, pz), params, spacingRatio = SPACING_RATIO)
                val synced = scene.surface.syncSurfaceRenderView(id)
                val ranges = synced.consumeDirtyRanges?.invoke()
                assertNotNull(ranges, "Dab $step fell back to full VBO upload instead of localized dirty ranges")
                var dabDirty = 0
                var i = 0
                while (i + 1 < ranges.size) {
                    dabDirty += ranges[i + 1]
                    i += 2
                }
                assertTrue(dabDirty > 0, "Dab $step should report touched vertices")
                assertTrue(
                    dabDirty < synced.vertexCount / MAX_DIRTY_DIVISOR,
                    "Dab $step dirty vertices ($dabDirty) must stay localized below ${synced.vertexCount / MAX_DIRTY_DIVISOR}",
                )
                totalDirtyVerts += dabDirty
            }
            val elapsedMs = (System.nanoTime() - t0) / NANOS_PER_MS
            scene.sculpt.endStroke(id)
            println(
                "SCULPT_PARTIAL_VBO: verts=${initial.vertexCount}, dabs=$SCULPT_DABS, " +
                    "avgDirtyVerts=${totalDirtyVerts / SCULPT_DABS}, totalMs=${"%.2f".format(elapsedMs)} " +
                    "(${"%.3f".format(elapsedMs / SCULPT_DABS)} ms/dab)",
            )
        }
    }

    @Test
    fun warmBvhInlineHoverRaycastRunsSubMillisecondWithoutBlocking() = runBlocking {
        JvmSceneActor().use { actor ->
            val id = actor.runOnKernel { scene ->
                val meshId = scene.primitives.createCube(CUBE_SIZE)
                scene.edit.subdivideCatmullClark(meshId, levels = SUBDIV_LEVELS)
                scene.surface.syncSurfaceRenderView(meshId)
                // Warm the SIMD BVH8 on the kernel thread once.
                scene.views.raycastMesh(meshId, RayQuery(0f, 0f, RAY_ORIGIN_Z, 0f, 0f, -1f))
                meshId
            }
            var hits = 0
            val t0 = System.nanoTime()
            repeat(HOVER_RAY_ITERS) { step ->
                val ox = ((step % RAY_GRID_W) - RAY_GRID_HALF) * RAY_STEP
                val ran = actor.tryRunInline { scene ->
                    if (scene.views.raycastMesh(id, RayQuery(ox, 0f, RAY_ORIGIN_Z, 0f, 0f, -1f)) != null) {
                        hits++
                    }
                }
                assertTrue(ran, "tryRunInline should succeed immediately when kernel thread is idle")
            }
            val elapsedUs = (System.nanoTime() - t0) / NANOS_PER_US
            val avgUs = elapsedUs / HOVER_RAY_ITERS.toDouble()
            println("INLINE_BVH_HOVER: iters=$HOVER_RAY_ITERS, hits=$hits, avgUs=${"%.2f".format(avgUs)}")
            assertTrue(hits > HOVER_RAY_ITERS / 2, "Expected majority of center-band rays to hit sphere, got $hits")
            assertTrue(avgUs < MAX_HOVER_RAY_US, "Expected warm BVH8 hover raycast < $MAX_HOVER_RAY_US us, got $avgUs us")
        }
    }

    private companion object {
        const val TEST_VIEWPORT_W = 640
        const val TEST_VIEWPORT_H = 400
        const val ORBIT_FRAMES = 60
        const val HOVER_FRAMES = 60
        const val HOVER_HALF = 30
        const val HOVER_STEP = 0.01f
        const val ORBIT_STEP_RAD = 0.02f
        const val BRUSH_RADIUS = 0.25f
        const val FRAME_NS = 16_000_000L
        const val CUBE_SIZE = 2.0f
        const val SUBDIV_LEVELS = 6
        const val MIN_SUBDIV_VERTS = 24_000
        const val SCULPT_RADIUS = 0.22f
        const val SCULPT_STRENGTH = 0.35f
        const val SCULPT_DABS = 20
        const val DAB_ANGLE_STEP = 0.06f
        const val SPACING_RATIO = 0.15f
        const val MAX_DIRTY_DIVISOR = 4
        const val RAY_ORIGIN_Z = 5.0f
        const val HOVER_RAY_ITERS = 200
        const val RAY_GRID_W = 20
        const val RAY_GRID_HALF = 10
        const val RAY_STEP = 0.05f
        const val MAX_HOVER_RAY_US = 500.0
        const val NANOS_PER_MS = 1_000_000.0
        const val NANOS_PER_US = 1_000.0
    }
}
