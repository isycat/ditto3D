package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BisectToolParams
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val NATIVE_LOOP_CUTS = 3

/** Four lines around the cube for each cut, of six numbers each. */
private const val LOOPS_FLOATS = NATIVE_LOOP_CUTS * 4 * 6
private const val NATIVE_BRIDGE_SEGS = 2
private const val NATIVE_SNAP_DIST = 0.5f
private const val NATIVE_SNAP_TOL = 0.01f
private const val NATIVE_BISECT_TOL = 0.05f
private const val NATIVE_SLIDE_FACTOR = 0.25f

class NativeModelingToolsTest {
    @Test
    fun loopCutSlideKnifeBisectBridgeAndSnappingWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val cube = actor.cube(size = 2.0f)
            assertEquals(0, actor.modeling.loopCutLines(cube, startEdge = -1, cuts = 1, offset = 0f).new.size)
            assertEquals(LOOPS_FLOATS, actor.modeling.loopCutLines(cube, startEdge = 0, cuts = NATIVE_LOOP_CUTS, offset = 0f).new.size)
            val loopFaces = actor.modeling.loopCutMulti(cube, startEdge = -1, cuts = NATIVE_LOOP_CUTS, offset = 0f)
            assertTrue(loopFaces > 6)

            actor.selectAll(cube, SelectionDomain.Vertex)
            val slid = actor.modeling.vertexSlideLines(cube, factor = NATIVE_SLIDE_FACTOR, guideDir = Vec3.UNIT_X, clamp = true)
            assertTrue(slid.new.isNotEmpty() && slid.new.size == slid.old.size && !slid.new.contentEquals(slid.old))
            assertTrue(actor.modeling.vertexSlide(cube, factor = NATIVE_SLIDE_FACTOR, guideDir = Vec3.UNIT_X, clamp = true) > 0)

            val knifeCube = actor.cube(size = 2.0f)
            val knifeFaces = actor.modeling.knifeCutPolyline(
                knifeCube,
                listOf(Vec3(-2f, 0f, 0f), Vec3(2f, 0f, 0f)),
                Vec3.UNIT_Z,
            )
            assertTrue(knifeFaces > 6)

            val bisectCube = actor.cube(size = 2.0f)
            actor.modeling.bisectPlane(
                bisectCube,
                BisectToolParams(Vec3.ZERO, Vec3.UNIT_Y, clearInner = false, clearOuter = true, fillCap = true),
            )
            assertTrue(actor.objectInfo(bisectCube, "BisectCube").bounds.max.y <= NATIVE_BISECT_TOL)

            val tube = actor.cylinder(radius = 1.0f, depth = 2.0f, vertices = 8, capEnds = false)
            assertTrue(actor.modeling.bridgeEdgeLoops(tube, segments = NATIVE_BRIDGE_SEGS) > 8)

            listOf(cube, knifeCube, bisectCube, tube).forEach { actor.setVisible(it, false) }
            val snapTarget = actor.cube(size = 2.0f)
            val vHit = assertNotNull(
                actor.modeling.snapQuery(0L, Vec3(1.05f, 0.96f, 1.04f), SnapTargetKind.Vertex, NATIVE_SNAP_DIST),
            )
            assertEquals(SnapTargetKind.Vertex, vHit.kind)
            assertTrue(abs(vHit.position.x - 1f) < NATIVE_SNAP_TOL)

            val fHit = assertNotNull(
                actor.modeling.snapQuery(0L, Vec3(0.2f, 1.15f, -0.3f), SnapTargetKind.Face, NATIVE_SNAP_DIST),
            )
            assertEquals(SnapTargetKind.Face, fHit.kind)
            assertTrue(abs(fHit.normal.y - 1f) < NATIVE_SNAP_TOL)

            assertNull(actor.modeling.snapQuery(snapTarget, Vec3(50f, 50f, 50f), SnapTargetKind.Vertex, NATIVE_SNAP_DIST))
        } finally {
            actor.close()
        }
    }
}
