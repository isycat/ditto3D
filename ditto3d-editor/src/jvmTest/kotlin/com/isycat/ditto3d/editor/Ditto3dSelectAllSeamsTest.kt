package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.foreign.ValueLayout
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Ditto3dSelectAllSeamsTest {
    @Test
    fun selectAllInMeshEditSelectsOnlyActiveDomainAndClearsOthers() = runBlocking {
        withCubeDoc { doc, cubeId, scope ->
            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            drainScope(scope)

            // Seed a stale face selection, then Ctrl+A in Vertex mode.
            doc.primitives.setMode(cubeId, MeshMode.Edit)
            doc.primitives.selectAll(cubeId, SelectionDomain.Face)
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)
            doc.actions.selectAllInContext()
            drainScope(scope)

            val vertCounts = readOverlayCounts(doc, cubeId)
            assertEquals(SubSelectionCounts(vertices = 8, edges = 0, faces = 0), vertCounts)
            assertEquals(vertCounts, doc.subSelectionCounts)

            // Switch to Edge mode with stale vertex selection still set, then Ctrl+A.
            doc.view.setEditContext(EditContext.Edge)
            drainScope(scope)
            doc.primitives.selectAll(cubeId, SelectionDomain.Vertex)
            doc.actions.selectAllInContext()
            drainScope(scope)

            val edgeCounts = readOverlayCounts(doc, cubeId)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 12, faces = 0), edgeCounts)
            assertEquals(edgeCounts, doc.subSelectionCounts)

            // Switch to Face mode with stale edge selection still set, then Ctrl+A.
            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            doc.primitives.selectAll(cubeId, SelectionDomain.Edge)
            doc.actions.selectAllInContext()
            drainScope(scope)

            val faceCounts = readOverlayCounts(doc, cubeId)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 0, faces = 6), faceCounts)
            assertEquals(faceCounts, doc.subSelectionCounts)
        }
    }

    @Test
    fun selectAllInUvModeSelectsEdgesAndClearSeamRemovesAllSeams() = runBlocking {
        withCubeDoc { doc, cubeId, scope ->
            doc.studio.setMacroMode(MacroMode.Uv)
            drainScope(scope)
            assertEquals(EditContext.Edge, doc.state.editContext)

            doc.runUvAction("seams")
            drainScope(scope)
            assertTrue(countSeamEdges(doc, cubeId) > 0, "Auto seams on a cube must mark seam edges")

            doc.actions.selectAllInContext()
            drainScope(scope)

            val counts = readOverlayCounts(doc, cubeId)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 12, faces = 0), counts)
            assertEquals(counts, doc.subSelectionCounts)

            doc.runUvAction("clear-seam")
            drainScope(scope)
            assertEquals(0, countSeamEdges(doc, cubeId), "Ctrl+A followed by Clear Seam in UV mode must clear all seams")
        }
    }

    @Test
    fun selectAllAndClearSeamWorksFromFaceVertexAndObjectContextInUvMode() = runBlocking {
        withCubeDoc { doc, cubeId, scope ->
            doc.studio.setMacroMode(MacroMode.Uv)
            drainScope(scope)

            // Face context in UV mode: Ctrl+A selects faces only, Clear Seam converts & removes all seams without leaking edge selection.
            doc.runUvAction("seams")
            drainScope(scope)
            assertTrue(countSeamEdges(doc, cubeId) > 0)
            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            doc.actions.selectAllInContext()
            drainScope(scope)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 0, faces = 6), readOverlayCounts(doc, cubeId))
            doc.runUvAction("clear-seam")
            drainScope(scope)
            assertEquals(0, countSeamEdges(doc, cubeId), "Clear Seam must clear all seams when all faces are selected")
            assertEquals(0, readOverlayCounts(doc, cubeId).edges, "Temporary edge conversion must not leak edge selection")

            // Vertex context in UV mode: Ctrl+A selects vertices only, Clear Seam converts & removes all seams cleanly.
            doc.runUvAction("seams")
            drainScope(scope)
            assertTrue(countSeamEdges(doc, cubeId) > 0)
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)
            doc.actions.selectAllInContext()
            drainScope(scope)
            assertEquals(SubSelectionCounts(vertices = 8, edges = 0, faces = 0), readOverlayCounts(doc, cubeId))
            doc.runUvAction("clear-seam")
            drainScope(scope)
            assertEquals(0, countSeamEdges(doc, cubeId), "Clear Seam must clear all seams when all vertices are selected")
            assertEquals(0, readOverlayCounts(doc, cubeId).edges, "Temporary edge conversion must not leak edge selection")

            // Object context fallback in UV mode defaults to Edge so Ctrl+A + Clear Seam works immediately.
            doc.runUvAction("seams")
            drainScope(scope)
            assertTrue(countSeamEdges(doc, cubeId) > 0)
            doc.state = doc.state.withEditContext(EditContext.Object)
            doc.actions.selectAllInContext()
            drainScope(scope)
            assertEquals(EditContext.Edge, doc.state.editContext)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 12, faces = 0), readOverlayCounts(doc, cubeId))
            doc.runUvAction("clear-seam")
            drainScope(scope)
            assertEquals(0, countSeamEdges(doc, cubeId), "UV Object fallback Ctrl+A + Clear Seam must clear all seams")
        }
    }

    @Test
    fun autoSeamsLaysTheMeshFlatAlongThem() = runBlocking {
        withCubeDoc { doc, cubeId, scope ->
            assertTrue(doc.projectLayers.lacksUvs(cubeId))

            doc.runUvAction("seams")
            drainScope(scope)

            assertEquals(12, countSeamEdges(doc, cubeId))
            assertTrue(!doc.projectLayers.lacksUvs(cubeId), "Auto seams must unwrap the mesh")

            doc.history.undo()
            drainScope(scope)
            assertEquals(0, countSeamEdges(doc, cubeId), "One undo takes back the seams and the UVs")
            assertTrue(doc.projectLayers.lacksUvs(cubeId))
        }
    }

    private suspend fun withCubeDoc(block: suspend (Ditto3dDocument, Long, CoroutineScope) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        try {
            val cubeId = doc.primitives.cube(size = 2f)
            val info = doc.primitives.objectInfo(cubeId, "Cube")
            doc.state = doc.state.withAddedObject(info, select = true)
            drainScope(scope)
            block(doc, cubeId, scope)
            drainScope(scope)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun readOverlayCounts(doc: Ditto3dDocument, meshId: Long): SubSelectionCounts = doc.actor.runOnKernel { scene ->
        countSubSelection(scene.views.syncEditOverlay(meshId))
    }

    private suspend fun countSeamEdges(doc: Ditto3dDocument, meshId: Long): Int = doc.actor.runOnKernel { scene ->
        val ov = scene.views.syncEditOverlay(meshId)
        val flags = ov.edges.edgeFlags
        var count = 0
        for (e in 0 until ov.edges.edgeCount) {
            if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and EditOverlayView.EDGE_SEAM_BIT) != 0) {
                count++
            }
        }
        count
    }

    private suspend fun drainScope(scope: CoroutineScope) {
        val job = scope.coroutineContext[Job] ?: return
        while (true) {
            val children = job.children.toList()
            if (children.isEmpty()) break
            children.forEach { it.join() }
        }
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
