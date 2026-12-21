package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectConvertMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.convertSelection
import com.isycat.ditto3d.kernel.enforceSelectionInvariant
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.ui.MenuItem
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ditto3dFeatureSelectionInvariantTest {
    @Test
    fun switchingHierarchySelectionClearsPreviousMeshFeaturesAndResetsMode() = runBlocking {
        withTwoCubeDoc { doc, meshA, meshB, scope ->
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)

            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Vertex, 0, true)
                scene.edit.setSelected(meshA, SelectionDomain.Vertex, 1, true)
            }
            assertEquals(SubSelectionCounts(vertices = 2), readOverlayCounts(doc, meshA))

            doc.actions.selectObject(meshB)
            drainScope(scope)

            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
            val cleaned = doc.actor.runOnKernel { scene ->
                scene.enforceSelectionInvariant(longArrayOf(meshB), SelectionDomain.Vertex)
            }
            assertEquals(0, cleaned, "Previous mesh must already have cleared selections and Object mode")
        }
    }

    @Test
    fun creatingPlaneFromThreeVerticesClearsSourceMeshFeatureSelection() = runBlocking {
        withCubeDoc { doc, meshA, scope ->
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)

            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Vertex, 0, true)
                scene.edit.setSelected(meshA, SelectionDomain.Vertex, 1, true)
                scene.edit.setSelected(meshA, SelectionDomain.Vertex, 2, true)
            }
            assertEquals(SubSelectionCounts(vertices = 3), readOverlayCounts(doc, meshA))

            Ditto3dConstructionOps.createPlaneFromSelection(doc)
            drainScope(scope)

            val active = doc.state.activeObject()
            assertNotNull(active)
            assertEquals(SceneObjectKind.ConstructionPlane, active.kind)
            assertEquals(EditContext.Object, doc.state.editContext)
            assertNull(doc.state.activeFeatureDomain)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
            assertEquals(SubSelectionCounts(), doc.subSelectionCounts)
        }
    }

    @Test
    fun switchingActionBarToObjectSculptOrPaintClearsAllFeatureSelections() = runBlocking {
        withCubeDoc { doc, meshA, scope ->
            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Face, 0, true)
            }
            assertEquals(SubSelectionCounts(faces = 1), readOverlayCounts(doc, meshA))

            doc.view.setEditContext(EditContext.Object)
            drainScope(scope)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
            assertEquals(SubSelectionCounts(), doc.subSelectionCounts)

            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Face, 0, true)
            }
            doc.studio.setToolMode(ModelToolMode.Sculpt)
            drainScope(scope)
            assertEquals(EditContext.Object, doc.state.editContext)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))

            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Face, 0, true)
            }
            doc.studio.setToolMode(ModelToolMode.Paint)
            drainScope(scope)
            assertEquals(EditContext.Object, doc.state.editContext)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
        }
    }

    @Test
    fun switchingVertexEdgeFaceConvertsAndKeepsOnlyActiveDomainSelected() = runBlocking {
        withCubeDoc { doc, meshA, scope ->
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)

            // Seed the 4 corner vertices of face 0 cleanly so conversions preserve the quad.
            doc.actor.runOnKernel { scene ->
                scene.setMode(meshA, MeshMode.Edit)
                scene.edit.setSelected(meshA, SelectionDomain.Face, 0, true)
                scene.edit.convertSelection(meshA, SelectionDomain.Face, SelectionDomain.Vertex, SelectConvertMode.Contract)
                scene.edit.clearSelection(meshA, SelectionDomain.Face)
            }
            assertEquals(SubSelectionCounts(vertices = 4), readOverlayCounts(doc, meshA))

            doc.view.setEditContext(EditContext.Edge)
            drainScope(scope)
            val edgeCounts = readOverlayCounts(doc, meshA)
            assertEquals(0, edgeCounts.vertices)
            assertTrue(edgeCounts.edges > 0, "Converting 4 quad vertices to Edge must select edges")
            assertEquals(0, edgeCounts.faces)
            assertEquals(edgeCounts, doc.subSelectionCounts)

            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            val faceCounts = readOverlayCounts(doc, meshA)
            assertEquals(0, faceCounts.vertices)
            assertEquals(0, faceCounts.edges)
            assertTrue(faceCounts.faces > 0, "Converting 4 quad edges to Face must select faces")
            assertEquals(faceCounts, doc.subSelectionCounts)
        }
    }

    @Test
    fun uvModeEdgeSelectionsLeaveOnlyEdgesSelectedAcrossBoxIslandAndSelectAll() = runBlocking {
        withCubeDoc { doc, meshA, scope ->
            doc.primitives.smartProject(meshA, angle = 1.0f, margin = 0.02f)
            doc.studio.setMacroMode(MacroMode.Uv)
            drainScope(scope)
            assertEquals(EditContext.Edge, doc.state.editContext)

            doc.selectUvBox(0f, 0f, 1f, 1f, additive = false)
            drainScope(scope)
            val boxCounts = readOverlayCounts(doc, meshA)
            assertEquals(0, boxCounts.vertices)
            assertTrue(boxCounts.edges > 0, "UV box select in Edge mode must select edges")
            assertEquals(0, boxCounts.faces)

            val snap = doc.platform.readUvOverlay(meshA)
            assertTrue(snap.edgeCount > 0)
            val sampleU = (snap.edgePairs[0] + snap.edgePairs[2]) * 0.5f
            val sampleV = (snap.edgePairs[1] + snap.edgePairs[3]) * 0.5f
            doc.selectUvIslandAt(sampleU, sampleV, additive = false)
            drainScope(scope)
            val islandCounts = readOverlayCounts(doc, meshA)
            assertEquals(0, islandCounts.vertices)
            assertEquals(0, islandCounts.faces)

            doc.actions.selectAllInContext()
            drainScope(scope)
            val allCounts = readOverlayCounts(doc, meshA)
            assertEquals(SubSelectionCounts(vertices = 0, edges = 12, faces = 0), allCounts)
            assertEquals(allCounts, doc.subSelectionCounts)
        }
    }

    @Test
    fun selectMenuDisablesAndGuardsCrossDomainOperations() = runBlocking {
        withCubeDoc { doc, meshA, scope ->
            // In Face mode: edge-only menu items must be disabled and cannot select edges.
            doc.view.setEditContext(EditContext.Face)
            drainScope(scope)
            val faceMenu = Ditto3dSelectMenuOps.buildSelectMenu(doc)
            val boundaryItem = findMenuItem(faceMenu, Ditto3dStrings.inputBoundary())
            val edgeLoopsItem = findMenuItem(faceMenu, Ditto3dStrings.inputEdgeLoops())
            val edgeRingsItem = findMenuItem(faceMenu, Ditto3dStrings.inputEdgeRings())
            assertNotNull(boundaryItem)
            assertNotNull(edgeLoopsItem)
            assertNotNull(edgeRingsItem)
            assertFalse(boundaryItem.enabled, "Boundary Edges must be disabled in Face mode")
            assertFalse(edgeLoopsItem.enabled, "Edge Loops must be disabled in Face mode")
            assertFalse(edgeRingsItem.enabled, "Edge Rings must be disabled in Face mode")
            boundaryItem.action()
            edgeLoopsItem.action()
            edgeRingsItem.action()
            drainScope(scope)
            assertEquals(0, readOverlayCounts(doc, meshA).edges)

            // In Edge mode: face-only menu items must be disabled and cannot select faces.
            doc.view.setEditContext(EditContext.Edge)
            drainScope(scope)
            val edgeMenu = Ditto3dSelectMenuOps.buildSelectMenu(doc)
            val linkedFlatItem = findMenuItem(edgeMenu, Ditto3dStrings.inputLinkedFlat())
            val innerItem = findMenuItem(edgeMenu, Ditto3dStrings.inputInner())
            val quadsItem = findMenuItem(edgeMenu, Ditto3dStrings.inputQuads())
            assertNotNull(linkedFlatItem)
            assertNotNull(innerItem)
            assertNotNull(quadsItem)
            assertFalse(linkedFlatItem.enabled, "Linked Flat Faces must be disabled in Edge mode")
            assertFalse(innerItem.enabled, "Loop Inner Region must be disabled in Edge mode")
            assertFalse(quadsItem.enabled, "Quads must be disabled in Edge mode")
            linkedFlatItem.action()
            innerItem.action()
            quadsItem.action()
            Ditto3dRound2Actions.runEditOp(doc, "sel-coplanar")
            drainScope(scope)
            assertEquals(0, readOverlayCounts(doc, meshA).faces)
        }
    }

    @Test
    fun boxSelectNeverSelectsFeaturesInObjectOrSculptModeOrOnUnselectedMeshes() = runBlocking {
        withTwoCubeDoc { doc, meshA, meshB, scope ->
            val fullRect = BoxSelectRect(0f, 0f, 1f, 1f, shift = false, ctrl = false)

            // Object mode: box select must not select any sub-elements.
            doc.view.setEditContext(EditContext.Object)
            drainScope(scope)
            doc.interaction.boxSelect(fullRect)
            drainScope(scope)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshB))

            // Sculpt mode: box select must not select any sub-elements.
            doc.studio.setToolMode(ModelToolMode.Sculpt)
            drainScope(scope)
            doc.interaction.boxSelect(fullRect)
            drainScope(scope)
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshA))
            assertEquals(SubSelectionCounts(), readOverlayCounts(doc, meshB))

            // MeshEdit Vertex mode with ONLY meshA selected in hierarchy: meshB stays untouched and only vertices on meshA are selected.
            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.actions.selectObject(meshA)
            doc.view.setEditContext(EditContext.Vertex)
            drainScope(scope)
            doc.interaction.boxSelect(fullRect)
            drainScope(scope)

            val countsA = readOverlayCounts(doc, meshA)
            val countsB = readOverlayCounts(doc, meshB)
            assertTrue(countsA.vertices > 0, "Box select in Vertex mode must select vertices on selected meshA")
            assertEquals(0, countsA.edges)
            assertEquals(0, countsA.faces)
            assertEquals(SubSelectionCounts(), countsB)
        }
    }

    private fun findMenuItem(root: MenuItem, label: String): MenuItem? {
        if (root.label == label) return root
        for (child in root.children.orEmpty()) {
            val match = findMenuItem(child, label)
            if (match != null) return match
        }
        return null
    }

    private suspend fun withCubeDoc(block: suspend (Ditto3dDocument, Long, CoroutineScope) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        try {
            val cubeId = doc.primitives.cube(size = 2f)
            val info = doc.primitives.objectInfo(cubeId, "Cube A")
            doc.state = doc.state.withAddedObject(info, select = true)
            drainScope(scope)
            block(doc, cubeId, scope)
            drainScope(scope)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun withTwoCubeDoc(block: suspend (Ditto3dDocument, Long, Long, CoroutineScope) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        try {
            val meshA = doc.primitives.cube(size = 2f)
            val infoA = doc.primitives.objectInfo(meshA, "Cube A")
            val meshB = doc.primitives.cube(size = 2f)
            val infoB = doc.primitives.objectInfo(meshB, "Cube B")
            doc.state = doc.state
                .withAddedObject(infoA, select = true)
                .withAddedObject(infoB, select = false)
            drainScope(scope)
            block(doc, meshA, meshB, scope)
            drainScope(scope)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun readOverlayCounts(doc: Ditto3dDocument, meshId: Long): SubSelectionCounts = doc.actor.runOnKernel { scene ->
        countSubSelection(scene.views.syncEditOverlay(meshId))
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
