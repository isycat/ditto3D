package com.isycat.ditto3d.editor

import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProjectExtrasPersistenceTest {
    @Test
    fun allSixteenModifierKindsRoundTripSavedSlotsLosslessly() {
        for ((idx, kind) in ObjectModifierKind.entries.withIndex()) {
            val original = ObjectModifierItem(
                uid = idx.toLong() + 1L,
                kind = kind,
                enabled = idx % 2 == 0,
                collapsed = idx % 3 == 0,
                subdivLevels = 2,
                thickness = 0.09f,
                offset = -0.25f,
                axis = 2,
                mirrorBisect = false,
                weldThreshold = 0.015f,
                bevelWidth = 0.12f,
                bevelSegments = 4,
                bevelProfile = 0.7f,
                bevelClampOverlap = false,
                angleDegrees = 42f,
                arrayCount = 5,
                arrayOffsetX = 1.75f,
                arrayOffsetY = 0.5f,
                arrayOffsetZ = -0.25f,
                arrayCircular = true,
                arrayAngleDeg = 270f,
                arrayRandomize = 0.15f,
                displaceStrength = 0.33f,
                smoothFactor = 0.65f,
                smoothIterations = 6,
                decimateRatio = 0.4f,
                preserveBoundaries = false,
                voxelSize = 0.12f,
                voxelSmoothIters = 4,
                keepSharp = false,
                deformMode = 2,
                deformFactor = 1.25f,
                triangulateMethod = 1,
                screwOffset = 0.8f,
                screwSteps = 24,
            )
            val saved = original.toSavedSlot(emptyList())
            val restored = assertNotNull(saved.toModifierItem(uid = 99L, meshes = emptyList()), "Failed to restore $kind")
            assertEquals(original.kind, restored.kind)
            assertEquals(original.enabled, restored.enabled)
            assertEquals(original.collapsed, restored.collapsed)
            assertContentEquals(original.toKernelParams(), restored.toKernelParams(), "Param mismatch for $kind")
        }
    }

    @Test
    fun saveAndReopenDitto3dPersistsLiveModifierStackAndGeoNodesGraph() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val writer = createTestDocument(scope)
        val reader = createTestDocument(scope)
        try {
            val (expectedLiveTris, expectedNodeCount, expectedOutputId) = populateModifiersAndGeoNodes(writer)
            val archive = writer.projectBytes()
            reader.loadProjectBytes(archive)
            assertRestoredModifiers(reader, expectedLiveTris)
            assertRestoredGeoNodes(reader, expectedNodeCount, expectedOutputId)
        } finally {
            writer.close()
            reader.close()
            scope.cancel()
        }
    }

    private suspend fun populateModifiersAndGeoNodes(writer: Ditto3dDocument): Triple<Int, Int, Int?> {
        val cubeId = writer.primitives.cube(2f)
        writer.state = writer.state.withAddedObject(writer.primitives.objectInfo(cubeId, "ModifiedCube"))

        val sub = ObjectModifierItem(uid = 1L, kind = ObjectModifierKind.Subdivision, subdivLevels = 1, enabled = true)
        val sol = ObjectModifierItem(uid = 2L, kind = ObjectModifierKind.Solidify, thickness = 0.08f, enabled = false, collapsed = true)
        val arr = ObjectModifierItem(uid = 3L, kind = ObjectModifierKind.Array, arrayCount = 3, arrayOffsetX = 2.5f, enabled = true)
        writer.objectModifiers[cubeId] = listOf(sub, sol, arr)
        for (item in listOf(sub, sol, arr)) {
            writer.primitives.setModifierSlot(cubeId, -1, item.kind.code, item.enabled, item.toKernelParams())
        }
        val expectedLiveTris = writer.primitives.objectInfo(cubeId, "ModifiedCube").triangleCount
        assertTrue(expectedLiveTris > 12, "Expected live modifiers to multiply cube triangles, got $expectedLiveTris")

        val baseGraph = GeoNodesGraphState.preset("boolean")
        val customNodes = baseGraph.nodes.map { n ->
            if (n.id == 1) n.copy(params = padGeoParams(2.25f), x = 44f, y = 88f) else n
        }
        val bytecode = assertNotNull(baseGraph.copy(nodes = customNodes).compileBytecode())
        val geoMeshId = writer.primitives.evaluateGeoGraph(0L, bytecode)
        assertTrue(geoMeshId > 0L)
        writer.state = writer.state.withAddedObject(writer.primitives.objectInfo(geoMeshId, "ProceduralCut"))
        writer.geoGraphState = baseGraph.copy(nodes = customNodes, targetMeshId = geoMeshId, autoEvaluate = false)
        writer.geoGraphDirty = true
        return Triple(expectedLiveTris, customNodes.size, baseGraph.outputNodeId)
    }

    private suspend fun assertRestoredModifiers(reader: Ditto3dDocument, expectedLiveTris: Int) {
        val reopenedCube = assertNotNull(reader.state.objectsById.values.firstOrNull { it.name == "ModifiedCube" })
        assertEquals(expectedLiveTris, reopenedCube.triangleCount, "Reopened mesh must evaluate live modifiers immediately")
        val restoredMods = assertNotNull(reader.objectModifiers[reopenedCube.id])
        assertEquals(3, restoredMods.size)
        assertEquals(ObjectModifierKind.Subdivision, restoredMods[0].kind)
        assertTrue(restoredMods[0].enabled)
        assertEquals(1, restoredMods[0].subdivLevels)
        assertEquals(ObjectModifierKind.Solidify, restoredMods[1].kind)
        assertFalse(restoredMods[1].enabled)
        assertTrue(restoredMods[1].collapsed)
        assertEquals(0.08f, restoredMods[1].thickness, 1e-4f)
        assertEquals(ObjectModifierKind.Array, restoredMods[2].kind)
        assertEquals(3, restoredMods[2].arrayCount)
        assertEquals(2.5f, restoredMods[2].arrayOffsetX, 1e-4f)

        // Disabling restored modifiers proves base cube geometry stayed non-destructive across save/reopen.
        assertTrue(reader.primitives.setModifierEnabled(reopenedCube.id, 0, false))
        assertTrue(reader.primitives.setModifierEnabled(reopenedCube.id, 2, false))
        assertEquals(12, reader.primitives.objectInfo(reopenedCube.id, "ModifiedCube").triangleCount)
    }

    private fun assertRestoredGeoNodes(reader: Ditto3dDocument, expectedNodeCount: Int, expectedOutputId: Int?) {
        val reopenedGeo = assertNotNull(reader.state.objectsById.values.firstOrNull { it.name == "ProceduralCut" })
        assertTrue(reader.geoGraphDirty)
        assertEquals(reopenedGeo.id, reader.geoGraphState.targetMeshId)
        assertFalse(reader.geoGraphState.autoEvaluate)
        assertEquals(expectedNodeCount, reader.geoGraphState.nodes.size)
        val node1 = assertNotNull(reader.geoGraphState.nodeById(1))
        assertEquals(2.25f, node1.params[0], 1e-4f)
        assertEquals(44f, node1.x, 1e-4f)
        assertEquals(88f, node1.y, 1e-4f)
        assertEquals(expectedOutputId, reader.geoGraphState.outputNodeId)
    }

    private fun createTestDocument(scope: CoroutineScope): Ditto3dDocument {
        val ctx = Proxy.newProxyInstance(
            DocumentContext::class.java.classLoader,
            arrayOf(DocumentContext::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getScope" -> scope
                "toString" -> "TestDocumentContext"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as DocumentContext
        return Ditto3dDocument.createEmpty(ctx)
    }
}
