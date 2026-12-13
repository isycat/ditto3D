package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectConvertMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.convertSelection
import com.isycat.ditto3d.kernel.selectShortestPath
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.viewport.toSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Ditto3dRound6UxTest {
    @Test
    fun selectionDomainConversionMatchesBlenderHomogeneousRules() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2f)
            scene.setMode(cubeId, MeshMode.Edit)
            // Select face 0 (a quad on the cube), convert Face -> Vertex -> Face -> Edge.
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 0, true)
            val vertCount = scene.edit.convertSelection(cubeId, SelectionDomain.Face, SelectionDomain.Vertex, SelectConvertMode.Contract)
            assertEquals(4, vertCount, "1 selected quad face must convert to 4 vertices")
            scene.edit.clearSelection(cubeId, SelectionDomain.Face)

            // Converting those 4 vertices back to Face must recover exactly that 1 quad face.
            val faceCount = scene.edit.convertSelection(cubeId, SelectionDomain.Vertex, SelectionDomain.Face, SelectConvertMode.Contract)
            assertEquals(1, faceCount, "4 corner vertices of 1 quad must convert back to 1 face")
            scene.edit.clearSelection(cubeId, SelectionDomain.Vertex)

            // Converting 1 quad face to Edge must select its 4 boundary edges.
            val edgeCount = scene.edit.convertSelection(cubeId, SelectionDomain.Face, SelectionDomain.Edge, SelectConvertMode.Contract)
            assertEquals(4, edgeCount, "1 quad face must convert to 4 edges")
            scene.edit.clearSelection(cubeId, SelectionDomain.Face)

            val ov = scene.views.syncEditOverlay(cubeId)
            val counts = countSubSelection(ov)
            assertEquals(0, counts.vertices)
            assertEquals(4, counts.edges)
            assertEquals(0, counts.faces)
        }
    }

    @Test
    fun shortestPathChainSelectionWorksAcrossVertexEdgeAndFace() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(size = 2f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            scene.setMode(meshId, MeshMode.Edit)

            val vPath = scene.edit.selectShortestPath(meshId, SelectionDomain.Vertex, 0, 10)
            assertTrue(vPath >= 2, "Vertex shortest path must select at least endpoints, got $vPath")

            val ePath = scene.edit.selectShortestPath(meshId, SelectionDomain.Edge, 0, 12)
            assertTrue(ePath >= 2, "Edge shortest path must select at least endpoints, got $ePath")

            val fPath = scene.edit.selectShortestPath(meshId, SelectionDomain.Face, 0, 15)
            assertTrue(fPath >= 2, "Face shortest path must select at least endpoints, got $fPath")
        }
    }

    @Test
    fun selectedFaceCentroidMatchesFacePositionOnCube() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2f)
            scene.setMode(cubeId, MeshMode.Edit)
            scene.edit.setSelected(cubeId, SelectionDomain.Face, 0, true)

            val ov = scene.views.syncEditOverlay(cubeId)
            val rv = scene.views.syncRenderView(cubeId)
            val t2f = scene.surface.triToFace(cubeId)
            val centroid = computeSubSelectionCentroid(EditContext.Face, ov, rv, t2f.triToFace, t2f.count)
            assertTrue(centroid != null && centroid.length() > 0.9f, "Selected face centroid must lie on face, got $centroid")
        }
    }

    @Test
    fun uvOverlaySelectionMatches3dFaceSelectionAndSurvivesEditPromotion() {
        DittoScene.open().use { scene ->
            val meshId = scene.primitives.createCube(size = 2f)
            scene.edit.subdivideCatmullClark(meshId, levels = 2)
            scene.uv.smartProject(meshId, angleLimitRad = 1.0f, margin = 0.02f)

            // Promoting to Edit mode on a quad mesh must NOT truncate Corner UV0 or lose UV selection sync!
            scene.setMode(meshId, MeshMode.Edit)
            scene.edit.clearSelection(meshId, SelectionDomain.Vertex)
            scene.edit.clearSelection(meshId, SelectionDomain.Edge)
            scene.edit.clearSelection(meshId, SelectionDomain.Face)
            scene.edit.setSelected(meshId, SelectionDomain.Face, 0, true)

            val uvSnap = scene.surface.syncUvOverlay(meshId).toSnapshot()
            assertTrue(uvSnap.edgeCount > 0, "UV overlay must have edges after smart project + Edit promotion")
            var selEdges = 0
            for (i in 0 until uvSnap.edgeCount) {
                if ((uvSnap.edgeFlags[i].toInt() and EditOverlayView.EDGE_SELECTED_BIT) != 0) selEdges++
            }
            assertEquals(4, selEdges, "1 selected 3D quad face must highlight exactly 4 UV edges in 2D (not all or none)")
        }
    }

    @Test
    fun localDyntopoPreservesUntouchedQuadsOnQuadSphere() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createCube(size = 2f)
            scene.edit.subdivideCatmullClark(id, levels = 3)
            scene.setMode(id, MeshMode.Sculpt)
            // Refine only a small local sphere around one corner; the rest of the quad sphere must stay quads!
            scene.sculpt.dyntopoRefine(id, DabPoint(1f, 0f, 0f, 1f, 0f, 0f), radius = 0.25f, detailSize = 0.05f)
            scene.setMode(id, MeshMode.Edit)
            val srv = scene.surface.syncSurfaceRenderView(id)
            val t2f = scene.surface.triToFace(id)
            // If untouched quads survived, face count (max face ID + 1) must be significantly less than triCount!
            val uniqueFaces = HashSet<Int>()
            for (t in 0 until t2f.count) {
                uniqueFaces.add(t2f.triToFace.get(java.lang.foreign.ValueLayout.JAVA_INT, t.toLong() * 4L))
            }
            assertTrue(
                uniqueFaces.size < srv.triCount,
                "Local Dyntopo must preserve untouched quads (${uniqueFaces.size} faces vs ${srv.triCount} tris)",
            )
        }
    }
}
