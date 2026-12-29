package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.Ditto3dKeys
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
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.ui.MenuItem
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Ditto3dContextMenuTest {
    @Test
    fun vertexModeWithThreeSelectedVertsPromotesPlaneAndExcludesOtherDomains() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Vertex, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(vertices = 3)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Plane", labels[0])
        assertTrue("Make face" in labels)
        assertTrue("Connect vertices" in labels)
        assertTrue("Bevel vertices" in labels)
        assertTrue("Select" in labels)
        for (forbidden in listOf("Extrude", "Inset", "Inset faces", "Boolean", "Edge", "Face", "Add")) {
            assertFalse(forbidden in labels, "Vertex menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(vertices = 5)
        assertEquals("Plane", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.subSelectionCounts = SubSelectionCounts(vertices = 1)
        assertEquals("Point", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])
    }

    @Test
    fun vertexModeWithTwoSelectedVertsPromotesLineFromTwoPoints() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Vertex, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(vertices = 2)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Line / ray", labels[0])
        assertTrue("Connect vertices" in labels)
    }

    @Test
    fun edgeModePromotesConstructionAndExcludesVertexAndFaceOps() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Edge, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(edges = 1)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Line / ray", labels[0])
        assertTrue("Bevel edges" in labels)
        assertTrue("Loop cut" in labels)
        assertTrue("Edge slide" in labels)
        for (forbidden in listOf("Vertex", "Face", "Inset", "Inset faces", "Extrude", "Boolean", "Add")) {
            assertFalse(forbidden in labels, "Edge menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(edges = 2)
        val multiLabels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Plane", multiLabels[0])
        assertTrue("Bridge edge loops" in multiLabels)
        assertTrue("Make face" in multiLabels)
    }

    @Test
    fun faceModePutsFaceActionsAtTopAndExcludesVertexEdgeAndBoolean() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Face, listOf(mesh), setOf(mesh.id), mesh.id)
        doc.subSelectionCounts = SubSelectionCounts(faces = 1)

        val labels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals(listOf("Extrude", "Inset faces", "Bevel", "Plane"), labels.take(4))
        assertTrue("Flip normals" in labels)
        assertTrue("Convert faces" in labels)
        for (forbidden in listOf("Vertex", "Edge", "Boolean", "Add")) {
            assertFalse(forbidden in labels, "Face menu must exclude '$forbidden' (got=$labels)")
        }

        doc.subSelectionCounts = SubSelectionCounts(faces = 2)
        assertEquals("Plane", Ditto3dContextMenu.meshEditMenu(doc).labels()[3])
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
        val excluded = listOf(
            "Shading",
            "Normals",
            "Origin & transform",
            "Clean up",
            "Topology",
            "Remesh and subdivision",
            "Vertex",
            "Edge",
            "Face",
        )
        for (forbidden in excluded) {
            assertFalse(forbidden in labels, "Plane-only object menu must exclude '$forbidden' (got=$labels)")
        }
        assertFalse(Ditto3dMeshMenus.shadingSubmenu(doc).enabled)
        assertFalse(Ditto3dSculptMenus.sculptMaskMenu(doc).enabled)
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
        assertEquals("Line / ray", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.state = meshEditState(EditContext.Object, listOf(planeA, line), setOf(planeA.id, line.id), planeA.id)
        assertEquals("Point", Ditto3dContextMenu.meshEditMenu(doc).labels()[0])

        doc.state = meshEditState(EditContext.Object, listOf(meshA, meshB), setOf(meshA.id, meshB.id), meshA.id)
        val meshLabels = Ditto3dContextMenu.meshEditMenu(doc).labels()
        assertEquals("Boolean", meshLabels[0])
        assertTrue("Shading" in meshLabels)
        assertTrue("Normals" in meshLabels)
        assertTrue("Origin & transform" in meshLabels)
        assertTrue("Clean up" in meshLabels)
        assertTrue("Topology" in meshLabels)
        assertTrue("Remesh and subdivision" in meshLabels)
        for (forbidden in listOf("Vertex", "Edge", "Face")) {
            assertFalse(forbidden in meshLabels, "Object menu must exclude '$forbidden' (got=$meshLabels)")
        }
    }

    @Test
    fun allFourModesIncludeMeshSubmenusWithNonEmptyChildrenAndNormalsShortcut() = withTestDoc { doc ->
        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        val requiredSubmenus = listOf("Normals", "Shading", "Clean up", "Topology", "Remesh and subdivision")
        val modes = listOf(EditContext.Vertex, EditContext.Edge, EditContext.Face, EditContext.Object)

        for (mode in modes) {
            doc.state = meshEditState(mode, listOf(mesh), setOf(mesh.id), mesh.id)
            doc.subSelectionCounts = SubSelectionCounts(vertices = 1, edges = 1, faces = 1)

            val menu = Ditto3dContextMenu.meshEditMenu(doc)
            for (submenuLabel in requiredSubmenus) {
                val matches = menu.filter { it.label == submenuLabel }
                assertEquals(
                    1,
                    matches.size,
                    "Expected '$submenuLabel' exactly once in $mode right-click menu (got=${menu.labels()})",
                )
                assertFalse(
                    matches.single().children.isNullOrEmpty(),
                    "Expected '$submenuLabel' submenu in $mode to have non-empty children",
                )
            }
            val normalsItem = menu.single { it.label == "Normals" }
            assertEquals("N", normalsItem.shortcut, "Normals submenu in $mode must display the N shortcut hint")
        }
    }

    @Test
    fun openNormalsMenuKeyIsRegisteredOnNWithoutConflictsAndOpensCursorPopup() = withTestDoc { doc ->
        val decl = Ditto3dKeys.openNormalsMenu
        assertTrue(decl in Ditto3dKeys.declarations, "openNormalsMenu must be registered in Ditto3dKeys.declarations")
        assertEquals("ditto3d.edit.open_normals_menu", decl.id)
        assertEquals(Ditto3dKeys.editContext, decl.context)
        assertEquals(listOf(KeyChord(KeyCodes.N)), decl.defaults)

        val sharedContextDecls = Ditto3dKeys.declarations.filter {
            it.context == Ditto3dKeys.editContext || it.context == Ditto3dKeys.viewportContext
        }
        val allChords = sharedContextDecls.flatMap { d -> d.defaults.map { it to d.id } }
        val duplicates = allChords.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertTrue(duplicates.isEmpty(), "Duplicate key chords in edit/viewport contexts: $duplicates")

        val mesh = SceneObjectInfo(id = 1L, name = "Cube", kind = SceneObjectKind.Mesh)
        doc.state = meshEditState(EditContext.Face, listOf(mesh), setOf(mesh.id), mesh.id)
        val normalsAction = doc.keyActions.singleOrNull { it.id == decl.id }
        assertNotNull(normalsAction, "MeshEdit keyActions must include openNormalsMenu")

        normalsAction.run()
        val popup = doc.cursorPopupMenu
        assertNotNull(popup, "Triggering openNormalsMenu must populate cursorPopupMenu")
        assertTrue("Flip normals" in popup.labels(), "Normals cursor popup must contain normals actions (got=${popup.labels()})")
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

    /** The objects are in the document alone. Its work in the background is off, as that would ask the kernel for them. */
    private inline fun withTestDoc(block: (Ditto3dDocument) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = createTestDocument(scope)
        scope.cancel()
        try {
            block(doc)
        } finally {
            doc.close()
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
