package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertTrue

private val ON_BALL = Offset(760f, 480f)

/** The wheel over a ball of radius 1 in every mode, with the real kernel. */
class WheelInWorkspaceTest {
    @Test
    fun edit() = comesNearerAndStaysOutside { studio.setToolMode(ModelToolMode.MeshEdit) }

    @Test
    fun sculpt() = comesNearerAndStaysOutside { studio.setToolMode(ModelToolMode.Sculpt) }

    @Test
    fun paint() = comesNearerAndStaysOutside { studio.setToolMode(ModelToolMode.Paint) }

    @Test
    fun rig() = comesNearerAndStaysOutside { setSceneMacroMode(MacroMode.Rig) }

    @Test
    fun uv() = comesNearerAndStaysOutside {
        setSceneMacroMode(MacroMode.Uv)
        uvViews.swapped = true
    }

    private fun comesNearerAndStaysOutside(mode: Ditto3dDocument.() -> Unit) = onWindowThread {
        val scope = windowScope()
        val doc = emptyDocument(scope)
        try {
            val id = doc.primitives.sphere(1f)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Ball"))
            doc.selectObject(id)
            doc.mode()
            doc.awaitIdle()
            WorkspaceDriver(doc).use { workspace ->
                val away = doc.camera.eye.length() - 1f
                workspace.move(ON_BALL)
                workspace.wheel(ON_BALL, away = 6)
                doc.awaitIdle()
                val near = doc.camera.eye.length() - 1f
                assertTrue(near in away * 0.35f..away * 0.65f, "From $away to $near")
                repeat(8) {
                    workspace.wheel(ON_BALL, away = 5)
                    doc.awaitIdle()
                    assertTrue(doc.camera.eye.length() > 1f, "eye at ${doc.camera.eye}")
                }
            }
        } finally {
            doc.uvViews.swapped = false
            doc.close()
            scope.cancel()
        }
    }
}
