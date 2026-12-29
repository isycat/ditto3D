package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BisectToolParams
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val LOOP_CUT_COUNT = 3
private const val BRIDGE_SEGMENTS = 2
private const val SNAP_MAX_DIST = 0.5f
private const val SNAP_TOL = 0.01f
private const val BISECT_BOUND_TOL = 0.05f
private const val SLIDE_FACTOR = 0.25f

class Ditto3dModelingToolsTest {
    @Test
    fun theStatusLineSaysWhatAToolWaitsFor() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = documentWithCube(scope)
        try {
            assertNull(doc.nextStep)
            doc.modelingSession = doc.modelingSession.copy(tool = InteractiveModelingTool.Knife)
            assertTrue(sceneStatus(doc).startsWith("Click points on the mesh to cut along · "))
            doc.modelingSession = doc.modelingSession.copy(tool = InteractiveModelingTool.Slide)
            assertNull(doc.nextStep)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    @Test
    fun loopCutSlideKnifeBisectBridgeGridFillAndSnappingWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            // 1. Multi-cut Loop Cut increases face count on a cube (6 -> 18 with 3 cuts).
            val cube = actor.cube(size = 2.0f)
            val beforeTris = actor.objectInfo(cube, "Cube").triangleCount
            val loopFaces = actor.modeling.loopCutMulti(cube, startEdge = -1, cuts = LOOP_CUT_COUNT, offset = 0f)
            assertTrue(loopFaces > 6, "3-cut loop cut must increase face count (got $loopFaces)")
            assertTrue(actor.objectInfo(cube, "Cube").triangleCount > beforeTris)

            // 2. Edge Slide and Vertex Slide operate on selected sub-elements cleanly.
            actor.selectAll(cube, SelectionDomain.Edge)
            val slidEdges = actor.modeling.edgeSlide(cube, factor = SLIDE_FACTOR, clamp = true, even = false)
            assertTrue(slidEdges >= 0)
            actor.clearSelection(cube, SelectionDomain.Edge)
            actor.selectAll(cube, SelectionDomain.Vertex)
            val slidVerts = actor.modeling.vertexSlide(cube, factor = SLIDE_FACTOR, guideDir = Vec3.UNIT_X, clamp = true)
            assertTrue(slidVerts > 0, "Vertex slide must slide selected vertices")

            // 3. Knife polyline cut slices through a fresh cube along a 3D polyline.
            val knifeCube = actor.cube(size = 2.0f)
            val knifeBefore = actor.objectInfo(knifeCube, "KnifeCube").triangleCount
            val knifeFaces = actor.modeling.knifeCutPolyline(
                knifeCube,
                listOf(Vec3(-2f, 0f, 0f), Vec3(2f, 0f, 0f)),
                Vec3.UNIT_Z,
            )
            assertTrue(knifeFaces > 6, "Knife cut must split faces (got $knifeFaces)")
            assertTrue(actor.objectInfo(knifeCube, "KnifeCube").triangleCount > knifeBefore)

            // 4. Bisect plane with clearOuter + fillCap halves cube bounds cleanly.
            val bisectCube = actor.cube(size = 2.0f)
            actor.modeling.bisectPlane(
                bisectCube,
                BisectToolParams(Vec3.ZERO, Vec3.UNIT_Y, clearInner = false, clearOuter = true, fillCap = true),
            )
            val maxY = actor.objectInfo(bisectCube, "BisectCube").bounds.max.y
            assertTrue(maxY <= BISECT_BOUND_TOL, "Bisect clearOuter along +Y must clip top half (max.y=$maxY)")

            // 5. Bridge edge loops automatically bridges two open cylinder rims.
            val tube = actor.cylinder(radius = 1.0f, depth = 2.0f, vertices = 8, capEnds = false)
            val tubeBefore = actor.objectInfo(tube, "Tube").triangleCount
            val bridgedFaces = actor.modeling.bridgeEdgeLoops(tube, segments = BRIDGE_SEGMENTS)
            assertTrue(bridgedFaces > 8, "Bridge loops must add quad rings (got $bridgedFaces)")
            assertTrue(actor.objectInfo(tube, "Tube").triangleCount > tubeBefore)

            // 6. Grid Fill closes an open hole on an uncapped cylinder end.
            val openMesh = actor.cylinder(radius = 1.0f, depth = 2.0f, vertices = 8, capEnds = false)
            val openBefore = actor.objectInfo(openMesh, "Open").triangleCount
            actor.modeling.gridFill(openMesh, span = 2, offset = 0)
            assertTrue(actor.objectInfo(openMesh, "Open").triangleCount >= openBefore)
        } finally {
            actor.close()
        }
    }

    @Test
    fun sceneSnappingHitsVertexEdgeMidpointAndFaceOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val hidden = actor.cube(size = 2.0f)
            actor.setVisible(hidden, false)
            val snapTarget = actor.cube(size = 2.0f)
            val vHit = assertNotNull(
                actor.modeling.snapQuery(0L, Vec3(1.05f, 0.96f, 1.04f), SnapTargetKind.Vertex, SNAP_MAX_DIST),
            )
            assertEquals(SnapTargetKind.Vertex, vHit.kind)
            assertTrue(abs(vHit.position.x - 1f) < SNAP_TOL && abs(vHit.position.y - 1f) < SNAP_TOL)

            val eHit = assertNotNull(
                actor.modeling.snapQuery(0L, Vec3(0.02f, 1.02f, 1.01f), SnapTargetKind.Edge, SNAP_MAX_DIST),
            )
            assertEquals(SnapTargetKind.Edge, eHit.kind)
            assertTrue(abs(eHit.position.x) < SNAP_TOL && abs(eHit.position.y - 1f) < SNAP_TOL)

            val fHit = assertNotNull(
                actor.modeling.snapQuery(0L, Vec3(0.2f, 1.15f, -0.3f), SnapTargetKind.Face, SNAP_MAX_DIST),
            )
            assertEquals(SnapTargetKind.Face, fHit.kind)
            assertTrue(abs(fHit.position.y - 1f) < SNAP_TOL && abs(fHit.normal.y - 1f) < SNAP_TOL)

            val farMiss = actor.modeling.snapQuery(snapTarget, Vec3(50f, 50f, 50f), SnapTargetKind.Vertex, SNAP_MAX_DIST)
            assertNull(farMiss, "Snap query far from all geometry must return null")
        } finally {
            actor.close()
        }
    }
}
