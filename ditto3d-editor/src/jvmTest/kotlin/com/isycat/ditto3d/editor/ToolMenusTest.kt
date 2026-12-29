package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuSetting
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.SnapTargetKind
import com.isycat.ditto3d.viewport.PbrChannelSolo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolMenusTest {
    @Test fun theSelectToolsMenuHasItsKindsWhatItReachesAndTheBrushRadius() = withDocument { doc ->
        assertEquals(listOf("Box select", "Brush select", "Lasso select", "Select through"), selectMenu(doc).names())
        doc.view.setGizmoMode(GizmoMode.Move)
        selectMenu(doc).choose("Brush select")
        assertEquals(SelectToolKind.Circle, doc.state.selectTool)
        assertEquals(GizmoMode.Select, doc.state.gizmoMode)
        assertEquals("Brush radius", selectMenu(doc).names().last())
        selectMenu(doc).choose("Select through")
        assertTrue(doc.state.viewportPrefs.xraySelection)
    }

    @Test fun movesMenuHasProportionalEdit() = withDocument { doc ->
        assertEquals(listOf("Proportional edit", "Connected only", "Radius", "Falloff"), moveMenu(doc).names())
        moveMenu(doc).choose("Proportional edit")
        moveMenu(doc).choose("Connected only")
        assertTrue(doc.state.proportionalEdit.enabled && doc.state.proportionalEdit.connectedOnly)
    }

    @Test fun theMagnetsMenuHasTheGridStepForTheGridAlone() = withDocument { doc ->
        Ditto3dModelingTool.setSnapTarget(doc, SnapTargetKind.Grid)
        assertEquals(listOf("Grid", "Vertex", "Edge", "Face", "Grid step"), snapMenu(doc).names())
        snapMenu(doc).choose("Edge")
        assertEquals(SnapTargetKind.Edge, doc.state.snapSettings.target)
        assertEquals(listOf("Grid", "Vertex", "Edge", "Face"), snapMenu(doc).names())
    }

    @Test fun paintHiddenInSculptStaysHiddenThereAndNowhereElse() = withDocument { doc ->
        fun showsPaint(macro: MacroMode, tool: ModelToolMode) = doc.showsPaint(doc.state.copy(macroMode = macro, toolMode = tool))
        doc.state = doc.state.copy(macroMode = MacroMode.Model, toolMode = ModelToolMode.Sculpt)
        doc.view.togglePaint()
        doc.view.updateShading(ShadingMode.MatCap)
        assertFalse(showsPaint(MacroMode.Model, ModelToolMode.Sculpt))
        assertTrue(showsPaint(MacroMode.Model, ModelToolMode.MeshEdit))
        assertTrue(showsPaint(MacroMode.Model, ModelToolMode.Paint))
        assertTrue(showsPaint(MacroMode.Rig, ModelToolMode.Sculpt))
        doc.view.setChannelSolo(PbrChannelSolo.Roughness)
        assertTrue(showsPaint(MacroMode.Model, ModelToolMode.Sculpt))
        doc.view.setChannelSolo(PbrChannelSolo.Lit)
        doc.view.togglePaint()
        assertTrue(showsPaint(MacroMode.Model, ModelToolMode.Sculpt))
    }

    private fun List<MenuEntry>.names() = mapNotNull { (it as? MenuItem)?.text ?: (it as? MenuSetting)?.text }

    private fun List<MenuEntry>.choose(name: String) = filterIsInstance<MenuItem>().single { it.text == name }.onClick()

    private fun withDocument(block: (Ditto3dDocument) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            block(doc)
        } finally {
            doc.close()
            scope.cancel()
        }
    }
}
