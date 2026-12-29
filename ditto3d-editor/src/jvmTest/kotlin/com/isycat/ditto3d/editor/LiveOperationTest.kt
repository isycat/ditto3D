package com.isycat.ditto3d.editor

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.core.ModelToolMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val BESIDE = 0.001f
private const val ON_MODEL = 0.5f

/** Operations with a panel: the result shows while the panel is open, and is one undo step or none. */
@OptIn(InternalComposeUiApi::class)
class LiveOperationTest {
    @Test fun theResultShowsWhileThePanelIsOpenAndIsOneStep() = scene {
        val before = triangles()
        val steps = steps()
        doc.openActionTool(ActionToolKind.Decimate) { it.copy(decimateRatio = 0.5f) }
        settle()
        val half = triangles()
        assertTrue(half < before)
        assertEquals(half, doc.faceGroups.sumOf { it.faceCount }, "The groups' panel counts the faces there are now")
        for (ratio in listOf(0.4f, 0.3f, 0.2f)) doc.setActionTool(assertNotNull(doc.activeActionTool).copy(decimateRatio = ratio))
        settle()
        val fifth = triangles()
        assertTrue(fifth < half)
        press(Key.Enter)
        settle()
        assertNull(doc.activeActionTool)
        assertEquals(fifth, triangles())
        assertEquals(steps + 1, steps())
        doc.undo.undo()
        settle()
        assertEquals(before, triangles())
        doc.undo.redo()
        settle()
        assertEquals(fifth, triangles())
    }

    @Test fun cancelLeavesNoTrace() = scene {
        val before = triangles()
        val steps = steps()
        for (kind in ActionToolKind.entries) {
            doc.openActionTool(kind)
            settle()
            press(Key.Escape)
            settle()
            assertNull(doc.activeActionTool)
            assertEquals(before, triangles(), kind.title)
            assertEquals(steps, steps(), kind.title)
            assertFalse(doc.undo.canRedo, kind.title)
        }
    }

    @Test fun aClickBesideTheModelAppliesAndOneOnItDoesNothing() = scene {
        val before = triangles()
        doc.openActionTool(ActionToolKind.Decimate)
        settle()
        click(ON_MODEL)
        assertNotNull(doc.activeActionTool)
        click(BESIDE)
        assertNull(doc.activeActionTool)
        assertTrue(triangles() < before)
        assertTrue(meshId in doc.state.selectedIds, "The click only applies")
    }

    @Test fun theSameToolAgainAndAnotherToolKeepWhatShows() = scene {
        val steps = steps()
        doc.openActionTool(ActionToolKind.Solidify)
        settle()
        val solid = triangles()
        doc.openActionTool(ActionToolKind.Solidify)
        settle()
        assertNull(doc.activeActionTool)
        assertEquals(solid, triangles())
        assertEquals(steps + 1, steps())

        doc.openActionTool(ActionToolKind.Decimate)
        settle()
        val fewer = triangles()
        doc.openActionTool(ActionToolKind.SmoothMesh)
        settle()
        assertEquals(ActionToolKind.SmoothMesh, doc.activeActionTool?.kind)
        assertEquals(fewer, triangles())
        doc.cancelActionTool()
        settle()
        assertEquals(steps + 2, steps())
    }

    @Test fun undoWhileThePanelIsOpenTakesTheOperationBack() = scene {
        val before = triangles()
        doc.openActionTool(ActionToolKind.Decimate)
        settle()
        doc.undo.undo()
        settle()
        assertEquals(before, triangles())
        assertNull(doc.activeActionTool)
    }

    @Test fun aModeChangeKeepsWhatShows() = scene {
        val before = triangles()
        doc.openActionTool(ActionToolKind.Decimate)
        settle()
        doc.setSceneMacroMode(MacroMode.Uv)
        settle()
        assertNull(doc.activeActionTool)
        assertTrue(triangles() < before)
    }

    @Test fun transferredDataShowsAndCancelPutsItBack() = scene {
        val other = doc.primitives.cube(2f)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(other, "Other"), select = false)
        val steps = steps()
        doc.openEditTool(DataTransfer(meshId).also { it.flags = MeshTransferFlags.NORMALS })
        settle()
        assertEquals(steps + 1, steps())
        press(Key.Escape)
        settle()
        assertNull(doc.editTool)
        assertEquals(steps, steps())

        doc.openEditTool(DataTransfer(meshId))
        settle()
        click(BESIDE)
        assertNull(doc.editTool)
        assertEquals(steps + 1, steps())
    }

    private fun scene(block: suspend ArtistScene.() -> Unit) = ArtistScene.paint({ it.primitives.sphere() }) {
        doc.studio.setToolMode(ModelToolMode.MeshEdit)
        settle()
        block()
    }

    private fun ArtistScene.triangles(): Int = checkNotNull(doc.state.objectById(meshId)).triangleCount

    private fun ArtistScene.steps(): Int = doc.undo.history.size

    private suspend fun ArtistScene.click(at: Float) {
        doc.interaction.onPrimaryClick(at, at, shift = false, ctrl = false)
        settle()
    }

    private fun ArtistScene.press(key: Key) = assertTrue(handleDitto3dKeyEvent(doc, KeyEvent(key, KeyEventType.KeyDown)))
}
