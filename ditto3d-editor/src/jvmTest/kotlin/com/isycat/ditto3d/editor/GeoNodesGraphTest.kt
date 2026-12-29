package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GeoNodesGraphTest {
    @Test
    fun allFiveStarterPresetsCompileAndEvaluateLiveInPlace() = runBlocking {
        val actor = JvmSceneActor()
        try {
            var liveId = 0L
            for (preset in listOf("noise", "helix", "scatter", "boolean", "dual")) {
                val graph = GeoNodesGraphState.preset(preset)
                val bytecode = assertNotNull(graph.compileBytecode(), "Preset $preset must compile")
                val id = actor.evaluateGeoGraph(liveId, bytecode)
                assertTrue(id > 0L, "Preset $preset must evaluate to a valid mesh id")
                if (liveId == 0L) {
                    liveId = id
                } else {
                    assertEquals(liveId, id, "Live preset $preset must update target mesh in-place")
                }
                val info = actor.objectInfo(id, "GeoNodes")
                assertTrue(info.triangleCount > 12, "Preset $preset must generate real geometry: ${info.triangleCount}")
            }

            // Changing a node parameter and re-evaluating updates the exact same mesh id with new geometry!
            val baseGraph = GeoNodesGraphState.preset("noise", targetMeshId = liveId)
            val id1 = actor.evaluateGeoGraph(liveId, assertNotNull(baseGraph.compileBytecode()))
            val tris1 = actor.objectInfo(id1, "GeoNodes").triangleCount
            val bumped = baseGraph.copy(
                nodes = baseGraph.nodes.map { n ->
                    if (n.id == 1) n.copy(params = padGeoParams(1.2f, 2f)) else n
                },
            )
            val id2 = actor.evaluateGeoGraph(liveId, assertNotNull(bumped.compileBytecode()))
            assertEquals(id1, id2)
            assertNotEquals(tris1, actor.objectInfo(id2, "GeoNodes").triangleCount)
        } finally {
            actor.close()
        }
    }

    @Test
    fun cycleDetectionSocketTypesAndAutoLayoutBehaveCorrectly() {
        val graph = GeoNodesGraphState.preset("dual")
        // 1 (Icosphere) -> 2 (DualMesh) -> 3 (Solidify)
        assertTrue(graph.wouldCreateCycle(sourceId = 3, targetId = 1))
        assertTrue(graph.wouldCreateCycle(sourceId = 2, targetId = 2))
        assertFalse(graph.wouldCreateCycle(sourceId = 1, targetId = 3))

        // Socket type compatibility
        assertTrue(GeoSocketType.Mesh.accepts(GeoSocketType.Mesh))
        assertFalse(GeoSocketType.Mesh.accepts(GeoSocketType.Curve))
        assertTrue(GeoSocketType.Curve.accepts(GeoSocketType.Curve))
        assertTrue(GeoSocketType.Points.accepts(GeoSocketType.Points))
        assertFalse(GeoSocketType.Points.accepts(GeoSocketType.Mesh))

        // Auto-layout places upstream nodes strictly left of downstream nodes
        val scrambled = graph.copy(nodes = graph.nodes.map { it.copy(x = 500f, y = 500f) })
        val laid = scrambled.autoLayout()
        val x1 = laid.nodeById(1)!!.x
        val x2 = laid.nodeById(2)!!.x
        val x3 = laid.nodeById(3)!!.x
        assertTrue(
            x1 < x2 && x2 < x3 && x3 < laid.outputX,
            "Auto-layout must order columns left-to-right: $x1 < $x2 < $x3 < ${laid.outputX}",
        )
    }

    @Test
    fun aWireIsRefusedWhereItMakesALoopOrBringsTheWrongKind() {
        val dual = GeoNodesGraphState.preset("dual")
        assertEquals(GeoRefusal.Loop, dual.refusalOf(GeoLink(3, GeoInput(2, 0))))
        assertEquals(null, dual.refusalOf(GeoLink(1, GeoInput(3, 0))))
        val scatter = GeoNodesGraphState.preset("scatter")
        val points = scatter.nodes.first { it.kind == GeoNodeKind.DistributePoints }
        assertEquals(GeoRefusal.Kind, scatter.refusalOf(GeoLink(points.id, GeoInput(GEO_GROUP_OUTPUT, 0))))
    }

    @Test
    fun aWireIsMovedAndCutAndNodesMoveTogether() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = documentWithCube(scope)
        try {
            doc.setGeoGraph(GeoNodesGraphState.preset("dual").copy(autoEvaluate = false))
            val before = doc.geoGraphState
            doc.rewireGeoNodes(listOf(GeoInput(3, 0)), GeoLink(1, GeoInput(3, 0)))
            assertEquals(1, doc.geoGraphState.nodeById(3)?.in0)
            doc.rewireGeoNodes(listOf(GeoInput(GEO_GROUP_OUTPUT, 0)), null)
            assertEquals(null, doc.geoGraphState.outputNodeId)
            assertEquals(before.outputNodeId, before.wired(GeoInput(3, 0), null).outputNodeId)

            doc.moveGeoNodes(setOf(1, GEO_GROUP_OUTPUT), 10f, -5f)
            assertEquals(before.nodeById(1)!!.x + 10f, doc.geoGraphState.nodeById(1)!!.x)
            assertEquals(before.outputY - 5f, doc.geoGraphState.outputY)
            assertEquals(before.nodeById(2)!!.x, doc.geoGraphState.nodeById(2)!!.x)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    @Test
    fun sceneObjectInputNodeEvaluatesSceneMeshAndRemapsAcrossArchiveOrdinals() = runBlocking {
        // Verify 48-bit ID lane encoding round-trips losslessly.
        val largeId = 0x1234_5678_9ABCL
        assertEquals(largeId, decodeSceneMeshIdParams(encodeSceneMeshIdParams(largeId)))

        val actor = JvmSceneActor()
        try {
            val srcCube = actor.cube(2f)
            val graph = GeoNodesGraphState(
                nodes = listOf(
                    GeoNodeItem(1, GeoNodeKind.SceneObject, 24f, 24f, params = encodeSceneMeshIdParams(srcCube)),
                    GeoNodeItem(2, GeoNodeKind.DualMesh, 220f, 24f, in0 = 1),
                ),
                outputNodeId = 2,
                selectedNodeId = 1,
                nextNodeId = 3,
            )
            val outId = actor.evaluateGeoGraph(0L, assertNotNull(graph.compileBytecode()))
            assertTrue(outId > 0L && outId != srcCube)
            assertTrue(actor.objectInfo(outId, "DualOut").triangleCount >= 8)

            // Verify .ditto3d ordinal remapping rebinds SceneObject source mesh to new runtime ID.
            val saved = graph.copy(targetMeshId = outId).toSavedGraph(listOf(srcCube, outId))
            val reopened = saved.toGraphState(listOf(777L, 888L))
            assertEquals(888L, reopened.targetMeshId)
            assertEquals(777L, decodeSceneMeshIdParams(assertNotNull(reopened.nodeById(1)).params))
        } finally {
            actor.close()
        }
    }
}
