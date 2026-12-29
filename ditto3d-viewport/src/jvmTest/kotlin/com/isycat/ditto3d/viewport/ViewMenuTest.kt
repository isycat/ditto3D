package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDTH = 800
private const val HEIGHT = 800
private const val FRAME = 16_000_000L

/** The view menu: choices of which one holds are in submenus, and trying them leaves the menu open. */
class ViewMenuTest {
    private var projection by mutableStateOf(ProjectionMode.Orthographic)
    private var shading by mutableStateOf(ShadingMode.SculptClay)
    private var channel by mutableStateOf(PbrChannelSolo.Lit)
    private var paint by mutableStateOf(true)
    private var resets = 0
    private var nanos = 0L

    @Test fun choicesOfWhichOneHoldsAreInSubmenusNamedAfterTheSet() {
        val rows = viewMenuEntries(actions()).filterIsInstance<MenuItem>()
        val withSubmenu = rows.filter { it.submenu != null }
        assertEquals(listOf("Projection", "Orbit around", "Shading", "Channel"), withSubmenu.names())
        assertEquals(List(4) { "" }, withSubmenu.map { it.detail })
        assertEquals(listOf("Selection", "Cursor", "View"), rows.submenu("Orbit around").names())
        assertEquals(listOf("Studio PBR", "Sculpt clay", "Simple solid", "MatCap", "Wireframe", "X-Ray"), rows.submenu("Shading").names())
    }

    @Test fun faceOnIsOfferedOnlyWithOrthoFaces() {
        fun names() = viewMenuEntries(actions()).filterIsInstance<MenuItem>().submenu("Projection").names()
        assertEquals(3, names().size)
        projection = ProjectionMode.PerspectiveWithOrthoFaces
        assertEquals("Ortho when orbited face-on", names().last())
        assertEquals(4, names().size)
    }

    @Test fun choicesAreTriedOneAfterAnotherInTheOpenMenu() = opened {
        keys(listOf(Key.DirectionDown, Key.DirectionRight, Key.DirectionDown, Key.Enter))
        assertEquals(ProjectionMode.Perspective, projection)
        keys(listOf(Key.DirectionDown, Key.Enter))
        assertEquals(ProjectionMode.PerspectiveWithOrthoFaces, projection)
        keys(listOf(Key.DirectionLeft, Key.DirectionDown, Key.DirectionDown, Key.DirectionRight))
        keys(listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionDown, Key.Enter))
        assertEquals(ShadingMode.MatCap, shading)
        keys(listOf(Key.DirectionLeft, Key.DirectionDown, Key.DirectionDown, Key.Enter))
        assertEquals(false, paint)
        keys(listOf(Key.Enter))
        assertEquals(true, paint)
    }

    @Test fun escapeClosesItAndKeepsTheLastChoice() = opened {
        keys(listOf(Key.DirectionDown, Key.DirectionRight, Key.DirectionDown, Key.Enter, Key.Escape, Key.Escape))
        keys(listOf(Key.DirectionDown, Key.Enter))
        assertEquals(ProjectionMode.Perspective, projection)
    }

    @Test fun resettingTheViewClosesIt() = opened {
        keys(listOf(Key.MoveEnd, Key.Enter))
        assertEquals(1, resets)
        keys(listOf(Key.MoveEnd, Key.Enter))
        assertEquals(1, resets)
    }

    private fun opened(use: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(WIDTH, HEIGHT, Density(1f)) {
            Ditto3dTheme {
                Box(Modifier.fillMaxSize()) { ViewportViewMenu(actions(), Modifier.align(Alignment.BottomEnd)) }
            }
        }
        try {
            scene.render(0L)
            val eye = Offset(WIDTH - 12f, HEIGHT - 12f)
            scene.sendPointerEvent(PointerEventType.Move, eye)
            val held = PointerButtons(isPrimaryPressed = true)
            scene.sendPointerEvent(PointerEventType.Press, eye, buttons = held, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, eye, buttons = PointerButtons(), button = PointerButton.Primary)
            scene.frames()
            scene.use()
        } finally {
            scene.close()
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun ImageComposeScene.keys(keys: List<Key>) = keys.forEach { key ->
        sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames()
    }

    private fun ImageComposeScene.frames() = repeat(3) {
        nanos += FRAME
        render(nanos)
    }

    private fun List<MenuItem>.submenu(name: String) = single { it.text == name }.submenu?.invoke().orEmpty()

    private fun List<MenuEntry>.names() = filterIsInstance<MenuItem>().map { it.text }

    private fun actions() = ViewMenuActions(
        projection = projection,
        orthoWhenFaceOn = false,
        orbitAbout = OrbitAbout.Cursor,
        shading = shading,
        channelSolo = channel,
        showPaint = paint,
        showGrid = true,
        labels = ViewMenuLabels(channelLabels = mapOf(PbrChannelSolo.Lit to "Lit")),
        onSetProjection = { projection = it },
        onToggleOrthoWhenFaceOn = {},
        onSetOrbitAbout = {},
        onSetShading = { shading = it },
        onSetChannelSolo = { channel = it },
        onTogglePaint = { paint = !paint },
        onToggleGrid = {},
        onResetView = { resets++ },
    )
}
