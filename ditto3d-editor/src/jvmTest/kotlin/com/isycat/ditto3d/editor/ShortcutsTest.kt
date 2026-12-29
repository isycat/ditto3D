package com.isycat.ditto3d.editor

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.isycat.ditto3d.core.BrushGestureTrigger
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.UvToolKind
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.GizmoPartId
import com.isycat.ditto3d.viewport.ViewportHandles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GRID = 200

/** What the keys do that ditto3D hears itself, mode by mode. A redesign that loses one of them fails here. */
@OptIn(InternalComposeUiApi::class)
class ShortcutsTest {
    private val gesture = Ditto3dPreferencesPages.brushGesturePrefs

    @AfterTest fun putGestureBack() {
        Ditto3dPreferencesPages.brushGesturePrefs = gesture
    }

    @Test fun sculptKeysPickTheirBrush() = withCube {
        mode(ModelToolMode.Sculpt)
        val brushes = mapOf(
            Key.D to BrushKind.Draw,
            Key.C to BrushKind.Clay,
            Key.G to BrushKind.Grab,
            Key.S to BrushKind.Smooth,
            Key.I to BrushKind.Inflate,
            Key.K to BrushKind.SnakeHook,
            Key.P to BrushKind.Pinch,
            Key.B to BrushKind.Draw,
            Key.M to BrushKind.Mask,
        )
        for ((key, brush) in brushes) {
            press(key)
            assertEquals(brush, activeBrush)
        }
        press(Key.X)
        assertTrue(state.brushPrefs.maskErase)
        val masked = state.brushPrefs.maskEnabled
        press(Key.M, ctrl = true, alt = true)
        assertEquals(!masked, state.brushPrefs.maskEnabled)
        press(Key.M, alt = true)
        press(Key.I, ctrl = true)
    }

    @Test fun paintKeysPickTheirTool() = withCube {
        mode(ModelToolMode.Paint)
        val tools = mapOf(
            Key.E to PaintToolKind.Eraser,
            Key.B to PaintToolKind.Brush,
            Key.I to PaintToolKind.Eyedropper,
            Key.K to PaintToolKind.MaskPaint,
        )
        for ((key, tool) in tools) {
            press(key)
            assertEquals(tool, state.paintBrush.tool)
        }
        val white = state.paintBrush.maskPaintWhite
        press(Key.X)
        assertEquals(!white, state.paintBrush.maskPaintWhite)
        press(Key.B)
        press(Key.X)
        assertEquals(PaintToolKind.Eraser, state.paintBrush.tool)
        val shown = channelSolo
        press(Key.C)
        assertFalse(shown == channelSolo)
        press(Key.M)
        assertEquals(shown, channelSolo)
    }

    @Test fun theBracketsSizeEveryBrush() = withCube {
        val radii = mapOf<ModelToolMode, () -> Float>(
            ModelToolMode.Sculpt to { state.brushPrefs.radius },
            ModelToolMode.Paint to { state.paintBrush.radius },
        )
        for ((tools, radius) in radii) {
            mode(tools)
            press(Key.LeftBracket)
            val smaller = radius()
            press(Key.RightBracket)
            assertTrue(radius() > smaller, tools.name)
        }
    }

    @Test fun editKeysPickTheirHandles() = withCube {
        val handles = mapOf(
            Key.W to GizmoMode.Move,
            Key.R to GizmoMode.Rotate,
            Key.S to GizmoMode.Scale,
            Key.Q to GizmoMode.Select,
            Key.G to GizmoMode.Move,
        )
        for ((key, handle) in handles) {
            press(key)
            assertEquals(handle, state.gizmoMode)
        }
        press(Key.Spacebar)
        assertEquals(GizmoMode.Rotate, state.gizmoMode)
        press(Key.Escape)
        assertEquals(GizmoMode.Select, state.gizmoMode)
    }

    @Test fun aLetterNamesTheAxisOfTheHandle() = withCube {
        press(Key.W)
        for ((key, part) in mapOf(Key.X to GizmoPartId.AxisX, Key.Y to GizmoPartId.AxisY, Key.Z to GizmoPartId.AxisZ)) {
            press(key)
            assertEquals(part, transformField?.part)
        }
    }

    @Test fun aClosedNumberStaysClosedForTheNextDigit() = withCube {
        val waysToClose = mapOf<String, () -> Unit>(
            "Enter" to { press(Key.Enter) },
            "Escape" to { press(Key.Escape) },
            "the field or a click elsewhere" to { closeTransformField() },
            "a cancelled drag" to {
                pressHandle(GizmoPartId.AxisX)
                assertTrue(interaction.cancelActiveDrag())
            },
        )
        for ((way, close) in waysToClose) {
            press(Key.W)
            assertTrue(typeFive(), way)
            assertNotNull(shownTransformField(), way)
            close()
            assertNull(shownTransformField(), way)
            assertFalse(typeFive(), way)
            assertNull(shownTransformField(), way)
            assertEquals(GizmoMode.Move, state.gizmoMode, way)
            awaitIdle()
        }
    }

    @Test fun aClosedNumberOpensAgainWhenItIsAskedFor() = withCube {
        val waysToAsk = mapOf<String, () -> Unit>(
            "its tool" to { press(Key.W) },
            "another tool" to { press(Key.R) },
            "the next tool" to { press(Key.Spacebar) },
            "an axis" to { press(Key.X) },
            "a click on an arrow" to {
                pressHandle(GizmoPartId.AxisY)
                interaction.finishHandleDrag()
            },
            "a click on a handle without an axis" to {
                pressHandle(GizmoPartId.PlaneXY)
                interaction.finishHandleDrag()
                assertNull(shownTransformField())
            },
            "a digit during a drag" to { pressHandle(GizmoPartId.AxisY) },
        )
        for ((way, ask) in waysToAsk) {
            press(Key.W)
            typeFive()
            press(Key.Escape)
            assertFalse(typeFive(), way)
            ask()
            assertTrue(typeFive(), way)
            assertNotNull(shownTransformField(), way)
            awaitIdle()
        }
    }

    @Test fun aNumberIsGoneOnceItsToolWasPutAway() = withCube {
        press(Key.W)
        typeFive()
        press(Key.Q)
        press(Key.W)
        assertNull(shownTransformField())
        assertTrue(typeFive())
        assertNotNull(shownTransformField())
    }

    @Test fun digitsKeepTheirOtherUsesWhileANumberIsClosed() = withCube {
        press(Key.W)
        typeFive()
        press(Key.Escape)
        view.setEditContext(EditContext.Face)
        press(Key.Two, ctrl = true)
        state = state.copy(macroMode = MacroMode.Uv)
        press(Key.One)
        assertEquals(EditContext.Vertex, state.editContext)
    }

    @Test fun editKeysOpenTheirTools() = withCube {
        view.setEditContext(EditContext.Edge)
        press(Key.K)
        assertEquals(InteractiveModelingTool.Knife, modelingSession.tool)
        press(Key.Escape)
        assertFalse(modelingSession.isActive)
        press(Key.R, ctrl = true)
        assertEquals(InteractiveModelingTool.LoopCut, modelingSession.tool)
        press(Key.Escape)
        press(Key.G)
        press(Key.G)
        assertEquals(InteractiveModelingTool.Slide, modelingSession.tool)
        press(Key.Escape)
        press(Key.O)
        assertTrue(state.proportionalEdit.enabled)
        val snaps = state.snapSettings.enabled
        press(Key.Tab, shift = true)
        assertEquals(!snaps, state.snapSettings.enabled)
        press(Key.M, shift = true)
        assertTrue(measureSession.active)
    }

    @Test fun editKeysThatChangeTheMeshAreHeard() = withCube {
        view.setEditContext(EditContext.Face)
        for (key in listOf(Key.E, Key.I, Key.V, Key.Y, Key.M, Key.J, Key.F, Key.F2, Key.Delete)) press(key)
        for (key in listOf(Key.A, Key.X, Key.B, Key.T, Key.Two, Key.I, Key.C, Key.V, Key.G)) press(key, ctrl = true)
        for (key in listOf(Key.B, Key.N, Key.S, Key.Two)) press(key, ctrl = true, shift = true)
        for (key in listOf(Key.J, Key.S, Key.Z, Key.DirectionLeft, Key.DirectionRight)) press(key, alt = true)
        for (key in listOf(Key.N, Key.Z)) press(key, shift = true)
        for (key in listOf(Key.DirectionLeft, Key.DirectionRight)) press(key, ctrl = true, alt = true)
    }

    @Test fun escapeTakesOneStepAtATime() = withCube {
        view.setEditContext(EditContext.Face)
        awaitIdle()
        subSelectionCounts = SubSelectionCounts(faces = 1)
        press(Key.Escape)
        awaitIdle()
        subSelectionCounts = SubSelectionCounts()
        assertEquals(EditContext.Face, state.editContext)
        press(Key.Escape)
        assertEquals(EditContext.Object, state.editContext)
        assertTrue(state.selectedIds.isNotEmpty())
        press(Key.Escape)
        assertTrue(state.selectedIds.isEmpty())
    }

    @Test fun tabGoesBetweenEditAndSculpt() = withCube {
        press(Key.Tab)
        assertEquals(ModelToolMode.Sculpt, state.toolMode)
        press(Key.Tab)
        assertEquals(ModelToolMode.MeshEdit, state.toolMode)
    }

    @Test fun uvKeysPickTheirToolsAndParts() = withCube {
        state = state.copy(macroMode = MacroMode.Uv)
        val tools = mapOf(Key.G to UvToolKind.Move, Key.R to UvToolKind.Rotate, Key.S to UvToolKind.Scale, Key.Q to UvToolKind.Select)
        for ((key, tool) in tools) {
            press(key)
            assertEquals(tool, state.uvPrefs.activeTool)
        }
        press(Key.Spacebar)
        assertEquals(UvToolKind.Move, state.uvPrefs.activeTool)
        for ((key, part) in mapOf(Key.One to EditContext.Vertex, Key.Two to EditContext.Edge, Key.Three to EditContext.Face)) {
            press(key)
            assertEquals(part, state.editContext)
        }
        for (key in listOf(Key.C, Key.W, Key.Delete, Key.U, Key.P)) press(key)
    }

    @Test fun everyBrushGestureThatCanBeChosenAdjustsTheBrush() = withCube {
        val drags = mapOf(
            BrushGestureTrigger.CtrlAltDrag to BrushGestureInput(primary = true, secondary = false, ctrl = true, alt = true, shift = false),
            BrushGestureTrigger.CtrlRightDrag to
                BrushGestureInput(primary = false, secondary = true, ctrl = true, alt = false, shift = false),
            BrushGestureTrigger.AltRightDrag to
                BrushGestureInput(primary = false, secondary = true, ctrl = false, alt = true, shift = false),
            BrushGestureTrigger.ShiftRightDrag to
                BrushGestureInput(primary = false, secondary = true, ctrl = false, alt = false, shift = true),
        )
        assertEquals(BrushGestureTrigger.entries.toSet(), drags.keys)
        for (tools in listOf(ModelToolMode.Sculpt, ModelToolMode.Paint)) {
            mode(tools)
            for ((trigger, drag) in drags) {
                Ditto3dPreferencesPages.brushGesturePrefs = gesture.copy(enabled = true, trigger = trigger)
                assertTrue(Ditto3dBrushGesture.matches(this, drag), "$trigger in $tools")
            }
            val before = state.brushPrefs.radius to state.paintBrush.radius
            Ditto3dBrushGesture.applyDrag(this, 40f, 0f)
            Ditto3dBrushGesture.endDrag(this)
            assertTrue(before != state.brushPrefs.radius to state.paintBrush.radius, "The drag left the brush as it was in $tools")
        }
    }

    private fun Ditto3dDocument.mode(tools: ModelToolMode) {
        state = state.copy(macroMode = MacroMode.Model, toolMode = tools)
    }

    private fun Ditto3dDocument.typeFive(): Boolean =
        handleDitto3dKeyEvent(this, KeyEvent(Key.Five, KeyEventType.KeyDown, codePoint = '5'.code))

    /** Presses the pointer on [part] of the handles, wherever the view shows it. */
    private fun Ditto3dDocument.pressHandle(part: GizmoPartId) {
        val origin = checkNotNull(activeGizmoOrigin())
        val width = viewportWidthPx()
        val height = viewportHeightPx()
        val spots = (0..GRID).flatMap { x -> (0..GRID).map { y -> Offset(x / GRID.toFloat(), y / GRID.toFloat()) } }
        val spot = spots.first {
            val at = Offset(it.x * width, it.y * height)
            ViewportHandles.hitTest(GizmoHitQuery(state.gizmoMode, origin, camera, width, height, at, viewportDensity)) == part
        }
        interaction.gizmo.beginDrag(spot.x, spot.y)
        assertTrue(interaction.gizmo.isActive)
    }

    private fun Ditto3dDocument.press(key: Key, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) {
        val event = KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = ctrl, isAltPressed = alt, isShiftPressed = shift)
        assertTrue(handleDitto3dKeyEvent(this, event), "Nothing hears $key, ctrl $ctrl, alt $alt, shift $shift")
    }

    private fun withCube(test: suspend Ditto3dDocument.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = documentWithCube(scope)
        try {
            doc.test()
            doc.awaitIdle()
        } finally {
            doc.close()
            scope.cancel()
        }
    }
}
