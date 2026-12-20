package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SelectionInvariantTest {
    private fun mesh(id: Long, name: String = "Mesh $id"): SceneObjectInfo =
        SceneObjectInfo(id = id, name = name, kind = SceneObjectKind.Mesh)

    private fun plane(id: Long, name: String = "Plane $id"): SceneObjectInfo = SceneObjectInfo(
        id = id,
        name = name,
        kind = SceneObjectKind.ConstructionPlane,
        construction = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Y),
    )

    @Test
    fun addingAndSelectingConstructionPlaneInVertexModeDemotesToObjectMode() {
        val state = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withEditContext(EditContext.Vertex)
        assertEquals(EditContext.Vertex, state.editContext)
        assertTrue(state.canSubEdit)
        assertTrue(state.isInMeshSubEdit)

        val afterPlane = state.withAddedObject(plane(2L), select = true)
        assertEquals(setOf(2L), afterPlane.selectedIds)
        assertEquals(2L, afterPlane.activeObjectId)
        assertEquals(EditContext.Object, afterPlane.editContext)
        assertFalse(afterPlane.canSubEdit)
        assertFalse(afterPlane.isInMeshSubEdit)
    }

    @Test
    fun addingAndSelectingNewMeshPrimitiveInFaceModeDemotesToObjectMode() {
        val state = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withEditContext(EditContext.Face)
        assertEquals(EditContext.Face, state.editContext)
        assertTrue(state.isInMeshSubEdit)

        val afterSecondMesh = state.withAddedObject(mesh(2L, "Sphere"), select = true)
        assertEquals(setOf(2L), afterSecondMesh.selectedIds)
        assertEquals(2L, afterSecondMesh.activeObjectId)
        assertEquals(EditContext.Object, afterSecondMesh.editContext)
        assertTrue(afterSecondMesh.canSubEdit)
        assertFalse(afterSecondMesh.isInMeshSubEdit)
    }

    @Test
    fun withSelectionSelectingNonMeshDemotesSubElementContextToObject() {
        val state = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withAddedObject(plane(2L), select = false)
            .withEditContext(EditContext.Edge)
        assertEquals(EditContext.Edge, state.editContext)

        val onPlane = state.withSelection(setOf(2L), activeId = 2L)
        assertEquals(setOf(2L), onPlane.selectedIds)
        assertEquals(2L, onPlane.activeObjectId)
        assertEquals(EditContext.Object, onPlane.editContext)
        assertFalse(onPlane.isInMeshSubEdit)

        val onMixedPlaneActive = state.withSelection(setOf(1L, 2L), activeId = 2L)
        assertEquals(2L, onMixedPlaneActive.activeObjectId)
        assertEquals(EditContext.Object, onMixedPlaneActive.editContext)
    }

    @Test
    fun withEditContextIgnoresSubElementModesWithoutActiveMesh() {
        val empty = SceneDocumentState(editContext = EditContext.Object)
        assertEquals(EditContext.Object, empty.withEditContext(EditContext.Vertex).editContext)
        assertEquals(EditContext.Object, empty.withEditContext(EditContext.Edge).editContext)
        assertEquals(EditContext.Object, empty.withEditContext(EditContext.Face).editContext)

        val withPlane = SceneDocumentState(editContext = EditContext.Object)
            .withAddedObject(plane(10L), select = true)
        assertEquals(EditContext.Object, withPlane.withEditContext(EditContext.Vertex).editContext)
        assertEquals(EditContext.Object, withPlane.withEditContext(EditContext.Edge).editContext)
        assertEquals(EditContext.Object, withPlane.withEditContext(EditContext.Face).editContext)
        assertFalse(withPlane.canSubEdit)
    }

    @Test
    fun withRemovedObjectCleansIsolationSelectionAndDemotesSubEditWhenNoMeshRemains() {
        val state = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withAddedObject(plane(2L), select = false)
            .withSelection(setOf(1L, 2L), activeId = 1L)
            .withEditContext(EditContext.Vertex)
            .copy(isolatedIds = setOf(1L, 2L))

        val afterDeleteMesh = state.withRemovedObject(1L)
        assertEquals(setOf(2L), afterDeleteMesh.selectedIds)
        assertEquals(2L, afterDeleteMesh.activeObjectId)
        assertEquals(setOf(2L), afterDeleteMesh.isolatedIds)
        assertEquals(EditContext.Object, afterDeleteMesh.editContext)
        assertFalse(afterDeleteMesh.isInMeshSubEdit)

        val afterDeletePlane = afterDeleteMesh.withRemovedObject(2L)
        assertTrue(afterDeletePlane.selectedIds.isEmpty())
        assertNull(afterDeletePlane.activeObjectId)
        assertTrue(afterDeletePlane.isolatedIds.isEmpty())
        assertEquals(EditContext.Object, afterDeletePlane.editContext)
    }

    @Test
    fun selectionHistoryBackAndForwardStripDeletedIdsAndNormalizeEditContext() {
        val base = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withAddedObject(plane(2L), select = false)
            .withAddedObject(mesh(3L), select = false)
            .withSelection(setOf(1L), activeId = 1L)
            .withSelection(setOf(2L), activeId = 2L)
            .withSelection(setOf(3L), activeId = 3L)
            .withEditContext(EditContext.Vertex)

        val afterDeleteMesh1 = base.withRemovedObject(1L)
        assertEquals(setOf(3L), afterDeleteMesh1.selectedIds)
        assertEquals(EditContext.Vertex, afterDeleteMesh1.editContext)

        // Step back to plane 2: editContext must demote from Vertex to Object.
        val backToPlane = afterDeleteMesh1.withSelectionBack()
        assertEquals(setOf(2L), backToPlane.selectedIds)
        assertEquals(2L, backToPlane.activeObjectId)
        assertEquals(EditContext.Object, backToPlane.editContext)

        // Step back again to deleted mesh 1: deleted ID must be stripped.
        val backToDeleted = backToPlane.withSelectionBack()
        assertTrue(backToDeleted.selectedIds.isEmpty())
        assertNull(backToDeleted.activeObjectId)
        assertEquals(EditContext.Object, backToDeleted.editContext)

        // Step forward back to plane 2, then mesh 3.
        val fwdPlane = backToDeleted.withSelectionForward()
        assertEquals(setOf(2L), fwdPlane.selectedIds)
        assertEquals(2L, fwdPlane.activeObjectId)
        assertEquals(EditContext.Object, fwdPlane.editContext)

        val fwdMesh3 = fwdPlane.withSelectionForward()
        assertEquals(setOf(3L), fwdMesh3.selectedIds)
        assertEquals(3L, fwdMesh3.activeObjectId)
    }

    @Test
    fun normalizedRepairsCorruptStateAndReturnsSelfWhenAlreadyValid() {
        val valid = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withEditContext(EditContext.Vertex)
        assertSame(valid, valid.normalized())

        val corrupt = valid.copy(
            selectedIds = setOf(99L),
            activeObjectId = 99L,
            isolatedIds = setOf(1L, 99L),
            editContext = EditContext.Face,
        )
        val fixed = corrupt.normalized()
        assertTrue(fixed.selectedIds.isEmpty())
        assertNull(fixed.activeObjectId)
        assertEquals(setOf(1L), fixed.isolatedIds)
        assertEquals(EditContext.Object, fixed.editContext)
        assertSame(fixed, fixed.normalized())
    }

    @Test
    fun isSubElementAndIsInMeshSubEditRespectModeAndActiveKind() {
        assertTrue(EditContext.Vertex.isSubElement)
        assertTrue(EditContext.Edge.isSubElement)
        assertTrue(EditContext.Face.isSubElement)
        assertFalse(EditContext.Object.isSubElement)
        assertFalse(EditContext.Scene.isSubElement)
        assertFalse(EditContext.Sculpt.isSubElement)
        assertFalse(EditContext.Paint.isSubElement)
        assertFalse(EditContext.Pose.isSubElement)

        val meshVert = SceneDocumentState()
            .withAddedObject(mesh(1L))
            .withEditContext(EditContext.Vertex)
        assertTrue(meshVert.isInMeshSubEdit)
        assertFalse(meshVert.copy(toolMode = ModelToolMode.Sculpt).isInMeshSubEdit)
        assertFalse(meshVert.copy(macroMode = MacroMode.Rig).isInMeshSubEdit)
        assertTrue(meshVert.copy(macroMode = MacroMode.Uv, toolMode = ModelToolMode.Sculpt).isInMeshSubEdit)
    }
}
