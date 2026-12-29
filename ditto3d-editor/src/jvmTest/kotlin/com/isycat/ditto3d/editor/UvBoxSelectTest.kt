package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.EditOverlayFlags
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val NOISE = 1e-5f

/** A drag in the UV view selects the vertices, edges or faces that its box covers, on a mesh of 327,680 triangles. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UvBoxSelectTest {
    private class Box(val minU: Float, val minV: Float, val maxU: Float, val maxV: Float)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private lateinit var doc: Ditto3dDocument
    private val box = Box(0.31f, 0.27f, 0.45f, 0.36f)

    @BeforeAll
    fun open(): Unit = runBlocking {
        doc = emptyDocument(scope)
        val id = doc.primitives.icosphere(1f, subdivisions = 7)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Sphere"))
        doc.runUvAction("box")
        doc.runUvAction("pack")
        doc.studio.setToolMode(ModelToolMode.MeshEdit)
        doc.awaitIdle()
    }

    @AfterAll
    fun close() = scope.cancel()

    @Test
    fun edges() {
        val layout = selected(EditContext.Edge)
        layout.forEachEdge { edge, flags ->
            val isSelected = flags and EditOverlayFlags.EDGE_SELECTED_BIT != 0
            if (touches(edge, -NOISE)) assertTrue(isSelected, "The box misses an edge that it touches: $edge")
            if (isSelected) assertTrue(touches(edge, NOISE), "Selected outside of the box: $edge")
        }
    }

    @Test
    fun vertices() {
        val ends = EditOverlayFlags.EDGE_START_SELECTED_BIT or EditOverlayFlags.EDGE_END_SELECTED_BIT
        selected(EditContext.Vertex).forEachEdge { edge, flags ->
            val shown = when {
                flags and EditOverlayFlags.EDGE_SELECTED_BIT != 0 -> ends
                else -> flags and ends
            }
            for ((at, bit) in listOf(0 to EditOverlayFlags.EDGE_START_SELECTED_BIT, 2 to EditOverlayFlags.EDGE_END_SELECTED_BIT)) {
                val point = listOf(edge[at], edge[at + 1], edge[at], edge[at + 1])
                if (touches(point, -NOISE)) assertTrue(shown and bit != 0, "The box misses a vertex: $point")
                if (shown and bit != 0) assertTrue(touches(point, NOISE), "Selected outside of the box: $point")
            }
        }
    }

    @Test
    fun faces() {
        val layout = selected(EditContext.Face)
        var longest = 0f
        layout.forEachEdge { edge, _ -> longest = max(longest, max(edge[2] - edge[0], edge[3] - edge[1])) }
        layout.forEachEdge { edge, flags ->
            val isSelected = flags and EditOverlayFlags.EDGE_SELECTED_BIT != 0
            if (touches(edge, -NOISE)) assertTrue(isSelected, "The box misses a face that it touches: $edge")
            if (isSelected) assertTrue(touches(edge, longest + NOISE), "Selected outside of the box: $edge")
        }
    }

    private fun selected(context: EditContext): UvOverlaySnapshot = runBlocking {
        doc.view.setEditContext(context)
        doc.awaitIdle()
        doc.selectUvBox(box.minU, box.minV, box.maxU, box.maxV, additive = false)
        doc.awaitIdle()
        val layout = assertNotNull(doc.uvOverlaySnapshot)
        // Every edge of the sphere, and those along the cuts twice.
        assertTrue(layout.edgeCount > 491_520, "${layout.edgeCount} edges")
        var count = 0
        layout.forEachEdge { _, flags -> count += flags and EditOverlayFlags.EDGE_SELECTED_BIT }
        assertTrue(count in 100..layout.edgeCount / 10, "$count edges are selected")
        layout
    }

    private fun UvOverlaySnapshot.forEachEdge(use: (List<Float>, Int) -> Unit) {
        assertEquals(edgeCount * 4, edgePairs.size)
        for (edge in 0 until edgeCount) use(edgePairs.asList().subList(edge * 4, edge * 4 + 4), edgeFlags[edge].toInt())
    }

    /** Whether a line reaches into the box, made larger by [grown]. */
    private fun touches(line: List<Float>, grown: Float): Boolean {
        var from = 0f
        var to = 1f
        val sides = listOf(0 to (box.minU - grown to box.maxU + grown), 1 to (box.minV - grown to box.maxV + grown))
        for ((axis, range) in sides) {
            val start = line[axis]
            val along = line[axis + 2] - start
            if (along == 0f) {
                if (start < range.first || start > range.second) return false
            } else {
                val a = (range.first - start) / along
                val b = (range.second - start) / along
                from = max(from, min(a, b))
                to = min(to, max(a, b))
            }
        }
        return from <= to
    }
}
