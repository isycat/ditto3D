package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val LOCATION_X = Offset(1440f, 65f)
private const val GRID = 200
private val ON_FLOOR = Offset(500f, 850f)
private val EYE = Offset(1566f, 962f)
private val CUBE = Offset(1223f, 50f)

/** The view within the whole workspace: when it has the keyboard, and where it ends. */
class ViewInWorkspaceTest {
    @Test
    fun escapeOutOfAFieldGivesTheKeyboardToTheView() = withWorkspace { workspace ->
        workspace.click(LOCATION_X)
        workspace.press(Key.R)
        assertEquals(GizmoMode.Select, state.gizmoMode, "Letters typed in a field start no tool")
        repeat(2) { workspace.press(Key.Escape) }
        workspace.press(Key.R)
        assertEquals(GizmoMode.Rotate, state.gizmoMode)
    }

    @Test
    fun escapeOutOfTheNumberOfAHandleClosesIt() = withWorkspace { workspace ->
        workspace.press(Key.W)
        openTransformField(GizmoPartId.AxisX)
        workspace.draw()
        assertNotNull(shownTransformField())
        workspace.press(Key.Escape)
        assertNull(shownTransformField())
        workspace.press(Key.Five)
        assertNull(shownTransformField())
        workspace.press(Key.R)
        assertEquals(GizmoMode.Rotate, state.gizmoMode)
    }

    @Test
    fun enterKeepsTheNumberOfAHandleAndGivesTheKeyboardToTheView() = withWorkspace { workspace ->
        workspace.typeFifty()
        workspace.press(Key.Enter)
        assertClosedForGood(workspace)
        awaitIdle()
        assertEquals(Vec3(0.5f, 0f, 0f), state.activeObject()?.location)
    }

    @Test
    fun oneEscapeDropsWhatIsTypedForAHandle() = withWorkspace { workspace ->
        workspace.typeFifty()
        workspace.press(Key.Escape)
        assertClosedForGood(workspace)
        awaitIdle()
        assertEquals(Vec3.ZERO, state.activeObject()?.location)
    }

    @Test
    fun aClickElsewhereKeepsTheNumberOfAHandleAndClosesIt() = withWorkspace { workspace ->
        workspace.typeFifty()
        workspace.click(ON_FLOOR)
        assertNull(shownTransformField())
        workspace.press(Key.Five)
        assertNull(shownTransformField())
        awaitIdle()
        assertEquals(Vec3(0.5f, 0f, 0f), state.objectsById.values.single().location)
    }

    @Test
    fun theFirstDigitTypedForAHandleIsKept() = withWorkspace { workspace ->
        workspace.press(Key.W)
        workspace.press(Key.Five)
        assertNotNull(shownTransformField())
        workspace.press(Key.Enter)
        awaitIdle()
        assertEquals(0.05f, checkNotNull(state.activeObject()).location.x, 1e-5f, "5 cm")
    }

    @Test
    fun aClickOnTheEyeOrTheCubeKeepsWhatIsChosen() = withWorkspace { workspace ->
        val chosen = assertNotNull(state.activeObject())
        for (at in listOf(EYE, CUBE)) {
            workspace.click(at)
            awaitIdle()
            assertEquals(chosen.id, state.activeObject()?.id, "$at")
            workspace.press(Key.Escape)
        }
    }

    @Test
    fun theDotsBehindNodesGoByTheGridOpacity() = withWorkspace { workspace ->
        setSceneMacroMode(MacroMode.Nodes)
        val kept = Ditto3dPreferencesPages.viewportPrefs
        val colors = listOf(0f, 0.2f, 1f).associateWith { opacity ->
            Ditto3dPreferencesPages.viewportPrefs = kept.copy(gridOpacity = opacity)
            workspace.draw()
            workspace.picture().let { picture -> (0 until 30 * 30).map { picture.getColor(700 + it % 30, 700 + it / 30) }.toSet() }
        }
        Ditto3dPreferencesPages.viewportPrefs = kept
        assertEquals(1, colors.getValue(0f).size, "No dots at 0%")
        assertTrue(colors.getValue(0.2f).maxOf(::red) in colors.getValue(0f).maxOf(::red) + 1 until colors.getValue(1f).maxOf(::red))
    }

    private fun red(color: Int) = color shr 16 and 0xff

    private fun WorkspaceDriver.typeFifty() {
        press(Key.W)
        press(Key.X)
        type("50")
    }

    /** Digits leave the number closed, and its tool opens it again: the view hears both. */
    private fun Ditto3dDocument.assertClosedForGood(workspace: WorkspaceDriver) {
        assertNull(shownTransformField())
        workspace.press(Key.Five)
        assertNull(shownTransformField())
        workspace.press(Key.R)
        assertEquals(GizmoMode.Rotate, state.gizmoMode)
        workspace.press(Key.Five)
        assertNotNull(shownTransformField())
    }

    @Test
    fun undoingTakesTheNumberOfAHandleAway() = withWorkspace { workspace ->
        workspace.press(Key.W)
        openTransformField(GizmoPartId.AxisX)
        history.undo()
        assertNull(shownTransformField())
    }

    @Test
    fun undoAndRedoRightAfterADragAreTheViews() = withWorkspace { workspace ->
        workspace.dragHandle(GizmoPartId.AxisX)
        val moved = checkNotNull(state.activeObject()).location
        assertTrue(moved != Vec3.ZERO)
        workspace.press(Key.Z, ctrl = true)
        awaitIdle()
        assertEquals(Vec3.ZERO, state.activeObject()?.location)
        assertNull(shownTransformField())
        workspace.press(Key.R)
        assertEquals(GizmoMode.Rotate, state.gizmoMode, "The view has the keyboard")
        history.redo()
        awaitIdle()
        assertEquals(moved, state.activeObject()?.location)
    }

    @Test
    fun whatIsTypedForAHandleIsNotUndoneWithTheDrag() = withWorkspace { workspace ->
        workspace.dragHandle(GizmoPartId.AxisX)
        val moved = state.activeObject()?.location
        workspace.press(Key.Five)
        workspace.press(Key.Z, ctrl = true)
        awaitIdle()
        assertNotNull(shownTransformField())
        assertEquals(moved, state.activeObject()?.location)
    }

    @Test
    fun aMoveThatIsNotAlongAnArrowHasNoNumber() = withWorkspace { workspace ->
        for (part in listOf(GizmoPartId.PlaneXY, GizmoPartId.PlaneXZ, GizmoPartId.PlaneYZ, GizmoPartId.Center)) {
            val before = checkNotNull(state.activeObject()).location
            workspace.dragHandle(part) { assertNull(transformField, "$part held") }
            val moved = checkNotNull(state.activeObject()).location
            assertTrue(moved != before, "$part")
            assertNull(transformField, "$part")
            workspace.press(Key.Five)
            assertNull(transformField, "$part, then a digit")
            awaitIdle()
            assertEquals(moved, state.activeObject()?.location, "$part")
        }
        workspace.press(Key.X)
        assertEquals(GizmoPartId.AxisX, shownTransformField()?.part)
        workspace.press(Key.Escape)
        workspace.press(Key.W)
        workspace.press(Key.Five)
        // The window sends the letter after its key. The field waits for it, also in the test after this one.
        workspace.type("5")
        assertNotNull(shownTransformField())
    }

    /** Moves the cube by [part] of its handles. The number of an arrow has the keyboard afterwards. */
    private suspend fun WorkspaceDriver.dragHandle(part: GizmoPartId, held: () -> Unit = {}) {
        press(Key.W)
        doc.interaction.gizmo.apply {
            val origin = checkNotNull(doc.activeGizmoOrigin())
            val width = doc.viewportWidthPx()
            val height = doc.viewportHeightPx()
            val spots = (0..GRID).flatMap { x -> (0..GRID).map { y -> Offset(x / GRID.toFloat(), y / GRID.toFloat()) } }
            val spot = spots.first {
                val at = Offset(it.x * width, it.y * height)
                val query = GizmoHitQuery(GizmoMode.Move, origin, doc.camera, width, height, at, doc.viewportDensity)
                ViewportHandles.hitTest(query) == part
            }
            beginDrag(spot.x, spot.y)
            for (step in 1..3) {
                continueDrag(ViewportDragEvent(spot.x + step * 0.03f, spot.y + step * 0.01f, 0f, 0f, shift = false, ctrl = false))
                held()
            }
            finishDrag(commit = true)
        }
        doc.awaitIdle()
        draw()
    }

    @Test
    fun aZoomedUvSheetStaysBelowTheTabs() = withWorkspace(above = 40.dp) { workspace ->
        setSceneMacroMode(MacroMode.Uv)
        workspace.draw()
        val tabs = IntOffset(800, 20)
        val before = workspace.pixel(tabs)
        workspace.wheel(Offset(800f, 600f), away = 12)
        assertEquals(before, workspace.pixel(tabs))
    }

    private fun withWorkspace(above: Dp = 0.dp, test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = documentWithCube(scope)
        try {
            WorkspaceDriver(doc, above).use { doc.test(it) }
        } finally {
            doc.close()
            scope.cancel()
        }
    }
}
