package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SLOTS = 100
private const val EDGES_LEFT = 11

class EdgePickTest {
    @Test fun anEdgeIsReadByTheNumberThatPickingGivesIt() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val doc = documentWithCube(scope)
            val id = checkNotNull(doc.state.activeObjectId)
            val input = createSceneInput(doc)
            // Two faces that share an edge, which goes with them.
            for (face in listOf(0, 2)) input.setSelected(id, SelectionDomain.Face, face, true)
            input.deleteSelectedFaces(id)
            for (domain in SelectionDomain.entries) input.clearSelection(id, domain)

            val edges = (0 until SLOTS).filter { input.edge(id, it) != null }
            assertEquals(EDGES_LEFT, edges.size)
            assertTrue(edges.last() >= EDGES_LEFT, "the edges have gaps in their numbers")
            assertEquals(EDGES_LEFT, edges.map { input.edge(id, it)!!.let { e -> setOf(e.a, e.b) } }.toSet().size)
            for (edge in edges) {
                input.setSelected(id, SelectionDomain.Edge, edge, true)
                assertEquals(listOf(edge), edges.filter { input.isSelected(id, SelectionDomain.Edge, it) })
                input.setSelected(id, SelectionDomain.Edge, edge, false)
                assertFalse(input.isSelected(id, SelectionDomain.Edge, edge))
            }
        } finally {
            scope.cancel()
        }
    }
}
