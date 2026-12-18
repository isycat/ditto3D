package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val NATIVE_CAD_BODY = 77L

private val NATIVE_CAD_POS = floatArrayOf(
    -1f, 0f, -1f, 1f, 0f, -1f, 1f, 2f, -1f, -1f, 2f, -1f,
    -1f, 0f, 1f, 1f, 0f, 1f, 1f, 2f, 1f, -1f, 2f, 1f,
)
private val NATIVE_CAD_IDX = intArrayOf(
    0, 2, 1, 0, 3, 2,
    4, 5, 6, 4, 6, 7,
    0, 1, 5, 0, 5, 4,
    3, 7, 6, 3, 6, 2,
    0, 4, 7, 0, 7, 3,
    1, 2, 6, 1, 6, 5,
)
private val NATIVE_CAD_FACES = intArrayOf(1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6)

class NativeProductionToolsTest {
    @Test
    fun auditRepairCadBridgeAndWeightOpsWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val openCyl = actor.cylinder(radius = 1.0f, depth = 2.0f, vertices = 8, capEnds = false)
            val before = assertNotNull(actor.production.auditMesh(openCyl))
            assertFalse(before.isWatertight)
            assertTrue(actor.production.repairManifold(openCyl, 0.002f))
            val after = assertNotNull(actor.production.auditMesh(openCyl))
            assertTrue(after.isWatertight && after.boundaryEdges == 0)

            val cadMesh = actor.ingestCadTessellation(NATIVE_CAD_BODY, NATIVE_CAD_POS, null, NATIVE_CAD_IDX, NATIVE_CAD_FACES)
            val prov = assertNotNull(actor.production.cadProvenanceOfFace(cadMesh, 0))
            assertEquals(NATIVE_CAD_BODY, prov.bodyId)
            assertEquals(2, actor.production.cadSelectByFace(cadMesh, NATIVE_CAD_BODY, 2))
            assertTrue(actor.production.weightLimitTotal(cadMesh, 4) >= 0)
        } finally {
            actor.close()
        }
    }
}
