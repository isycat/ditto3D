package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

class GridSpotsTest {
    private val box = SceneObjectInfo(1, "Box", SceneObjectKind.Mesh, bounds = BoundingBox(Vec3(1f, 0f, 2f), Vec3(7f, 9f, 10f)))
    private val farBox = box.copy(id = 2, bounds = BoundingBox(Vec3(99f, 0f, 99f), Vec3(101f, 2f, 101f)))

    /** The boxes are in the document alone. Its work in the background is off, as that would ask the kernel for them. */
    private fun withDocument(test: Ditto3dDocument.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = emptyDocument(scope)
        scope.cancel()
        try {
            doc.test()
        } finally {
            Ditto3dPreferencesPages.viewportPrefs = Ditto3dPreferencesPages.viewportPrefs.copy(dynamicGrid = true)
            doc.close()
        }
    }

    @Test
    fun everyShownMeshHasACircleFourTimesAsWideAsItself() = withDocument {
        assertContentEquals(floatArrayOf(0f, 0f, 4f), gridSpots.of(state), "an empty scene has a grid at the origin")
        state = state.withAddedObject(box).withAddedObject(farBox)
        val first = floatArrayOf(4f, 6f, 5f * 4)
        assertContentEquals(first + floatArrayOf(100f, 100f, hypot(1f, 1f) * 4), gridSpots.of(state))
        state = state.withUpdatedObject(2) { it.copy(visible = false) }
        assertContentEquals(first, gridSpots.of(state))
    }

    @Test
    fun nothingIsGatheredAgainUntilAnObjectChanges() = withDocument {
        state = state.withAddedObject(box)
        val circles = gridSpots.of(state)
        state = state.copy(selectedIds = emptySet(), camera = state.camera.copy(distance = 3f))
        assertSame(circles, gridSpots.of(state))
        state = state.withUpdatedObject(1) { it.copy(name = "Renamed") }
        assertSame(circles, gridSpots.of(state))
        state = state.withUpdatedObject(1) { it.copy(bounds = farBox.bounds) }
        assertNotSame(circles, gridSpots.of(state))
    }

    @Test
    fun whatTakesNoGroundStillHasACircle() = withDocument {
        val pole = box.copy(bounds = BoundingBox(Vec3(3f, 0f, 3f), Vec3(3f, 4f, 3f)))
        state = state.withAddedObject(pole)
        assertContentEquals(floatArrayOf(3f, 3f, 2f * 4), gridSpots.of(state))
        state = state.withUpdatedObject(1) { it.copy(bounds = BoundingBox(Vec3(3f, 0f, 3f), Vec3(3f, 0f, 3f))) }
        assertContentEquals(floatArrayOf(3f, 3f, 4f), gridSpots.of(state))
    }

    @Test
    fun theGridGoesWithADraggedObject() = withDocument {
        state = state.withAddedObject(box).withAddedObject(farBox)
        state = state.copy(activeObjectId = 1, selectedIds = setOf(1), gizmoMode = GizmoMode.Move)
        liveGizmoOrigin = box.bounds.center + Vec3(10f, 5f, -2f)
        assertContentEquals(floatArrayOf(14f, 4f, 20f), gridSpots.of(state)?.copyOf(3))
    }

    @Test
    fun theSettingTurnsItOff() = withDocument {
        Ditto3dPreferencesPages.viewportPrefs = Ditto3dPreferencesPages.viewportPrefs.copy(dynamicGrid = false)
        assertNull(gridSpots.of(state))
    }
}
