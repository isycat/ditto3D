package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.childrenOf
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.PenPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Moving, copying and locking objects, and the objects that node graphs make. */
class ObjectEditsTest {
    @Test fun aDragInAFieldEndsAtItsLastValue() = withCube { cube ->
        for (step in 1..5) scaleActiveTo(1f, 1f + step / 10f, 1f)
        awaitIdle()
        assertClose(Vec3(2f, 3f, 2f), size(cube))
        assertClose(Vec3(1f, 1.5f, 1f), state.objectById(cube)!!.scale)

        for (step in 1..5) translateActiveTo(step.toFloat(), 0f, 0f)
        awaitIdle()
        assertClose(Vec3(5f, 0f, 0f), state.objectById(cube)!!.location)

        // A quarter turn about X swaps Y and Z. The steps before it would add up to far more.
        for (step in 1..9) rotateActiveTo(step * 10f, 0f, 0f)
        awaitIdle()
        assertClose(Vec3(2f, 2f, 3f), size(cube))
    }

    @Test fun aCopyHasTheModifiersOfItsOriginal() = withCube { cube ->
        addObjectModifier(cube, ObjectModifierKind.Subdivision)
        awaitIdle()
        duplicateActive()
        awaitIdle()
        val copy = checkNotNull(state.activeObjectId)
        assertNotEquals(cube, copy)
        assertEquals(state.objectById(cube)!!.triangleCount, state.objectById(copy)!!.triangleCount)
        val inherited = objectModifiers.getValue(copy).single()
        assertNotEquals(objectModifiers.getValue(cube).single().uid, inherited.uid)

        removeObjectModifier(copy, inherited.uid)
        awaitIdle()
        assertEquals(CUBE_TRIANGLES, state.objectById(copy)!!.triangleCount)
        assertNotEquals(CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)
    }

    @Test fun aCopyOfAGroupHasCopiesOfAllThatIsInIt() = withCube { cube ->
        Ditto3dHierarchyOps.groupSelected(this)
        val group = checkNotNull(state.activeObjectId)
        val rig = Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        repeat(2) {
            studio.addSkeletonBone()
            awaitIdle()
        }
        poseBoneEuler(1, 0f, 0f, 30f)
        awaitIdle()
        addConstruction()
        val before = state
        selectObject(group)
        duplicateActive()
        awaitIdle()

        val copy = checkNotNull(state.activeObjectId)
        assertEquals(SceneObjectKind.Group, state.objectById(copy)!!.kind)
        assertEquals(setOf(copy), state.selectedIds)
        val copies = state.childrenOf(copy).map { state.objectById(it)!! }
        assertEquals(state.childrenOf(group).map { state.objectById(it)!!.kind }, copies.map { it.kind })
        val cubeCopy = copies.single { it.isMesh }.id
        val rigCopy = copies.single { it.kind == SceneObjectKind.Skeleton }.id
        assertEquals(listOf(cubeCopy), state.skeletonBoundMeshIds(rigCopy))
        assertEquals(bonesBySkeletonId.getValue(rig), bonesBySkeletonId.getValue(rigCopy))
        assertEquals(platform.skeletons.worldBones(rig), platform.skeletons.worldBones(rigCopy))
        assertEquals(30f, bonePoses.of(rigCopy, 1).rollDeg)
        assertTrue(cube in state.objectsById)

        undo.undo()
        awaitIdle()
        assertEquals(before.objectsById.keys, state.objectsById.keys)
        assertNull(bonesBySkeletonId[rigCopy])
        undo.redo()
        awaitIdle()
        assertEquals(2, platform.skeletons.worldBones(rigCopy).size)
    }

    @Test fun constructionObjectsCanBeCopiedMoreThanOnce() = withCube {
        val plane = addConstruction()
        repeat(2) {
            selectObject(plane)
            duplicateActive()
            awaitIdle()
        }
        val planes = state.objectsById.values.filter { it.kind == SceneObjectKind.ConstructionPlane }
        assertEquals(3, planes.map { it.id }.toSet().size)
        assertEquals(1, planes.map { it.construction }.toSet().size)
    }

    @Test fun aCopyHasThePaintOfItsOriginal() = ArtistScene.paint({ it.primitives.sphere() }) {
        stroke(line(PenPoint(450f, 500f, 1f), PenPoint(550f, 500f, 1f), 8))
        val spot = checkNotNull(surfaceAt(500f, 500f))
        assertTrue(redOn(spot) > 0.5f)
        doc.duplicateActive()
        settle()
        val copy = checkNotNull(doc.state.activeObjectId)
        assertNotEquals(meshId, copy)
        assertClose(colorAt(spot), colorAt(spot, copy))
    }

    @Test fun oneStepOfASliderMakesOneObject() = withCube { cube ->
        val noise = geoGraphState.nodes.last()
        repeat(3) { setting -> updateGeoNodeParam(noise.id, setting, 0.5f) }
        awaitIdle()
        assertEquals(2, state.objectsById.size)
        val made = state.objectsById.keys.single { it != cube }
        assertEquals(made, geoGraphState.targetMeshId)
        // One step, or several on a machine so slow that the settings came far apart.
        while (undo.canUndo) {
            undo.undo()
            awaitIdle()
        }
        assertEquals(setOf(cube), state.objectsById.keys)
    }

    @Test fun theNumberBesideAHandleIsTheWholeWay() = withCube { cube ->
        state = state.copy(gizmoMode = GizmoMode.Move)
        assertTrue(openTransformField(GizmoPartId.AxisZ))
        applyTransformField(3f)
        applyTransformField(1f)
        awaitIdle()
        assertClose(Vec3(0f, 0f, 1f), state.objectById(cube)!!.location)

        state = state.copy(gizmoMode = GizmoMode.Scale)
        assertNull(shownTransformField())
        assertTrue(openTransformField())
        applyTransformField(2f)
        applyTransformField(1.5f)
        awaitIdle()
        assertClose(Vec3(3f, 3f, 3f), size(cube))
    }

    @Test fun aDragSaysItsChangeWithSignAndUnit() {
        val length = SceneLength.of(LengthUnit.Centimeters)
        assertEquals("+12 cm", length.change(0.12f))
        assertEquals("X +12 cm · Z -3 cm", length.change(Vec3(0.12f, 0f, -0.03f)))
        assertEquals("0 cm", length.change(Vec3.ZERO))
        assertEquals("-35°", angleChange(-35f))
    }

    @Test fun nothingMovesOrDeletesALockedMesh() = withCube { cube ->
        toggleLock(cube)
        awaitIdle()
        val before = state.objectById(cube)
        val steps = undo.history.size
        for (mode in listOf(GizmoMode.Move, GizmoMode.Rotate, GizmoMode.Scale)) {
            state = state.copy(gizmoMode = mode)
            assertNull(activeGizmoOrigin())
            assertFalse(openTransformField(GizmoPartId.AxisX))
        }
        translateActiveTo(3f, 0f, 0f)
        rotateActiveTo(30f, 0f, 0f)
        scaleActiveTo(2f, 2f, 2f)
        actions.deleteInContext()
        awaitIdle()
        state = state.copy(editContext = EditContext.Face)
        awaitIdle()
        primitives.selectAll(cube, SelectionDomain.Face)
        actions.deleteInContext()
        awaitIdle()
        assertEquals(before, state.objectById(cube))
        assertEquals(steps, undo.history.size)
    }

    @Test fun objectsWithoutAMeshStayWhereTheyAre() = withCube { cube ->
        state = state.withUpdatedObject(cube) { it.copy(location = Vec3(4f, 0f, 0f)) }
        val plane = addConstruction()
        state = state.withUpdatedObject(plane) { it.copy(location = Vec3(1f, 2f, 3f)) }.copy(gizmoMode = GizmoMode.Move)
        assertNull(activeGizmoOrigin())
        assertFalse(openTransformField(GizmoPartId.AxisX))
        translateActiveTo(0f, 0f, 0f)
        refreshGeometryAfterEdit(plane)
        awaitIdle()
        assertEquals(Vec3(1f, 2f, 3f), state.objectById(plane)!!.location)
    }

    private suspend fun Ditto3dDocument.addConstruction(): Long {
        val data = com.isycat.ditto3d.core.ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z)
        Ditto3dConstructionOps.add(this, ConstructionKind.Plane, data)
        awaitIdle()
        return checkNotNull(state.activeObjectId)
    }

    private fun Ditto3dDocument.size(mesh: Long): Vec3 = state.objectById(mesh)!!.bounds.let { it.max - it.min }

    private fun assertClose(expected: Vec3, actual: Vec3) = assertTrue((expected - actual).length() < 1e-3f, "$expected, but $actual")

    private fun withCube(work: suspend Ditto3dDocument.(Long) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = documentWithCube(scope)
        try {
            doc.awaitIdle()
            doc.work(checkNotNull(doc.state.activeObjectId))
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val CUBE_TRIANGLES = 12
    }
}
