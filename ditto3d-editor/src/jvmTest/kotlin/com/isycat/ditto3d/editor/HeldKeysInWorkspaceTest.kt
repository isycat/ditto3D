package com.isycat.ditto3d.editor

import androidx.compose.ui.input.key.Key
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.kernel.BrushKind
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyCommand
import toolkit.appshell.keys.Keymap
import toolkit.ui.TextFocus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val HELD = 350L

/** The key of a tool that has a menu: let go it does what it always did, held it opens the menu, which the keys then choose in. */
class HeldKeysInWorkspaceTest {
    private val keymap = Ditto3dHostHooks.keymap

    @AfterTest fun putKeysBack() {
        Ditto3dHostHooks.keymap = keymap
    }

    @Test fun aShortPressActsAsTheKeyIsLetGo() = withCubeShown { workspace ->
        workspace.keyDown(Key.G)
        assertEquals(GizmoMode.Select, state.gizmoMode)
        workspace.keyUp(Key.G)
        assertEquals(GizmoMode.Move, state.gizmoMode)
        workspace.press(Key.Q)
        assertEquals(GizmoMode.Select, state.gizmoMode)
        val snaps = state.snapSettings.enabled
        workspace.press(Key.Tab, shift = true)
        assertEquals(!snaps, state.snapSettings.enabled)
    }

    @Test fun theMoveKeyTwiceStartsTheSlide() = withCubeShown { workspace ->
        view.setEditContext(EditContext.Edge)
        workspace.press(Key.G)
        assertFalse(modelingSession.isActive)
        workspace.press(Key.G)
        assertEquals(InteractiveModelingTool.Slide, modelingSession.tool)
    }

    @Test fun twoKeysPressedOnTopOfEachOtherActInTheirOrder() = withCubeShown { workspace ->
        workspace.keyDown(Key.G)
        workspace.keyDown(Key.R)
        workspace.keyUp(Key.G)
        workspace.keyUp(Key.R)
        assertEquals(GizmoMode.Rotate, state.gizmoMode)
    }

    @Test fun theSelectKeyHeldOpensItsMenuWhichStaysAndHearsTheArrows() = withCubeShown { workspace ->
        state = state.copy(selectTool = SelectToolKind.Box, gizmoMode = GizmoMode.Move)
        workspace.hold(Key.Q)
        assertEquals(GizmoMode.Move, state.gizmoMode, "Held, it does not do its job")
        workspace.press(Key.DirectionDown)
        workspace.press(Key.DirectionDown)
        workspace.press(Key.Enter)
        assertEquals(SelectToolKind.Circle, state.selectTool)
        assertEquals(GizmoMode.Select, state.gizmoMode)
        workspace.press(Key.G)
        assertEquals(GizmoMode.Move, state.gizmoMode, "The view has the keyboard again")
    }

    @Test fun theMoveKeyHeldOpensItsMenu() = withCubeShown { workspace ->
        val pulls = state.proportionalEdit.enabled
        workspace.hold(Key.G)
        assertEquals(GizmoMode.Select, state.gizmoMode)
        workspace.press(Key.DirectionDown)
        workspace.press(Key.Enter)
        assertEquals(!pulls, state.proportionalEdit.enabled)
    }

    @Test fun theSnapKeysHeldOpenTheirMenu() = withCubeShown { workspace ->
        val before = state.snapSettings
        workspace.hold(Key.Tab, shift = true)
        assertEquals(before, state.snapSettings)
        workspace.press(Key.DirectionDown)
        workspace.press(Key.DirectionDown)
        workspace.press(Key.Enter)
        assertTrue(state.snapSettings.enabled)
        assertTrue(before.target != state.snapSettings.target)
    }

    @Test fun theUnwrapKeyHeldOpensTheMethods() = withCubeShown { workspace ->
        setSceneMacroMode(MacroMode.Uv)
        awaitIdle()
        workspace.draw()
        val method = state.uvPrefs.unwrapMethod
        workspace.hold(Key.U)
        assertEquals(method, state.uvPrefs.unwrapMethod)
        workspace.press(Key.DirectionDown)
        workspace.press(Key.Enter)
        awaitIdle()
        val methods = UvUnwrapMethod.entries
        assertEquals(methods[(methods.indexOf(method) + 1) % methods.size], state.uvPrefs.unwrapMethod)
    }

    @Test fun aKeyThatTheHostHearsStillActsWhenItsToolHasAMenu() = withCubeShown { workspace ->
        setSceneToolMode(ModelToolMode.Sculpt)
        awaitIdle()
        studio.selectBrush(BrushKind.Draw)
        workspace.draw()
        workspace.press(Key.Zero)
        assertEquals(BrushKind.Mask, activeBrush)
    }

    @Test fun aKeyThatThePersonChoseForAToolActsToo() = withCubeShown { workspace ->
        val own = Keymap<KeyCommand>(emptyList(), { null }, {}, false)
        own.assign(Ditto3dKeys.toolMove, KeyChord(KeyCodes.T), Ditto3dKeys.declarations)
        Ditto3dHostHooks.keymap = own
        view.setEditContext(EditContext.Face)
        workspace.draw()
        workspace.press(Key.T)
        assertEquals(GizmoMode.Move, state.gizmoMode)
    }

    @Test fun aKeyPressedJustBeforeAFieldOpensDoesNotStayWaiting() = withCubeShown { workspace ->
        workspace.press(Key.G)
        workspace.keyDown(Key.Q)
        assertTrue(openTransformField())
        workspace.draw()
        assertTrue(TextFocus.typing)
        delay(HELD)
        workspace.keyUp(Key.Q)
        workspace.draw()
        assertEquals(GizmoMode.Move, state.gizmoMode, "The key is the field's by then")
        assertTrue(TextFocus.typing, "No menu took the keyboard")
        workspace.press(Key.Escape)
        assertFalse(TextFocus.typing)
        workspace.press(Key.Q)
        assertEquals(GizmoMode.Select, state.gizmoMode)
    }

    @Test fun theViewHearsKeysAgainOnceAToolIsCancelled() = withCubeShown { workspace ->
        for (tool in listOf(Key.K, Key.G)) {
            view.setEditContext(EditContext.Edge)
            workspace.press(Key.G)
            workspace.press(tool)
            assertTrue(modelingSession.isActive)
            workspace.press(Key.Escape)
            assertFalse(modelingSession.isActive)
            workspace.press(Key.Q)
            assertEquals(GizmoMode.Select, state.gizmoMode)
        }
    }

    /** Down for longer than a hold takes, over and over as the computer sends it, and let go. */
    private suspend fun WorkspaceDriver.hold(key: Key, shift: Boolean = false) {
        keyDown(key, shift = shift)
        draw()
        delay(HELD)
        draw()
        repeat(3) { keyDown(key, shift = shift) }
        keyUp(key, shift = shift)
        draw()
    }

    private fun withCubeShown(test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = documentWithCube(scope)
        try {
            doc.setSceneToolMode(ModelToolMode.MeshEdit)
            doc.state = doc.state.copy(gizmoMode = GizmoMode.Select)
            doc.awaitIdle()
            WorkspaceDriver(doc).use { doc.test(it) }
            doc.awaitIdle()
        } finally {
            doc.close()
            scope.cancel()
        }
    }
}
