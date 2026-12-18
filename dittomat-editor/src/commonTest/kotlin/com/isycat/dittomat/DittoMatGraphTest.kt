package com.isycat.dittomat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val EXPECTED_NODE_KIND_COUNT = 46
private const val TEST_GRAPH_SIZE = 64
private const val COBBLESTONE_NODE_COUNT = 7
private const val COBBLESTONE_REUSED_COUNT = 6

class DittoMatGraphTest {
    @Test
    fun all46SubstanceDesignerNodeKindsAndPresetsSerializeAndEvaluate() {
        assertEquals(EXPECTED_NODE_KIND_COUNT, MatGraphNodeKind.entries.size)
        assertEquals(EXPECTED_NODE_KIND_COUNT, MatGraphNodeKind.entries.map { it.code }.toSet().size)

        for (preset in MatGraphPreset.entries) {
            val graph = DittoMatGraphPresets.build(preset)
            val mat = DittoMatData(name = preset.label, layers = emptyList(), useGraph = true, graph = graph)
            val decoded = DittoMatData.fromJson(mat.toJson())
            assertTrue(decoded.useGraph)
            assertEquals(graph.nodes.size, decoded.graph?.nodes?.size)

            val pbr = DittoMatEvaluator.evaluate(decoded, size = TEST_GRAPH_SIZE)
            val base = assertNotNull(pbr.baseColor)
            assertEquals(TEST_GRAPH_SIZE, base.width)
            assertEquals(TEST_GRAPH_SIZE * TEST_GRAPH_SIZE, base.pixels.size)
        }
    }

    @Test
    fun incrementalPerNodeDagCacheReusesUpstreamGeneratorsOnDownstreamEdit() {
        val graph = DittoMatGraphPresets.build(MatGraphPreset.Cobblestone)
        assertEquals(COBBLESTONE_NODE_COUNT, graph.nodes.size)
        val mat = DittoMatData(name = "Cobble", layers = emptyList(), useGraph = true, graph = graph)

        DittoMatGraphEvaluator.clearCache()
        val hasNative = nativeMatGraphStats(reset = true) != null

        val cold = DittoMatEvaluator.evaluate(mat, size = TEST_GRAPH_SIZE)
        assertNotNull(cold.baseColor)
        if (!hasNative) return

        val coldStats = DittoMatGraphEvaluator.stats(reset = true)
        assertEquals(COBBLESTONE_NODE_COUNT.toLong(), coldStats.nodesEvaluated)
        assertEquals(0L, coldStats.nodesReused)
        assertTrue(assertNotNull(cold.baseColor).pixels.toSet().size > 4, "Procedural cobblestone base color must vary")
        assertNotNull(cold.normal, "HeightToNormal output must produce live normal map")

        // Unchanged re-evaluation hits full cache with 0 nodes evaluated.
        DittoMatEvaluator.evaluate(mat, size = TEST_GRAPH_SIZE)
        val hitStats = DittoMatGraphEvaluator.stats(reset = true)
        assertEquals(1L, hitStats.cacheHits)
        assertEquals(0L, hitStats.nodesEvaluated)

        // Editing downstream HeightToNormal strength must ONLY re-evaluate that 1 node and reuse all 6 others!
        val nrmNode = graph.nodes.first { it.kind == MatGraphNodeKind.HeightToNormal }
        val edited = mat.copy(graph = graph.updateNode(nrmNode.id) { it.withParam(0, 6.0f) })
        DittoMatEvaluator.evaluate(edited, size = TEST_GRAPH_SIZE)
        val incStats = DittoMatGraphEvaluator.stats(reset = true)
        assertEquals(1L, incStats.nodesEvaluated, "Only edited downstream HeightToNormal should re-evaluate")
        assertEquals(COBBLESTONE_REUSED_COUNT.toLong(), incStats.nodesReused, "All 6 upstream/sibling nodes must be reused")
    }
}
