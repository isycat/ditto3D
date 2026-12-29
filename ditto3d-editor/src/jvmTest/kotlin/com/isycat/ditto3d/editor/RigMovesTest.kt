package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A skeleton and the mesh that it is attached to move as one, and either alone once they are detached. */
class RigMovesTest {
    @Test fun aDragOfEitherMovesBoth() {
        for (mode in listOf(GizmoMode.Move, GizmoMode.Rotate, GizmoMode.Scale)) {
            withRig { mesh, skeleton ->
                bend(40f)
                for (dragged in listOf(mesh, skeleton)) {
                    val before = places(mesh, skeleton)
                    val steps = undo.history.size
                    drag(dragged, mode)
                    val after = places(mesh, skeleton)
                    assertTrue(before.farFrom(after) > MOVED, "$mode of $dragged moves the mesh and the bones")
                    assertEquals(steps + 1, undo.history.size, "$mode of $dragged is one step")
                    // The bones bend the mesh from where it is now.
                    platform.skeletons.editSkeleton(skeleton, "skin", mesh, 0)
                    assertNear(after, places(mesh, skeleton), "$mode of $dragged, posed again")
                    undo.undo()
                    awaitIdle()
                    assertNear(before, places(mesh, skeleton), "$mode of $dragged, undone")
                    platform.skeletons.editSkeleton(skeleton, "skin", mesh, 0)
                    assertNear(before, places(mesh, skeleton), "$mode of $dragged, undone and posed again")
                    undo.redo()
                    awaitIdle()
                    assertNear(after, places(mesh, skeleton), "$mode of $dragged, redone")
                    // Back into the view for the next one.
                    undo.undo()
                    awaitIdle()
                }
            }
        }
    }

    @Test fun theBonesAreDrawnWhereTheDragHasTakenThem() = withRig { mesh, _ ->
        val before = Ditto3dHierarchyOps.bonesOnView(this).map { it.head }
        var halfway = emptyList<Vec3>()
        drag(mesh, GizmoMode.Move) { halfway = Ditto3dHierarchyOps.bonesOnView(this).map { it.head } }
        val way = halfway.first() - before.first()
        assertTrue(way.length() > MOVED)
        assertTrue((before zip halfway).all { (from, to) -> (from + way - to).length() < NEAR })
        assertEquals(skeletonBones.map { it.head }, Ditto3dHierarchyOps.bonesOnView(this).map { it.head })
    }

    @Test fun aCancelledDragLeavesBothWhereTheyWere() = withRig { mesh, skeleton ->
        bend(25f)
        for (dragged in listOf(mesh, skeleton)) {
            val before = places(mesh, skeleton)
            val steps = undo.history.size
            drag(dragged, GizmoMode.Rotate, cancel = true)
            assertNear(before, places(mesh, skeleton), "$dragged")
            assertEquals(steps, undo.history.size)
        }
    }

    @Test fun anEditInTheMiddleOfADragEndsItForBoth() = withRig { mesh, skeleton ->
        val before = places(mesh, skeleton)
        var halfway = emptyList<Vec3>()
        drag(mesh, GizmoMode.Move) {
            halfway = Ditto3dHierarchyOps.bonesOnView(this).map { it.head }
            renameObject(mesh, "Renamed")
            history.edit("Edit", EditScope.mesh(mesh)) {}
            awaitIdle()
        }
        assertNearPoints(halfway, skeletonBones.map { it.head })
        while (undo.canUndo && before.farFrom(places(mesh, skeleton)) > NEAR) {
            undo.undo()
            awaitIdle()
        }
        assertNear(before, places(mesh, skeleton), "undone")
    }

    @Test fun numbersMoveBoth() = withRig { mesh, skeleton ->
        bend(30f)
        for (chosen in listOf(listOf(mesh), listOf(skeleton), listOf(mesh, skeleton))) {
            selectInHierarchy(chosen.toSet())
            assertEquals(chosen.toSet(), transformed.map { it.id }.toSet())
            val before = places(mesh, skeleton)
            val step = Any()
            for (x in 1..3) translateTo(transformed.map { it.id }, step) { it.copy(x = it.x + 1f) }
            rotateTo(transformed.map { it.id }, null) { it.copy(y = it.y + 90f) }
            scaleTo(transformed.map { it.id }, null) { it * 2f }
            awaitIdle()
            val after = places(mesh, skeleton)
            assertEquals(before.span() * 2f, after.span(), NEAR * 4, "$chosen")
            platform.skeletons.editSkeleton(skeleton, "skin", mesh, 0)
            assertNear(after, places(mesh, skeleton), "$chosen, posed again")
            val (m, s) = state.objectById(mesh)!! to state.objectById(skeleton)!!
            assertEquals(m.rotationDeg, s.rotationDeg)
            assertEquals(m.scale, s.scale)
            repeat(3) {
                undo.undo()
                awaitIdle()
            }
            assertNear(before, places(mesh, skeleton), "$chosen, undone")
        }
    }

    @Test fun aTypedNumberBesideTheHandleMovesBoth() = withRig { mesh, skeleton ->
        for (typed in listOf(mesh, skeleton)) {
            selectObject(typed)
            state = state.copy(gizmoMode = GizmoMode.Move)
            val before = places(mesh, skeleton)
            assertTrue(openTransformField())
            applyTransformField(2f)
            awaitIdle()
            val after = places(mesh, skeleton)
            assertNearPoints(before.all.map { it + Vec3(2f, 0f, 0f) }, after.all)
        }
    }

    @Test fun detachingIsOneClickAndOneStepBack() = withRig { mesh, skeleton ->
        for (clicked in listOf(mesh, skeleton)) {
            selectObject(clicked)
            awaitIdle()
            val attached = state.objectById(skeleton)
            val steps = undo.history.size
            assertNotNull(detachSkeletonItem(this, listOf(clicked))).action()
            awaitIdle()
            assertEquals(steps + 1, undo.history.size)
            assertNull(detachSkeletonItem(this, listOf(mesh, skeleton)), "Nothing is left to detach")
            assertEquals(listOf(mesh), rigOf(mesh).all)
            assertEquals(listOf(skeleton), rigOf(skeleton).all)
            undo.undo()
            awaitIdle()
            assertEquals(attached, state.objectById(skeleton))
            assertEquals(setOf(mesh, skeleton), rigOf(mesh).all.toSet())
        }
    }

    @Test fun eachMovesAloneOnceDetachedAndTogetherAgainWhenAttached() = withRig { mesh, skeleton ->
        detachSkeletons(listOf(skeleton))
        awaitIdle()
        for ((dragged, other) in listOf(mesh to skeleton, skeleton to mesh)) {
            val before = mapOf(mesh to shape(mesh), skeleton to bones(skeleton))
            drag(dragged, GizmoMode.Move)
            val after = mapOf(mesh to shape(mesh), skeleton to bones(skeleton))
            assertTrue((before.getValue(dragged).first() - after.getValue(dragged).first()).length() > MOVED)
            assertEquals(before.getValue(other), after.getValue(other))
        }
        // In one group they would belong together, had they not been detached.
        selectInHierarchy(setOf(mesh, skeleton))
        Ditto3dHierarchyOps.groupSelected(this)
        assertEquals(listOf(mesh), rigOf(mesh).all)
        // A pose bends no mesh that the skeleton was taken off, also not the active one.
        selectObject(mesh)
        assertEquals(emptyList(), Ditto3dHierarchyOps.boundMeshIds(this, skeleton))

        Ditto3dHierarchyOps.attachSkeletonTarget(this, skeleton, mesh)
        awaitIdle()
        assertEquals(setOf(mesh, skeleton), rigOf(mesh).all.toSet())
    }

    @Test fun aLockedPartStays() = withRig { mesh, skeleton ->
        toggleLock(mesh)
        awaitIdle()
        val before = shape(mesh)
        drag(skeleton, GizmoMode.Move)
        assertEquals(before, shape(mesh))
        selectObject(mesh)
        assertNull(activeGizmoOrigin())
    }

    @Test fun aDetachedSkeletonIsStillDetachedInItsFile() = withRig { _, skeleton ->
        detachSkeletons(listOf(skeleton))
        awaitIdle()
        val bytes = projectBytes()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val copy = emptyDocument(scope)
        try {
            assertTrue(copy.loadProjectBytes(bytes))
            copy.awaitIdle()
            assertTrue(copy.state.objectsById.values.single { it.kind == SceneObjectKind.Skeleton }.detached)
        } finally {
            copy.close()
            scope.cancel()
        }
    }

    @Test fun aClickOnABoneTakesTheMeshFirstAndThenTheSkeleton() = withRig { mesh, skeleton ->
        state = state.copy(macroMode = MacroMode.Model, toolMode = ModelToolMode.MeshEdit)
        val bone = skeletonBones.first()
        fun click() {
            val at = checkNotNull(camera.projector(VIEW, VIEW)).project((bone.head + bone.tail) * 0.5f)
            pickObjectByRay(at.x / VIEW, at.y / VIEW, shift = false, ctrl = false)
        }
        state = state.withSelection(emptySet())
        for (expected in listOf(mesh, skeleton, mesh)) {
            click()
            awaitIdle()
            assertEquals(setOf(expected), state.selectedIds)
        }
        toggleVisibility(mesh)
        awaitIdle()
        click()
        awaitIdle()
        assertEquals(setOf(skeleton), state.selectedIds)
        assertFalse(activeGizmoOrigin() == null && state.gizmoMode != GizmoMode.Select)
    }

    private class Places(val shape: List<Vec3>, val bones: List<Vec3>) {
        val all get() = shape + bones

        /** How far the part went that moved least. */
        fun farFrom(other: Places): Float = minOf(shape farthest other.shape, bones farthest other.bones)
        fun span(): Float = shape.maxOf { a -> shape.maxOf { (a - it).length() } }
        private infix fun List<Vec3>.farthest(other: List<Vec3>) = (this zip other).maxOf { (a, b) -> (a - b).length() }
    }

    private fun assertNear(expected: Places, actual: Places, what: String) = assertNearPoints(expected.all, actual.all, what)

    private fun assertNearPoints(expected: List<Vec3>, actual: List<Vec3>, what: String = "") {
        assertEquals(expected.size, actual.size)
        val far = (expected zip actual).maxOf { (a, b) -> (a - b).length() }
        assertTrue(far < NEAR, "$what: off by $far")
    }

    private suspend fun Ditto3dDocument.places(mesh: Long, skeleton: Long): Places {
        val shown = bones(skeleton)
        assertNearPoints(platform.skeletons.worldBones(skeleton).flatMap { listOf(it.head, it.tail) }, shown, "The bones shown")
        return Places(shape(mesh), shown)
    }

    private fun Ditto3dDocument.bones(skeleton: Long) = bonesBySkeletonId.getValue(skeleton).flatMap { listOf(it.head, it.tail) }

    private suspend fun Ditto3dDocument.shape(mesh: Long): List<Vec3> = actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(mesh)
        List(view.triCount * 3) { corner ->
            val vertex = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, corner.toLong()) * VERTEX_WORDS
            val (x, y, z) = List(3) { view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + it) }
            Vec3(x, y, z)
        }
    }

    private suspend fun Ditto3dDocument.bend(degrees: Float) {
        studio.bindSkinWeights()
        awaitIdle()
        val skeleton = checkNotNull(Ditto3dHierarchyOps.activeSkeletonId(this))
        history.edit("Pose", EditScope(Ditto3dHierarchyOps.boundMeshIds(this, skeleton))) {
            for (mesh in Ditto3dHierarchyOps.boundMeshIds(this, skeleton)) platform.skeletons.pose(skeleton, mesh, 1, Vec3(0f, 0f, degrees))
            showMovedBones(skeleton)
        }
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.drag(id: Long, mode: GizmoMode, cancel: Boolean = false, halfway: suspend () -> Unit = {}) {
        selectObject(id)
        state = state.copy(gizmoMode = mode, macroMode = MacroMode.Model, toolMode = ModelToolMode.MeshEdit)
        awaitIdle()
        val origin = assertNotNull(activeGizmoOrigin(), "$id has handles")
        val (width, height) = viewportWidthPx() to viewportHeightPx()
        val start = (0 until SPOTS * SPOTS).firstNotNullOf { spot ->
            val at = Offset((spot % SPOTS) / SPOTS.toFloat(), (spot / SPOTS) / SPOTS.toFloat())
            val query = GizmoHitQuery(mode, origin, camera, width, height, Offset(at.x * width, at.y * height))
            // Bones only turn, so a bent mesh that is stretched along one axis is not quite the same in its next pose.
            at.takeIf { ViewportHandles.hitTest(query).let { if (mode == GizmoMode.Scale) it == GizmoPartId.Center else it != null } }
        }
        val gizmo = interaction.gizmo
        gizmo.beginDrag(start.x, start.y)
        for (step in 1..3) {
            gizmo.continueDrag(ViewportDragEvent(start.x + step * 0.05f, start.y + step * 0.03f, 0f, 0f, shift = false, ctrl = false))
            awaitIdle()
            if (step == 2) halfway()
        }
        gizmo.finishDrag(commit = !cancel, cancelled = cancel)
        awaitIdle()
    }

    private fun withRig(work: suspend Ditto3dDocument.(mesh: Long, skeleton: Long) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            val mesh = doc.primitives.cube(2f)
            doc.primitives.subdivide(mesh, 2)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(mesh, "Cube"))
            val skeleton = Ditto3dHierarchyOps.addSkeletonObject(doc)
            doc.awaitIdle()
            repeat(2) {
                Ditto3dRigWeightOps.addChildBone(doc)
                doc.awaitIdle()
            }
            doc.work(mesh, skeleton)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val NEAR = 2e-3f
        const val MOVED = 0.02f
        const val VIEW = 1000
        const val SPOTS = 100
        const val VERTEX_WORDS = 12L
    }
}
