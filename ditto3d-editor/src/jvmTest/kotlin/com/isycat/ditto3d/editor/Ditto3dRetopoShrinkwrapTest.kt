package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.RetopoRelaxParams
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val RETOPO_OFFSET = 0.01f
private const val RETOPO_WELD = 0.05f
private const val SPHERE_SUBDIV = 3
private const val RELAX_ITERS = 3
private const val EXPECTED_QUAD_VERTS = 4
private const val EXPECTED_STRIP_VERTS = 6
private const val EXPECTED_STRIP_TRIS = 4
private const val BOUND_TOL = 0.08f

class Ditto3dRetopoShrinkwrapTest {
    @Test
    fun surfaceSnappedQuadDrawExtrudeRelaxAndLiveShrinkwrapWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val high = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            val retopo = actor.retopo.createEmptyMesh()
            assertTrue(retopo > 0L, "createEmptyMesh must return a valid mesh id")

            val snap = assertNotNull(actor.retopo.snapPoint(high, Vec3(0f, 0f, 1.5f), RETOPO_OFFSET))
            assertTrue(abs(snap.position.length() - (1.0f + RETOPO_OFFSET)) < BOUND_TOL, "Snap point must sit on sphere + offset")

            val corners = listOf(
                Vec3(-0.2f, 0.2f, 1.2f),
                Vec3(0.2f, -0.2f, 1.2f),
                Vec3(0.2f, 0.2f, 1.2f),
                Vec3(-0.2f, -0.2f, 1.2f),
            )
            assertEquals(1, actor.retopo.addQuad(retopo, high, corners, RETOPO_WELD, RETOPO_OFFSET))
            val info1 = actor.objectInfo(retopo, "Retopo")
            assertEquals(EXPECTED_QUAD_VERTS, info1.vertexCount)
            assertEquals(2, info1.triangleCount)

            assertEquals(2, actor.retopo.extrudeEdge(retopo, high, Vec3(0.55f, 0f, 1.1f), RETOPO_WELD, RETOPO_OFFSET))
            val info2 = actor.objectInfo(retopo, "Retopo")
            assertEquals(EXPECTED_STRIP_VERTS, info2.vertexCount)
            assertEquals(EXPECTED_STRIP_TRIS, info2.triangleCount)

            val relaxed = actor.retopo.snapAndRelax(
                retopo,
                high,
                RetopoRelaxParams(RETOPO_OFFSET, 0.45f, RELAX_ITERS, selectedOnly = false),
            )
            assertEquals(EXPECTED_STRIP_VERTS, relaxed)

            // Live non-destructive Shrinkwrap modifier wraps a 3.0 cube tightly onto the radius-1.0 sphere!
            val lowCube = actor.cube(size = 3.0f)
            val beforeMax = actor.objectInfo(lowCube, "LowCube").bounds.max.x
            assertTrue(beforeMax > 1.4f)

            val mod = ObjectModifierItem(
                uid = 1L,
                kind = ObjectModifierKind.Shrinkwrap,
                shrinkwrapTargetId = high,
                shrinkwrapOffset = RETOPO_OFFSET,
                shrinkwrapMode = 0,
            )
            assertEquals(0, actor.setModifierSlot(lowCube, -1, mod.kind.code, enabled = true, params = mod.toKernelParams()))
            val wrappedMax = actor.objectInfo(lowCube, "LowCube").bounds.max.x
            assertTrue(wrappedMax < 1.15f, "Live Shrinkwrap must hug radius-1 sphere (max.x=$wrappedMax)")

            // Disabling live Shrinkwrap immediately restores the un-wrapped 3.0 cube!
            assertTrue(actor.setModifierEnabled(lowCube, 0, false))
            assertTrue(actor.objectInfo(lowCube, "LowCube").bounds.max.x > 1.4f)
        } finally {
            actor.close()
        }
    }
}
