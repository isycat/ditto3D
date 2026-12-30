package com.isycat.ditto3d.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.CubePlace
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.FloatingTopBarCluster
import com.isycat.ditto3d.editor.ProjectSettingsDocument
import com.isycat.ditto3d.editor.awaitIdle
import com.isycat.ditto3d.editor.emptyDocument
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import kotlinx.coroutines.runBlocking
import toolkit.ui.NOTICE_TOP
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

private const val UNDER_THE_MODES = 8f

/** The window's notices, as the one that offers recovered work, leave the modes free to press. */
class NoticePlaceTest {
    @Test
    fun itStandsUnderTheModesInAWindowOfAnyWidth() = runBlocking {
        val doc = emptyDocument(this)
        try {
            for (width in listOf(480, 900, 1600)) {
                assertEquals(modesEnd(doc, width) + UNDER_THE_MODES, noticeTop(doc).value, "In a window $width wide")
            }
        } finally {
            doc.awaitIdle()
        }
    }

    @Test
    fun itStandsUnderTheTitleBarWhereThereAreNoModes() = runBlocking {
        assertEquals(NOTICE_TOP, noticeTop(null), "The start page")
        val doc = emptyDocument(this)
        try {
            assertEquals(NOTICE_TOP, noticeTop(ProjectSettingsDocument(doc)))
        } finally {
            doc.awaitIdle()
        }
    }

    private fun modesEnd(doc: Ditto3dDocument, width: Int): Float {
        var end = 0f
        SwingUtilities.invokeAndWait {
            val scene = ImageComposeScene(width, 400, Density(1f)) {
                Ditto3dTheme {
                    Box(Modifier.fillMaxWidth()) {
                        FloatingTopBarCluster(
                            doc = doc,
                            menus = doc.commands(),
                            nodesMenu = { emptyList() },
                            setToolMode = {},
                            setMacroMode = {},
                            leftInset = FLOATING_PANEL_GAP,
                            rightInset = FLOATING_PANEL_GAP,
                            cubeRoom = FLOATING_PANEL_GAP,
                            cubeAt = CubePlace.TopRight,
                            buttonRoom = FLOATING_PANEL_GAP,
                            placement = TopMenuPlacement.NextToModePill,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = FLOATING_PANEL_GAP)
                                .onGloballyPositioned { end = it.boundsInParent().bottom },
                        )
                    }
                }
            }
            try {
                scene.render(0L)
            } finally {
                scene.close()
            }
        }
        return end
    }
}
