package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventType
import com.isycat.compose.ditto.UnderPress
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import java.lang.foreign.ValueLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val HELD = 350L
private const val PASSING = 100L

/** Clear of the handles, which stand in the middle, and still over all three of the nested meshes. */
private val ON_ALL = Vec3(0.3f, -0.3f, 0.3f)
private val AWAY = listOf(Offset(20f, 0f), Offset(50f, 20f), Offset(90f, 40f))

/** A press held still on the model lists all that lies under it: three balls, one in the other, and what they are made of. */
class HeldPressInWorkspaceTest {
    @Test fun itListsAllObjectsFrontToBack() = withBalls { workspace ->
        clearChoice()
        workspace.press()
        assertNull(list.at)
        delay(HELD)
        awaitIdle()
        assertEquals(listOf("Large", "Middle", "Small"), list.things.map { it.name })
        workspace.letGo()
        // The press is a click as ever, and the list stays.
        assertEquals(setOf(ids()[0]), state.selectedIds)
        assertNotNull(list.at)

        list.things[2].light(true)
        assertEquals(setOf(ids()[2]), outlined(state))
        list.things[2].light(false)
        assertEquals(state.selectedIds, outlined(state))
        list.things[2].choose(false)
        assertEquals(setOf(ids()[2]), state.selectedIds)
        list.things[1].choose(true)
        assertEquals(ids().drop(1).toSet(), state.selectedIds)
        list.things[2].choose(true)
        assertEquals(setOf(ids()[1]), state.selectedIds)

        workspace.press(Key.Escape)
        assertNull(list.at)
        assertNull(thingLight.thing)
        assertEquals(setOf(ids()[1]), state.selectedIds, "Escape closed the list only")
    }

    @Test fun aRowIsLitAndChosenByTheMouse() = withBalls { workspace ->
        clearChoice()
        workspace.hold()
        workspace.letGo()
        val rows = (0..ROWS).map { spot() + Offset(ROW_X, it * ROW_STEP) }
        val last = rows.first {
            workspace.move(it)
            workspace.draw()
            thingLight.thing == LitThing.Object(ids()[2])
        }
        workspace.click(last)
        awaitIdle()
        assertEquals(setOf(ids()[2]), state.selectedIds)
        assertNull(list.at)
        assertNull(thingLight.thing)
    }

    @Test fun nothingIsListedWhereNothingLies() = withBalls { workspace ->
        workspace.hold(Offset(500f, 800f))
        assertNull(list.at)
        workspace.letGo(Offset(500f, 800f))
        assertTrue(state.selectedIds.isEmpty())
    }

    @Test fun aHiddenObjectIsNotListed() = withBalls { workspace ->
        clearChoice()
        toggleVisibility(ids()[1])
        awaitIdle()
        workspace.hold()
        assertEquals(listOf("Large", "Small"), list.things.map { it.name })
    }

    @Test fun aPressThatEndsOrGoesOnInTimeOpensNothing() = withBalls { workspace ->
        workspace.press()
        delay(PASSING)
        workspace.letGo()
        delay(HELD)
        awaitIdle()
        assertNull(list.at)

        workspace.press()
        delay(PASSING)
        workspace.button(PointerEventType.Move, spot() + AWAY[1], held = true)
        delay(HELD)
        awaitIdle()
        assertNull(list.at)
        workspace.letGo(spot() + AWAY[1])
        // The next press starts over.
        workspace.hold()
        assertNotNull(list.at)
    }

    @Test fun aDragAfterTheListGoesOnAsWithoutIt() = withBalls { workspace ->
        clearChoice()
        val ends = listOf(false, true).map { waits ->
            val still = camera
            workspace.press()
            if (waits) {
                delay(HELD)
                awaitIdle()
                assertNotNull(list.at)
            }
            for (way in AWAY) workspace.button(PointerEventType.Move, spot() + way, held = true)
            assertNull(list.at)
            assertNull(thingLight.thing)
            workspace.letGo(spot() + AWAY.last())
            awaitIdle()
            val end = camera to state.selectedIds
            updateCamera { still }
            clearChoice()
            end
        }
        assertEquals(ends[0], ends[1])
    }

    @Test fun anAnswerForAPressThatIsOverOpensNothing() = withBalls {
        val under = interaction.underPress
        under.hold(Offset(viewportWidthPx() / 2f, viewportHeightPx() / 2f))
        under.beginPress()
        awaitIdle()
        assertNull(list.at)
        under.hold(Offset(viewportWidthPx() / 2f, viewportHeightPx() / 2f))
        assertTrue(under.cancel())
        awaitIdle()
        assertNull(list.at)
        assertFalse(under.cancel())
    }

    /** Brushes hide the pointer, for which this needs a display. */
    @Test fun itStaysAwayFromBrushesAndHandles() = withBalls { workspace ->
        for (mode in listOf(ModelToolMode.Sculpt, ModelToolMode.Paint)) {
            studio.setToolMode(mode)
            awaitIdle()
            workspace.draw()
            workspace.hold()
            assertNull(list.at, "$mode")
            workspace.letGo()
            awaitIdle()
        }
        studio.setToolMode(ModelToolMode.MeshEdit)
        state = state.copy(selectTool = SelectToolKind.Circle)
        workspace.hold()
        assertNull(list.at, "circle")
        workspace.letGo()
        state = state.copy(selectTool = SelectToolKind.Box)
        selectObject(ids()[0])
        state = state.copy(gizmoMode = GizmoMode.Move)
        awaitIdle()
        workspace.draw()
        val middle = place(Vec3(0f, 0f, 0f))
        workspace.hold(middle)
        assertTrue(interaction.gizmo.isActive)
        assertNull(list.at, "handle")
        workspace.letGo(middle)
        workspace.hold()
        assertNotNull(list.at, "beside the handles")
    }

    @Test fun itListsFacesEdgesAndVerticesThroughTheMesh() = withBalls { workspace ->
        val ball = ids()[0]
        for ((context, domain) in listOf(
            EditContext.Face to SelectionDomain.Face,
            EditContext.Edge to SelectionDomain.Edge,
            EditContext.Vertex to SelectionDomain.Vertex,
        )) {
            selectObject(ball)
            state = state.copy(editContext = context)
            awaitIdle()
            val corner = if (domain == SelectionDomain.Face) null else checkNotNull(interaction.input.vertex(ball, nearCorner(ball)))
            val at = corner?.let { place(it) } ?: spot()
            workspace.hold(at)
            val things = list.things
            assertTrue(things.size >= 2, "$domain: ${things.size}")
            assertTrue(things.size <= MOST, "$domain: ${things.size}")
            workspace.letGo(at)
            awaitIdle()
            val clicked = chosen(ball, domain)
            things.first().choose(false)
            awaitIdle()
            assertEquals(clicked, chosen(ball, domain), "$domain: the first is what a click takes")
            assertEquals(1, clicked.size)

            things.last().light(true)
            awaitIdle()
            val lit = assertIs<LitThing.Element>(thingLight.thing)
            val points = checkNotNull(thingLight.shape).points
            when (domain) {
                SelectionDomain.Vertex -> assertEquals(1, points.size)
                SelectionDomain.Edge -> assertEquals(2, points.size)
                SelectionDomain.Face -> assertTrue(points.isNotEmpty())
            }
            workspace.draw()
            things.last().choose(false)
            awaitIdle()
            assertEquals(listOf(lit.index), chosen(ball, domain))
            assertNotEquals(clicked, chosen(ball, domain))
            things.first().choose(true)
            awaitIdle()
            assertEquals((clicked + lit.index).toSet(), chosen(ball, domain).toSet())
            things.last().choose(true)
            awaitIdle()
            assertEquals(clicked, chosen(ball, domain))
            workspace.press(Key.Escape)
            assertNull(list.at)
        }
    }

    @Test fun itListsBonesInRigMode() = withBalls { workspace ->
        selectObject(ids()[0])
        Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        repeat(2) {
            Ditto3dRigWeightOps.addChildBone(this)
            awaitIdle()
        }
        setSceneMacroMode(MacroMode.Rig)
        awaitIdle()
        workspace.draw()
        val bone = skeletonBones[1]
        val at = place((bone.head + bone.tail) * 0.5f)
        workspace.hold(at)
        assertTrue(bone.name in list.things.map { it.name }, "${list.things.map { it.name }}")
        val other = list.things.last { it.name != skeletonBones.getOrNull(selectedBoneIndex)?.name }
        other.light(true)
        val lit = skeletonBones.indexOfFirst { it.name == other.name }
        assertEquals(listOf(lit), Ditto3dHierarchyOps.bonesOnView(this).withIndex().filter { it.value.chosen }.map { it.index })
        other.light(false)
        workspace.letGo(at)
        other.choose(false)
        assertEquals(lit, selectedBoneIndex)
        rigSubMode = RigSubMode.WeightPaint
        workspace.press(Key.Escape)
        workspace.hold(at)
        assertNull(list.at)
    }

    @Test fun aSkeletonInsideAMeshIsListedAndTheSecondClickStillTakesIt() = withBalls { workspace ->
        val ball = ids()[0]
        selectObject(ball)
        val skeleton = Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        repeat(2) {
            Ditto3dRigWeightOps.addChildBone(this)
            awaitIdle()
        }
        val bone = skeletonBones[1]
        clearChoice()
        awaitIdle()
        workspace.draw()
        val at = place((bone.head + bone.tail) * 0.5f)
        workspace.hold(at)
        val rows = list.things
        assertTrue(rows.any { it.name == state.objectById(skeleton)?.name }, "${rows.map(UnderPress::name)}")
        workspace.letGo(at)
        assertEquals(setOf(ball), state.selectedIds)
        rows.first { it.name == state.objectById(skeleton)?.name }.choose(false)
        assertEquals(setOf(skeleton), state.selectedIds)
        clearChoice()
        workspace.press(Key.Escape)
        repeat(2) {
            workspace.click(at)
            awaitIdle()
        }
        assertEquals(setOf(skeleton), state.selectedIds)
    }

    @Test fun theRimOfAFaceLeavesOutTheLinesInsideIt() {
        val (a, b, c, d) = listOf(Vec3(0f, 0f, 0f), Vec3(1f, 0f, 0f), Vec3(1f, 1f, 0f), Vec3(0f, 1f, 0f))
        val corners = listOf(a, b, c, a, c, d)
        val rim = rimOf(corners).map { (from, to) -> setOf(corners[from], corners[to]) }.toSet()
        assertEquals(setOf(setOf(a, b), setOf(b, c), setOf(c, d), setOf(d, a)), rim)
    }

    private val Ditto3dDocument.list get() = interaction.underPress.list
    private fun Ditto3dDocument.ids(): List<Long> = listOf("Large", "Middle", "Small").map { name ->
        state.order.first {
            state.objectById(it)?.name ==
                name
        }
    }
    private fun Ditto3dDocument.spot(): Offset = place(ON_ALL)
    private fun Ditto3dDocument.clearChoice() = selectInHierarchy(emptySet())

    /** Where [point] is seen in the workspace. The view fills it. */
    private fun Ditto3dDocument.place(point: Vec3): Offset =
        checkNotNull(camera.projector(viewportWidthPx(), viewportHeightPx())).project(point).let { Offset(it.x, it.y) }

    private suspend fun Ditto3dDocument.nearCorner(id: Long): Int {
        val at = spot()
        return (0 until checkNotNull(state.objectById(id)).vertexCount).minBy {
            (place(checkNotNull(interaction.input.vertex(id, it))) - at).getDistance()
        }
    }

    private suspend fun Ditto3dDocument.chosen(id: Long, domain: SelectionDomain): List<Int> = platform.actor.runOnKernel { scene ->
        val shown = scene.views.syncEditOverlay(id)
        if (domain == SelectionDomain.Edge) {
            val flags = shown.edges.edgeFlags
            return@runOnKernel (0 until shown.edgeCount).filter {
                flags.get(ValueLayout.JAVA_BYTE, it.toLong()).toInt() and
                    EditOverlayView.EDGE_SELECTED_BIT !=
                    0
            }
        }
        val chosen = if (domain == SelectionDomain.Vertex) shown.selection.vertSelectWords else shown.selection.faceSelectWords
        val words = chosen.toArray(ValueLayout.JAVA_LONG)
        words.indices.flatMap { word ->
            (0 until Long.SIZE_BITS).filter { words[word] ushr it and 1L == 1L }.map {
                word * Long.SIZE_BITS +
                    it
            }
        }
    }

    private suspend fun WorkspaceDriver.hold(at: Offset = doc.place(ON_ALL)) {
        press(at)
        delay(HELD)
        doc.awaitIdle()
        draw()
    }

    private suspend fun WorkspaceDriver.press(at: Offset = doc.place(ON_ALL)) {
        move(at)
        button(PointerEventType.Press, at, held = true)
        doc.awaitIdle()
    }

    private suspend fun WorkspaceDriver.letGo(at: Offset = doc.place(ON_ALL)) {
        button(PointerEventType.Release, at, held = false)
        doc.awaitIdle()
        draw()
    }

    private fun withBalls(test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = emptyDocument(scope)
        try {
            for ((name, radius) in listOf("Large" to 1f, "Small" to 0.6f, "Middle" to 0.8f)) {
                val id = doc.primitives.sphere(radius)
                doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, name))
            }
            doc.studio.setToolMode(ModelToolMode.MeshEdit)
            doc.awaitIdle()
            WorkspaceDriver(doc).use { doc.test(it) }
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val MOST = 25
        const val ROWS = 60
        const val ROW_X = 60f
        const val ROW_STEP = 4f
    }
}
