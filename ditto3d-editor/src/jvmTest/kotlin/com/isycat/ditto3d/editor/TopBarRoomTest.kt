package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.viewport.Ditto3dTheme
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The strips at the top of the view never lie over each other, over the view cube or over the panels. */
@OptIn(ExperimentalTestApi::class)
class TopBarRoomTest {
    private val usual = Ditto3dPreferencesPages.viewportPrefs

    @AfterTest
    fun putBack() {
        Ditto3dPreferencesPages.viewportPrefs = usual
        sceneLayout.reset()
    }

    @Test
    fun nothingOverlapsWithTheMenusBesideTheModes() = nothingOverlaps(TopMenuPlacement.NextToModePill)

    @Test
    fun nothingOverlapsWithTheMenusAtTheLeft() = nothingOverlaps(TopMenuPlacement.TopLeftAfterHierarchy)

    private fun nothingOverlaps(placement: TopMenuPlacement) {
        for (width in listOf(960, 1100, 1200, 1600)) {
            for (panels in listOf(null, 360, 400, 560).filter { it == null || width - 2 * (it + BESIDE_PANEL) >= LEAST_BAR }) {
                onWorkspace(width, placement, panels) { doc ->
                    for ((name, choose) in MODES) {
                        choose(doc)
                        waitForIdle()
                        val left = panels?.toFloat() ?: LEFT
                        val right = panels?.toFloat() ?: if (width < NARROW) RIGHT_NARROW else RIGHT
                        nothingOverlapsNow("$name, $width wide, panels ${panels ?: "as at first"}", left + EDGE, width - right - EDGE)
                    }
                }
            }
        }
    }

    private fun DesktopComposeUiTest.nothingOverlapsNow(at: String, left: Float, right: Float) {
        val strips = listOfNotNull("modes" to modes(), menus()?.let { "menus" to it })
        val parts = strips + listOfNotNull(cube()?.let { "cube" to it })
        for ((i, one) in parts.withIndex()) {
            for (other in parts.drop(i + 1)) assertTrue(!one.second.overlaps(other.second), "$at: $one lies over $other")
        }
        for ((part, bounds) in strips) assertTrue(bounds.left >= left && bounds.right <= right, "$at: $part at $bounds lies under a panel")
    }

    @Test
    fun theMenusFoldBeforeTheCubeGivesWay() {
        assertEquals(CUBE_BESIDE_BAR to listOf("Add", "Select", "Boolean", "Mesh"), inEdit(1600))
        assertEquals(CUBE_BESIDE_BAR to listOf("Add", "Select", "Boolean", "Mesh"), inEdit(1200))
        assertEquals(CUBE_BESIDE_BAR to listOf("More"), inEdit(1100))
        assertEquals(CUBE_BESIDE_BAR + CUBE_DOWN to listOf("More"), inEdit(960))
    }

    private fun inEdit(width: Int): Pair<Float, List<String>> {
        var found: Pair<Float, List<String>>? = null
        onWorkspace(width) { found = checkNotNull(cube()).top to menuNodes().map { it.label() } }
        return checkNotNull(found)
    }

    @Test
    fun theOneButtonHoldsEveryMenu() = onWorkspace(1100) { doc ->
        onNodeWithContentDescription("More").performClick()
        for (menu in listOf("Add", "Select", "Boolean", "Mesh")) onNodeWithText(menu).assertExists()
        onNodeWithText("Mesh").performClick()
        waitForIdle()
        val missing = doc.commands().first { it.label == "Mesh" }.children.orEmpty().mapNotNull { it.label }.filterNot { shows(it) }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun theModesFoldWhereThePanelsLeaveNoRoomForThem() = onWorkspace(1100, panels = 400) { doc ->
        onNodeWithText("Edit").performClick()
        onNodeWithText("Sculpt").performClick()
        waitForIdle()
        assertEquals(ModelToolMode.Sculpt, doc.state.toolMode)
        assertTrue(shows("Sculpt"))
    }

    private fun onWorkspace(
        width: Int,
        placement: TopMenuPlacement = TopMenuPlacement.NextToModePill,
        panels: Int? = null,
        check: DesktopComposeUiTest.(Ditto3dDocument) -> Unit,
    ) = runBlocking {
        val doc = emptyDocument(this)
        Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState(topMenuPlacement = placement)
        sceneLayout.reset()
        if (panels != null) sceneLayout.saved = "\n\nwidth|Left|$panels\nwidth|Right|$panels"
        try {
            runDesktopComposeUiTest(width, HEIGHT) {
                setContent { Ditto3dTheme { Ditto3dWorkspace(doc) } }
                waitForIdle()
                check(doc)
            }
        } finally {
            doc.awaitIdle()
            doc.close()
        }
    }

    private fun DesktopComposeUiTest.nodes(): List<SemanticsNode> = onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes()

    private fun DesktopComposeUiTest.shows(text: String) =
        text in nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun SemanticsNode.label(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty()

    private fun DesktopComposeUiTest.inBar() = nodes().filter {
        SemanticsActions.OnClick in it.config && it.boundsInRoot.height > 0f &&
            it.boundsInRoot.center.y in EDGE..EDGE + BAR
    }

    /** The modes are tabs, or a button with a name where they are folded; the menus beside that are only icons. */
    private fun DesktopComposeUiTest.modeNodes(): List<SemanticsNode> {
        val named = inBar().filter { it.label() in MODE_NAMES }
        return named.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            .ifEmpty { named.filter { SemanticsProperties.ContentDescription !in it.config } }
    }

    private fun DesktopComposeUiTest.modes(): Rect = modeNodes().map { it.boundsInRoot }.reduce(Rect::and)

    private fun DesktopComposeUiTest.menuNodes(): List<SemanticsNode> {
        val modes = modeNodes().map { it.id }
        return inBar().filter { it.label() in MENU_NAMES && it.id !in modes }
    }

    private fun DesktopComposeUiTest.menus(): Rect? = menuNodes().map { it.boundsInRoot }.reduceOrNull(Rect::and)

    private fun DesktopComposeUiTest.cube(): Rect? = nodes().firstOrNull { it.label() == "View cube" }?.boundsInRoot

    private companion object {
        const val HEIGHT = 800
        const val EDGE = 16f
        const val BAR = 34f
        const val LEFT = 264f
        const val RIGHT = 316f
        const val NARROW = 1100
        const val RIGHT_NARROW = 240f
        const val BESIDE_PANEL = 24
        const val LEAST_BAR = 180
        const val CUBE_BESIDE_BAR = 8f
        const val CUBE_DOWN = 44f
        val MODE_NAMES = setOf("Edit", "Sculpt", "Paint", "UV", "Rig", "Nodes")
        val MENU_NAMES = setOf("Add", "Select", "Boolean", "Mesh", "UV", "Rig", "Nodes", "More")
        val MODES: List<Pair<String, (Ditto3dDocument) -> Unit>> = listOf(
            "Edit" to { it.setSceneToolMode(ModelToolMode.MeshEdit) },
            "Sculpt" to { it.setSceneToolMode(ModelToolMode.Sculpt) },
            "Paint" to { it.setSceneToolMode(ModelToolMode.Paint) },
            "UV" to { it.setSceneMacroMode(MacroMode.Uv) },
            "Rig" to { it.setSceneMacroMode(MacroMode.Rig) },
            "Nodes" to { it.setSceneMacroMode(MacroMode.Nodes) },
        )
    }
}

private infix fun Rect.and(other: Rect) =
    Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
