package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Axis
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The invisible marks round a value in a translated text. */
private val ISOLATION_MARKS = '\u2066'..'\u2069'

class ConstructionToolTest {
    @Test fun withNothingPickedThePanelAsksAndMakesAFixedOne() = scene {
        ConstructionTool.start(doc, ConstructionKind.Plane)
        settle()
        val tool = assertNotNull(doc.constructionTool)
        assertEquals(ConstructionToolState(ConstructionKind.Plane, Axis.X, fromSelection = false), tool)
        assertNotNull(doc.oneOffPanel())
        doc.constructionTool = tool.copy(axis = Axis.Z)
        ConstructionTool.apply(doc)
        settle()
        assertNull(doc.constructionTool)
        val plane = assertNotNull(doc.state.activeObject())
        assertEquals("Plane 1", plane.name)
        assertEquals(Vec3.UNIT_Z, assertIs<ConstructionData.Plane>(plane.construction).normal)
        assertEquals("Added Plane 1", doc.announcement?.text?.filter { it !in ISOLATION_MARKS })
    }

    @Test fun aPickedFaceMakesThePlaneAtOnce() = scene {
        pick(EditContext.Face, 0)
        ConstructionTool.start(doc, ConstructionKind.Plane)
        settle()
        assertNull(doc.constructionTool)
        assertEquals(SceneObjectKind.ConstructionPlane, doc.state.activeObject()?.kind)
    }

    @Test fun oneVertexIsTooLittleForAPlaneAndEnterSaysSo() = scene {
        pick(EditContext.Vertex, 0)
        ConstructionTool.start(doc, ConstructionKind.Plane)
        settle()
        doc.constructionTool = assertNotNull(doc.constructionTool).copy(fromSelection = true)
        val objects = doc.state.order
        ConstructionTool.apply(doc)
        settle()
        assertNotNull(doc.constructionTool)
        assertEquals(objects, doc.state.order)
        assertEquals("Plane needs: Face, 2 edges, 3 points", doc.announcement?.text?.filter { it !in ISOLATION_MARKS })
    }

    @Test fun whileItWaitsAClickPicksAndOneBesideTheMeshDoesNothing() = scene {
        ConstructionTool.start(doc, ConstructionKind.Plane)
        settle()
        val waiting = doc.constructionTool
        doc.interaction.onPrimaryClick(0.001f, 0.001f, shift = false, ctrl = false)
        settle()
        assertEquals(waiting, doc.constructionTool)
        assertTrue(meshId in doc.state.selectedIds)

        doc.interaction.onPrimaryClick(0.5f, 0.5f, shift = false, ctrl = false)
        settle()
        assertEquals(EditContext.Face, doc.state.editContext)
        assertEquals(true, doc.constructionTool?.fromSelection)
        ConstructionTool.apply(doc)
        settle()
        assertIs<ConstructionData.Plane>(doc.state.activeObject()?.construction)
    }

    @Test fun choosingItAgainOrAnotherToolPutsItAway() = scene {
        ConstructionTool.start(doc, ConstructionKind.Line)
        settle()
        ConstructionTool.start(doc, ConstructionKind.Line)
        settle()
        assertNull(doc.constructionTool)
        for (other in listOf({ Ditto3dMeasureTool.toggle(doc) }, { doc.openActionTool(ActionToolKind.Mirror) })) {
            ConstructionTool.start(doc, ConstructionKind.Line)
            settle()
            assertEquals(ConstructionKind.Line, doc.constructionTool?.kind)
            other()
            assertNull(doc.constructionTool)
        }
    }

    @Test fun twoPlanesMakeALineAndALineWithAPlaneAPoint() = scene {
        Ditto3dConstructionOps.add(doc, ConstructionKind.Plane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_X))
        val first = assertNotNull(doc.state.activeObjectId)
        Ditto3dConstructionOps.add(doc, ConstructionKind.Plane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Y))
        val second = assertNotNull(doc.state.activeObjectId)
        doc.state = doc.state.withSelection(setOf(first, second), activeId = second)
        ConstructionTool.start(doc, ConstructionKind.Line)
        settle()
        val line = assertNotNull(doc.state.activeObject())
        assertIs<ConstructionData.Line>(line.construction)

        Ditto3dConstructionOps.add(doc, ConstructionKind.Plane, ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z))
        val across = assertNotNull(doc.state.activeObjectId)
        doc.state = doc.state.withSelection(setOf(line.id, across), activeId = across)
        ConstructionTool.start(doc, ConstructionKind.Point)
        settle()
        assertIs<ConstructionData.Point>(doc.state.activeObject()?.construction)
    }

    private fun scene(block: suspend ArtistScene.() -> Unit) = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.studio.setToolMode(com.isycat.ditto3d.core.ModelToolMode.MeshEdit)
        settle()
        block()
    }

    private suspend fun ArtistScene.pick(context: EditContext, index: Int) {
        doc.view.setEditContext(context)
        settle()
        val domain = if (context == EditContext.Face) SelectionDomain.Face else SelectionDomain.Vertex
        doc.primitives.setMode(meshId, MeshMode.Edit)
        doc.input.setSelected(meshId, domain, index, true)
        doc.enforceKernelSelectionInvariant()
        settle()
    }
}
