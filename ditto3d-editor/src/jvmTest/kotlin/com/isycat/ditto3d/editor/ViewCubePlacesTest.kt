package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.viewport.Ditto3dTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The view cube at each of its six places: how it gets there, and that nothing which is pressed or read lies over it. */
@OptIn(ExperimentalTestApi::class)
class ViewCubePlacesTest {
    @AfterTest
    fun putBack() = sceneLayout.reset()

    @Test
    fun nothingLiesOverTheCubeInAWideWindow() = nothingLiesOverIt(1600, 1000)

    @Test
    fun nothingLiesOverTheCubeInANarrowWindow() = nothingLiesOverIt(1100, 800)

    @Test
    fun nothingLiesOverTheCubeInTheSmallestWindow() = nothingLiesOverIt(960, 640)

    @Test
    fun theBarOfTheToolsKeepsClearOfTheCube() = onWorkspace(1200, 800) { doc ->
        doc.setSceneToolMode(ModelToolMode.Sculpt)
        for (bar in BarPlace.At.entries - BarPlace.At.Free) {
            sceneLayout.saved = "$bar|0.0|0.0\n"
            for (place in CubePlace.entries) assertClear(place, "bar at $bar")
        }
    }

    /** Panels at the foot of a side leave its top free, and the other way round: only where they come to it does a thing make way. */
    @Test
    fun nothingLiesOverTheCubeWithPanelsAtTheFoot() {
        for ((width, height) in listOf(1600 to 1000, 960 to 640)) {
            onWorkspace(width, height) { doc ->
                for ((name, choose) in MODES) {
                    choose(doc)
                    waitForIdle()
                    val stand = sceneLayout.places.saved.lines().filter { !it.startsWith("low|") }
                    val low = PanelKey.entries.filterIndexed { at, _ -> at % 2 == 0 }.map { "low|$it" }
                    sceneLayout.saved = (listOf("", "") + stand + low).joinToString("\n")
                    for (place in CubePlace.entries) assertClear(place, "$name, panels at the foot, $width wide")
                }
            }
        }
    }

    @Test
    fun aDragTakesTheCubeToEveryPlaceAndTurnsNothing() = withWorkspace { workspace ->
        val before = camera
        var from = MIDDLES.getValue(CubePlace.TopRight)
        val steps = listOf(
            CubePlace.TopLeft to Offset(330f, 120f),
            CubePlace.Top to Offset(790f, 200f),
            CubePlace.BottomRight to Offset(1230f, 800f),
            CubePlace.Bottom to Offset(800f, 760f),
            CubePlace.BottomLeft to Offset(300f, 900f),
            CubePlace.TopRight to Offset(1200f, 60f),
        )
        for ((place, to) in steps) {
            workspace.drag((0..DRAG_STEPS).map { from + (to - from) * (it / DRAG_STEPS.toFloat()) })
            assertEquals(place, sceneLayout.cube)
            from = MIDDLES.getValue(place)
        }
        assertEquals(before, camera, "A drag never turns the view")
        workspace.click(MIDDLES.getValue(CubePlace.TopRight))
        assertNotEquals(before, camera, "A press still does")
    }

    @Test
    fun theCubeOfEveryWindowGoesBackWithTheLayout() = onWorkspace(1200, 800) {
        val first = cube()
        sceneLayout.cube = CubePlace.Bottom
        waitForIdle()
        assertNotEquals(first, cube())
        sceneLayout.reset()
        waitForIdle()
        assertEquals(first, cube())
    }

    private fun nothingLiesOverIt(width: Int, height: Int) = onWorkspace(width, height) { doc ->
        for ((name, choose) in MODES) {
            choose(doc)
            for (place in CubePlace.entries) assertClear(place, name)
        }
    }

    private fun DesktopComposeUiTest.assertClear(place: CubePlace, at: String) {
        sceneLayout.cube = place
        waitForIdle()
        val cube = cube()
        val root = nodes().first().boundsInRoot
        assertTrue(cube.top >= 0 && cube.left >= 0 && cube.right <= root.right && cube.bottom <= root.bottom, "$at, $place: $cube")
        val said = nodes().filter { it.config.contains(SemanticsActions.OnClick) || it.config.contains(SemanticsProperties.Text) }
        val over = said.filter { it.label() != CUBE && it.boundsInRoot.overlaps(cube) }
        assertEquals(emptyList(), over.map { "${it.label()} ${it.boundsInRoot}" }, "$at, $place, cube at $cube")

        // A small view beside it has a smaller one of its own.
        val eye = said.filter { it.label() == EYE }.maxBy { it.size.width }
        val overEye = said.filter { it.id != eye.id && it.boundsInRoot.overlaps(eye.boundsInRoot) }
        assertEquals(emptyList(), overEye.map { "${it.label()} ${it.boundsInRoot}" }, "$at, $place, eye at ${eye.boundsInRoot}")
        if (place == CubePlace.BottomRight) assertEquals(eye.boundsInRoot.center.x, cube.center.x, 1f, "$at: on one line with the eye")

        val symmetry = said.firstOrNull { it.label() == SYMMETRY } ?: return
        val button = symmetry.boundsInRoot
        val lies = said.filter { it.id != symmetry.id && it.boundsInRoot.overlaps(button) }
        assertEquals(emptyList(), lies.map { "${it.label()} ${it.boundsInRoot}" }, "$at, $place, symmetry at $button")
        assertTrue(button.center.x > root.width / 2 && button.center.y < root.height / 3, "$at, $place: it stays at the top right")
    }

    /** Runs [check] on a workspace with a mesh that is chosen, so that every panel is there. */
    private fun onWorkspace(width: Int, height: Int, check: DesktopComposeUiTest.(Ditto3dDocument) -> Unit) = runBlocking {
        val doc = emptyDocument(this)
        sceneLayout.reset()
        doc.primitives.sphere()
        doc.awaitIdle()
        try {
            runDesktopComposeUiTest(width, height) {
                setContent { Ditto3dTheme { Ditto3dWorkspace(doc) } }
                waitForIdle()
                check(doc)
            }
        } finally {
            doc.uvViews.reset()
            doc.nodeViews.reset()
            doc.awaitIdle()
            doc.close()
        }
    }

    private fun withWorkspace(test: suspend Ditto3dDocument.(WorkspaceDriver) -> Unit) = onWindowThread {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = emptyDocument(scope)
        try {
            doc.primitives.sphere()
            doc.awaitIdle()
            WorkspaceDriver(doc).use { doc.test(it) }
        } finally {
            doc.awaitIdle()
            doc.close()
            scope.cancel()
        }
    }

    private fun DesktopComposeUiTest.nodes(): List<SemanticsNode> = onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes()

    private fun DesktopComposeUiTest.cube(): Rect {
        val cube = nodes().first { it.label() == CUBE }
        return Rect(cube.positionInRoot, Size(cube.size.width.toFloat(), cube.size.height.toFloat()))
    }

    private fun SemanticsNode.label(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty()

    private companion object {
        const val CUBE = "View cube"
        const val EYE = "View"
        const val SYMMETRY = "Symmetry settings"
        const val DRAG_STEPS = 12
        val MIDDLES = mapOf(
            CubePlace.TopLeft to Offset(348f, 68f),
            CubePlace.Top to Offset(800f, 120f),
            CubePlace.TopRight to Offset(1200f, 68f),
            CubePlace.BottomLeft to Offset(76f, 868f),
            CubePlace.Bottom to Offset(800f, 868f),
            CubePlace.BottomRight to Offset(1524f, 868f),
        )
        val MODES: List<Pair<String, (Ditto3dDocument) -> Unit>> = listOf(
            "Edit" to { it.setSceneToolMode(ModelToolMode.MeshEdit) },
            "Sculpt" to { it.setSceneToolMode(ModelToolMode.Sculpt) },
            "Paint" to { it.setSceneToolMode(ModelToolMode.Paint) },
            "UV" to {
                it.setSceneMacroMode(MacroMode.Uv)
                it.uvViews.swapped = true
            },
            "Rig" to { it.setSceneMacroMode(MacroMode.Rig) },
            "Nodes" to {
                it.setSceneMacroMode(MacroMode.Nodes)
                it.nodeViews.swapped = true
            },
        )
    }
}
