package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import toolkit.ui.MenuItem
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ditto3dContextMenuTest {
    @Test
    fun vertexModeWithThreeSelectedVertsPromotesPlaneAndExcludesOtherDomains() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Vertex, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(vertices = 3)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Plane from 3 Points", labels[0])
        assertTrue("Make Face" in labels)
        assertTrue("Connect Vertices" in labels)
        assertTrue("Bevel Vertices" in labels)
        assertTrue("Select" in labels)
        for (forbidden in listOf("Extrude", "Inset", "Inset Faces", "Boolean", "Edge", "Face", "Add")) {
            assertFalse(forbidden in labels, "Vertex menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(vertices = 5)
        assertEquals("Plane from 5 Points", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.subSelectionCounts = SubSelectionCounts(vertices = 1)
        assertEquals("Point from Vertex", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])
    }

    @Test
    fun vertexModeWithTwoSelectedVertsPromotesLineFromTwoPoints() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Vertex, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(vertices = 2)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Line from 2 Points", labels[0])
        assertTrue("Connect Vertices" in labels)
    }

    @Test
    fun edgeModePromotesConstructionAndExcludesVertexAndFaceOps() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Edge, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(edges = 1)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Line from Edge", labels[0])
        assertTrue("Bevel Edges" in labels)
        assertTrue("Loop Cut" in labels)
        assertTrue("Edge Slide" in labels)
        for (forbidden in listOf("Vertex", "Face", "Inset", "Inset Faces", "Extrude", "Boolean", "Add")) {
            assertFalse(forbidden in labels, "Edge menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(edges = 2)
        val multiLabels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Plane from Edges", multiLabels[0])
        assertTrue("Bridge Edge Loops" in multiLabels)
        assertTrue("Make Face" in multiLabels)
    }

    @Test
    fun faceModePutsFaceActionsAtTopAndExcludesVertexEdgeAndBoolean() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Face, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(faces = 1)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals(listOf("Extrude", "Inset Faces", "Bevel", "Plane from Face"), labels.take(4))
        assertTrue("Flip Normals" in labels)
        assertTrue("Convert Faces" in labels)
        for (forbidden in listOf("Vertex", "Edge", "Boolean", "Add")) {
            assertFalse(forbidden in labels, "Face menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(faces = 2)
        assertEquals("Plane from Faces", Ditto3dContextMenu.meshEditMenu(doc).labels()[3])
    }

    @Test
    fun objectModeWithOnlyConstructionPlaneExcludesMeshMenus() = withTestDoc { doc ->
        val plane = SceneObjectInfo(
            id = 10L,
            name = "Plane XY 1",
            kind = SceneObjectKind.ConstructionPlane,
            construction = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z),
        )
        doc.state = meshEditState(EditContext.Object, listOf(plane), setOf(plane.id), plane.id)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertTrue("Duplicate" in labels)
        assertTrue("Copy" in labels)
        assertTrue("Add" in labels)
        for (forbidden in listOf("Shading", "Normals", "Origin & Transform", "Clean Up", "Vertex", "Edge", "Face")) {
            assertFalse(forbidden in labels, "Plane-only object menu must exclude '$forbidden' (got=$labels)")
        }
        assertFalse(Ditto3dMeshMenus.shadingSubmenu(doc).enabled)
        assertFalse(Ditto3dModeMenus.sculptMaskMenu(doc).enabled)
    }

    @Test
    fun objectModePromotesIntersectionsAndBooleanForMatchingSelection() = withTestDoc { doc ->
        val planeA = SceneObjectInfo(
            id = 1L,
            name = "Plane A",
            kind = SceneObjectKind.ConstructionPlane,
            construction = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z),
        )
        val planeB = SceneObjectInfo(
            id = 2L,
            name = "Plane B",
            kind = SceneObjectKind.ConstructionPlane,
            construction = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_X),
        )
        val line = SceneObjectInfo(
            id = 3L,
            name = "Line X",
            kind = SceneObjectKind.ConstructionLine,
            construction = ConstructionData.Line(Vec3.ZERO, Vec3.UNIT_X),
        )
        val meshA = SceneObjectInfo(id = 4L, name = "Cube A", kind = SceneObjectKind.Mesh)
        val meshB = SceneObjectInfo(id = 5L, name = "Cube B", kind = SceneObjectKind.Mesh)

        doc.state = meshEditState(EditContext.Object, listOf(planeA, planeB), setOf(planeA.id, planeB.id), planeA.id)
        assertEquals("Line from Plane Intersection", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.state = meshEditState(EditContext.Object, listOf(planeA, line), setOf(planeA.id, line.id), planeA.id)
        assertEquals("Point from Line & Plane", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.state = meshEditState(EditContext.Object, listOf(meshA, meshB), setOf(meshA.id, meshB.id), meshA.id)
        val meshLabels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Boolean", meshLabels[0])
        assertTrue("Shading" in meshLabels)
        assertTrue("Normals" in meshLabels)
        assertTrue("Origin & Transform" in meshLabels)
        assertTrue("Clean Up" in meshLabels)
        for (forbidden in listOf("Vertex", "Edge", "Face")) {
            assertFalse(forbidden in meshLabels, "Object menu must exclude '$forbidden' (got=$meshLabels)")
        }
    }

    private fun meshEditState(
        context: EditContext,
        objects: List<SceneObjectInfo>,
        selectedIds: Set<Long>,
        activeId: Long?,
    ): SceneDocumentState = SceneDocumentState(
        macroMode = MacroMode.Model,
        toolMode = ModelToolMode.MeshEdit,
        editContext = context,
        objectsById = objects.associateBy { it.id },
        order = objects.map { it.id },
        selectedIds = selectedIds,
        activeObjectId = activeId,
    )

    private fun List<MenuItem>.labels(): List<String> = filter { it != MenuItem.SEPARATOR }.mapNotNull { it.label }

    private inline fun withTestDoc(block: (Ditto3dDocument) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        try {
            block(doc)
        } finally {
            doc.close()
            scope.cancel()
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
