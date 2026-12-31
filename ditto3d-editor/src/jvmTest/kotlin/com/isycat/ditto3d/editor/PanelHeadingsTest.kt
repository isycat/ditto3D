package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.isycat.compose.ditto.DittoWords
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.FLOATING_PANEL_GAP
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val WIDTH = 1200
private const val HEIGHT = 3600

/** The arrow stands in the middle of a box of 32 that ends 4 before the panel's side. */
private const val ARROW_FROM_SIDE = 20f
private const val ARROW_REACH = 9
private const val INK = 0.05f

/** Every floating panel shows by an arrow that it folds, folds at a press on its heading, and lights under the pointer. */
@OptIn(ExperimentalTestApi::class)
class PanelHeadingsTest {
    @Test
    fun inEdit() = headings(empty = setOf(PanelKey.Modifiers, PanelKey.FaceGroups)) {
        setSceneToolMode(ModelToolMode.MeshEdit)
        symmetryPanelOpen = true
    }

    @Test
    fun aPanelThatHasItsFirstItemHasItsArrow() = headings {
        setSceneToolMode(ModelToolMode.MeshEdit)
        addObjectModifier(checkNotNull(state.activeObjectId), ObjectModifierKind.Mirror)
    }

    @Test
    fun ofACurve() = headings(empty = setOf(PanelKey.Modifiers, PanelKey.FaceGroups)) {
        setSceneToolMode(ModelToolMode.MeshEdit)
        Ditto3dOrganicBlocking.addBezierCurve(this)
    }

    @Test
    fun inSculpt() = headings(empty = setOf(PanelKey.SculptFaceGroups)) {
        setSceneToolMode(ModelToolMode.Sculpt)
        activeBrush = BrushKind.FaceSet
        addSculptLayer()
    }

    @Test
    fun inSculptWithoutLayers() = headings(empty = setOf(PanelKey.SculptLayers)) { setSceneToolMode(ModelToolMode.Sculpt) }

    @Test
    fun inPaint() = headings { setSceneToolMode(ModelToolMode.Paint) }

    @Test
    fun ofAFillLayer() = headings {
        setSceneToolMode(ModelToolMode.Paint)
        paint.addFillLayer()
    }

    @Test
    fun inUv() = headings { setSceneMacroMode(MacroMode.Uv) }

    @Test
    fun inRigWithoutBones() = headings(empty = setOf(PanelKey.RigShapeKeys)) { setSceneMacroMode(MacroMode.Rig) }

    @Test
    fun ofABone() = headings(empty = setOf(PanelKey.RigShapeKeys)) {
        setSceneMacroMode(MacroMode.Rig)
        studio.addSkeletonBone()
    }

    @Test
    fun ofTheWeightBrush() = headings(empty = setOf(PanelKey.RigShapeKeys)) {
        setSceneMacroMode(MacroMode.Rig)
        studio.addSkeletonBone()
        awaitIdle()
        Ditto3dRigWeightOps.setSubMode(this, RigSubMode.WeightPaint)
    }

    @Test
    fun inNodes() = headings { setSceneMacroMode(MacroMode.Nodes) }

    /** Checks the panels that show after [prepare], of which only those in [empty] have nothing in them. */
    private fun headings(empty: Set<PanelKey> = emptySet(), prepare: suspend Ditto3dDocument.() -> Unit) =
        ArtistScene.paint({ it.primitives.cube(2f) }) {
            doc.prepare()
            doc.awaitIdle()
            val places = firstPanelPlaces()
            for (key in PanelKey.entries) places.fold(key.name, false)
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent { Ditto3dTheme { PanelArea(places, workspacePanels(doc), Modifier.fillMaxSize(), PANEL_MARGINS) } }
                waitForIdle()
                val shown = workspacePanels(doc)
                assertEquals(empty.map { it.name }.toSet(), shown.filter { it.empty }.map { it.key }.toSet())
                for (panel in shown) if (panel.empty) checkBare(panel) else checkFolding(panel)
            }
        }

    private fun DesktopComposeUiTest.checkBare(panel: PanelSpec) {
        assertEquals(0, stops(panel).size, "${panel.title} has nothing to fold")
        val heading = onNodeWithText(panel.title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(picture().hasInkAtItsEnd(panel, heading), "The plus of ${panel.title} stands at the edge, where others have their arrow")
        checkLight(panel, heading)
    }

    private fun DesktopComposeUiTest.checkFolding(panel: PanelSpec) {
        val heading = stops(panel).single()
        checkLight(panel, heading)
        for (says in listOf(DittoWords().fold, DittoWords().open)) {
            assertEquals(1, onAllNodes(names(panel) and hasStateDescription(says)).fetchSemanticsNodes().size, "${panel.title}: $says")
            assertTrue(picture().hasInkAtItsEnd(panel, heading), "${panel.title} has its arrow: $says")
            onRoot().performMouseInput { click(heading.center) }
            waitForIdle()
        }
    }

    private fun DesktopComposeUiTest.checkLight(panel: PanelSpec, heading: Rect) {
        val edge = Offset(heading.center.x, heading.center.y - LIGHT_ABOVE_MIDDLE)
        val dark = picture().at(edge)
        onRoot().performMouseInput { moveTo(heading.center) }
        waitForIdle()
        assertNotEquals(dark, picture().at(edge), "${panel.title} lights under the pointer")
        onRoot().performMouseInput { moveTo(AWAY) }
        waitForIdle()
        assertEquals(dark, picture().at(edge), "${panel.title} is dark again")
    }

    private fun DesktopComposeUiTest.stops(panel: PanelSpec): List<Rect> = listOf(DittoWords().fold, DittoWords().open).flatMap { says ->
        onAllNodes(names(panel) and hasStateDescription(says)).fetchSemanticsNodes().map { it.boundsInRoot }
    }

    private fun names(panel: PanelSpec) = hasContentDescription(panel.title)

    private fun DesktopComposeUiTest.picture(): PixelMap = onRoot().captureToImage().toPixelMap()

    private fun PixelMap.at(place: Offset) = this[place.x.toInt(), place.y.toInt()]

    /** Whether something lighter than the heading's ground is drawn at its end: the arrow of [panel], or the plus of an empty one. */
    private fun PixelMap.hasInkAtItsEnd(panel: PanelSpec, heading: Rect): Boolean {
        val side = when (PanelKey.valueOf(panel.key).side) {
            Edge.Left -> FLOATING_PANEL_GAP.value + firstPanelPlaces().width(Edge.Left).value
            else -> WIDTH - FLOATING_PANEL_GAP.value
        }
        val middle = Offset(side - ARROW_FROM_SIDE, heading.center.y)
        val ground = at(middle - Offset(0f, ARROW_REACH + 1f)).luminance()
        return (-ARROW_REACH..ARROW_REACH).any { x ->
            (-ARROW_REACH..ARROW_REACH).any { y -> at(middle + Offset(x.toFloat(), y.toFloat())).luminance() > ground + INK }
        }
    }

    private companion object {
        /** Just under the top edge of a heading of 36. */
        const val LIGHT_ABOVE_MIDDLE = 14f
        val AWAY = Offset(WIDTH / 2f, HEIGHT - 10f)
    }
}
