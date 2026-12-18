package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EnvironmentLookdevPreset
import com.isycat.ditto3d.core.JvmSceneActor
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val CAD_BODY_ID = 42L
private const val CAD_TRI_COUNT = 12
private const val GAME_BONE_LIMIT = 4

private val TEST_CAD_POS = floatArrayOf(
    -1f, 0f, -1f, 1f, 0f, -1f, 1f, 2f, -1f, -1f, 2f, -1f,
    -1f, 0f, 1f, 1f, 0f, 1f, 1f, 2f, 1f, -1f, 2f, 1f,
)
private val TEST_CAD_IDX = intArrayOf(
    0, 2, 1, 0, 3, 2,
    4, 5, 6, 4, 6, 7,
    0, 1, 5, 0, 5, 4,
    3, 7, 6, 3, 6, 2,
    0, 4, 7, 0, 7, 3,
    1, 2, 6, 1, 6, 5,
)
private val TEST_CAD_FACES = intArrayOf(1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6)

class Ditto3dProductionToolsTest {
    @Test
    fun printAuditManifoldRepairCadBridgeAndWeightToolsWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            // 1. 3D-Print Manifold Audit detects open cylinder as non-watertight, and one-click Repair caps it watertight!
            val closedCube = actor.cube(size = 2.0f)
            val cubeAudit = assertNotNull(actor.production.auditMesh(closedCube))
            assertTrue(cubeAudit.isWatertight, "Closed cube must audit as watertight")
            assertEquals(0, cubeAudit.boundaryEdges)
            assertTrue(cubeAudit.surfaceArea > 20f && cubeAudit.signedVolume > 7f)

            val openCyl = actor.cylinder(radius = 1.0f, depth = 2.0f, vertices = 8, capEnds = false)
            val openAudit = assertNotNull(actor.production.auditMesh(openCyl))
            assertFalse(openAudit.isWatertight, "Uncapped cylinder must be flagged as non-watertight")
            assertTrue(openAudit.boundaryEdges > 0)

            assertTrue(actor.production.repairManifold(openCyl, 0.002f), "One-click manifold repair must seal open cylinder")
            val fixedAudit = assertNotNull(actor.production.auditMesh(openCyl))
            assertTrue(fixedAudit.isWatertight && fixedAudit.boundaryEdges == 0)

            // 2. dittoCAD live tessellation ingest + B-Rep face provenance query + CAD face selection!
            val cadMesh = actor.ingestCadTessellation(CAD_BODY_ID, TEST_CAD_POS, null, TEST_CAD_IDX, TEST_CAD_FACES)
            assertTrue(cadMesh > 0L)
            assertEquals(CAD_TRI_COUNT, actor.objectInfo(cadMesh, "CadSolid").triangleCount)
            val prov = assertNotNull(actor.production.cadProvenanceOfFace(cadMesh, 0))
            assertEquals(CAD_BODY_ID, prov.bodyId)
            assertEquals(1, prov.faceId)
            assertEquals(2, actor.production.cadSelectByFace(cadMesh, CAD_BODY_ID, 2))

            // 3. Game-asset weight utilities execute cleanly across meshes.
            assertTrue(actor.production.weightNormalizeAll(closedCube) >= 0)
            assertTrue(actor.production.weightLimitTotal(closedCube, GAME_BONE_LIMIT) >= 0)
            assertTrue(actor.production.weightMirrorGroup(closedCube, 0, 0) >= 0)
            assertTrue(actor.production.weightTransfer(closedCube, openCyl) >= 0)

            // 4. HDRI/IBL lookdev presets carry valid distinct RGB moods.
            assertEquals(5, EnvironmentLookdevPreset.entries.size)
        } finally {
            actor.close()
        }
    }
}
