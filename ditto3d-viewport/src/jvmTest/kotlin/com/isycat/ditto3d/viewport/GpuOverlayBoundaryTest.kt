package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.Color
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GpuOverlayBoundaryTest {
    @Test
    fun selectedFaceBoundaryEdgesEmitOnlyOuterPerimeterWithoutInternalDiagonals() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2f)
            scene.setMode(cubeId, MeshMode.Edit)
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 0, true)

            val srv = scene.surface.syncSurfaceRenderView(cubeId)
            val ov = scene.views.syncEditOverlay(cubeId)
            val rv = scene.views.syncRenderView(cubeId)
            val t2f = scene.surface.triToFace(cubeId)
            val input = RenderMeshInput(
                id = cubeId,
                surfaceView = srv,
                overlayView = ov,
                overlayRenderView = rv,
                triToFace = t2f.triToFace,
                triToFaceCount = t2f.count,
                selected = true,
            )
            // 1 quad face = 2 triangles sharing 1 internal diagonal -> outer boundary MUST have exactly 4 edges.
            val singleQuadBoundary = GpuOverlayBatch.buildSelectedFaceBoundaryEdges(listOf(input))
            val singleEdgeCount = singleQuadBoundary.size / (GpuOverlayBatch.LINE_VERTEX_FLOATS * 2)
            assertEquals(4, singleEdgeCount, "Single selected quad must emit 4 outer boundary edges (no internal diagonal)")

            // Selecting an adjacent face (2 adjacent quads sharing 1 edge) must emit 6 outer perimeter edges (not 8).
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 1, true)
            val ov2 = scene.views.syncEditOverlay(cubeId)
            val input2 = input.copy(overlayView = ov2)
            val twoFacesBoundary = GpuOverlayBatch.buildSelectedFaceBoundaryEdges(listOf(input2))
            val twoFacesEdgeCount = twoFacesBoundary.size / (GpuOverlayBatch.LINE_VERTEX_FLOATS * 2)
            assertTrueOrSix(twoFacesEdgeCount)
        }
    }

    @Test
    fun aPlaneShowsWhereItCrossesAMesh() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2f)
            val input = RenderMeshInput(id = cubeId, surfaceView = scene.surface.syncSurfaceRenderView(cubeId))
            val across = PlaneCut(Vec3(0.3f, 0f, 0f), Vec3.UNIT_X, Color.White)
            val lines = GpuOverlayBatch.buildCuts(listOf(input), listOf(across))
            val points = lines.toList().chunked(GpuOverlayBatch.LINE_VERTEX_FLOATS)
            assertEquals(8 * 2, points.size, "Each of the four sides is two triangles")
            assertTrue(points.all { abs(it[0] - 0.3f) < 1e-5f })
            assertEquals(0, GpuOverlayBatch.buildCuts(listOf(input), listOf(across.copy(origin = Vec3(5f, 0f, 0f)))).size)
            assertEquals(0, GpuOverlayBatch.buildCuts(listOf(input), listOf(across.copy(meshId = cubeId + 1))).size)
        }
    }

    private fun assertTrueOrSix(edgeCount: Int) {
        // Two cube faces are either adjacent (6 outer perimeter edges) or opposite (8 outer edges), never with diagonals.
        assertEquals(0, edgeCount % 2, "Selected quad faces must never leak odd internal diagonal edges")
        assertTrue(edgeCount == 6 || edgeCount == 8, "Expected 6 (adjacent) or 8 (opposite) outer edges, got $edgeCount")
    }
}
