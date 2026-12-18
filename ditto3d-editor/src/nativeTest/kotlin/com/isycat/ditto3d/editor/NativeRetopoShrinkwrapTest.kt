package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.RetopoRelaxParams
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val NATIVE_RETOPO_OFFSET = 0.01f
private const val NATIVE_RETOPO_WELD = 0.05f
private const val NATIVE_SPHERE_SUBDIV = 3
private const val NATIVE_RELAX_ITERS = 3
private const val NATIVE_QUAD_VERTS = 4
private const val NATIVE_STRIP_VERTS = 6
private const val NATIVE_BOUND_TOL = 0.08f

class NativeRetopoShrinkwrapTest {
    @Test
    fun surfaceSnappedQuadDrawExtrudeRelaxAndLiveShrinkwrapWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val high = actor.icosphere(radius = 1.0f, subdivisions = NATIVE_SPHERE_SUBDIV)
            val retopo = actor.retopo.createEmptyMesh()
            assertTrue(retopo > 0L)

            val snap = assertNotNull(actor.retopo.snapPoint(high, Vec3(0f, 0f, 1.5f), NATIVE_RETOPO_OFFSET))
            assertTrue(abs(snap.position.length() - (1.0f + NATIVE_RETOPO_OFFSET)) < NATIVE_BOUND_TOL)

            val corners = listOf(
                Vec3(-0.2f, 0.2f, 1.2f),
                Vec3(0.2f, -0.2f, 1.2f),
                Vec3(0.2f, 0.2f, 1.2f),
                Vec3(-0.2f, -0.2f, 1.2f),
            )
            assertEquals(1, actor.retopo.addQuad(retopo, high, corners, NATIVE_RETOPO_WELD, NATIVE_RETOPO_OFFSET))
            assertEquals(NATIVE_QUAD_VERTS, actor.objectInfo(retopo, "Retopo").vertexCount)

            assertEquals(2, actor.retopo.extrudeEdge(retopo, high, Vec3(0.55f, 0f, 1.1f), NATIVE_RETOPO_WELD, NATIVE_RETOPO_OFFSET))
            assertEquals(NATIVE_STRIP_VERTS, actor.objectInfo(retopo, "Retopo").vertexCount)

            val relaxed = actor.retopo.snapAndRelax(
                retopo,
                high,
                RetopoRelaxParams(NATIVE_RETOPO_OFFSET, 0.45f, NATIVE_RELAX_ITERS, selectedOnly = false),
            )
            assertEquals(NATIVE_STRIP_VERTS, relaxed)

            val lowCube = actor.cube(size = 3.0f)
            val mod = ObjectModifierItem(
                uid = 1L,
                kind = ObjectModifierKind.Shrinkwrap,
                shrinkwrapTargetId = high,
                shrinkwrapOffset = NATIVE_RETOPO_OFFSET,
                shrinkwrapMode = 0,
            )
            assertEquals(0, actor.setModifierSlot(lowCube, -1, mod.kind.code, enabled = true, params = mod.toKernelParams()))
            assertTrue(actor.objectInfo(lowCube, "LowCube").bounds.max.x < 1.15f)
            assertTrue(actor.setModifierEnabled(lowCube, 0, false))
            assertTrue(actor.objectInfo(lowCube, "LowCube").bounds.max.x > 1.4f)
        } finally {
            actor.close()
        }
    }
}
