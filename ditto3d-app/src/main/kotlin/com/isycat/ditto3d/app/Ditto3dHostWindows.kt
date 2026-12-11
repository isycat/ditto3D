package com.isycat.ditto3d.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.LocalMotion
import com.isycat.ditto3d.viewport.Motion
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.frame.DetachedPanel
import com.isycat.editormodule.frame.HOST_SHORTCUTS
import com.isycat.editormodule.frame.HostScreen
import com.isycat.editormodule.frame.ShortcutsWindow
import com.isycat.editormodule.frame.hostPreferencesPages
import com.isycat.editormodule.frame.shortcutGroups
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.hostKey
import com.isycat.editormodule.host.hostKeys
import com.isycat.editormodule.host.hostSearchables
import com.isycat.editormodule.host.hostTitle
import toolkit.appshell.FileTypesOffer
import toolkit.appshell.PreferencesPage
import toolkit.appshell.SavePrompt
import toolkit.text.loc
import toolkit.ui.CustomTitleBar
import toolkit.ui.EditorTheme
import toolkit.ui.LocalCommandFailures
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.OffScreen
import toolkit.ui.QuickSearchLayer
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppWindow
import toolkit.ui.host.AppWindowScope
import toolkit.ui.host.SceneWindow
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.Color as AwtColor

private const val FINDS_RECENT = "files opened lately"
private const val TORN_GRIP_X = 140
private const val TORN_GRIP_Y = 20
private const val TORN_WIDTH = 1200
private const val TORN_HEIGHT = 800

/**
 * Desktop window host matching `com.isycat.editormodule.frame.HostWindows`, except [Ditto3dTheme]
 * is applied **inside** [EditorTheme] so `LocalColors` (title bar, active tab accent stripe, search box,
 * Start Page, quick search, menus, and Preferences pages) stays in `dittoCAD`'s exact indigo-obsidian +
 * lavender palette (`#111118` / `#1D1C28` / `#BCB1F1`) instead of reverting to `EditorTheme`'s blue default.
 */
@Composable
fun Ditto3dHostWindows(
    state: HostDocuments,
    program: EditorProgram,
    windowState: WindowState,
    icon: Painter? = null,
    fileTypes: FileTypesOffer? = null,
    motion: Motion? = null,
    main: @Composable AppWindowScope.() -> Unit = {},
) {
    var searching by remember { mutableStateOf(false) }
    val search = remember(state) {
        {
            state.lookForFiles()
            searching = true
        }
    }

    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat()) {
        val onClose = remember(state) { { state.quit() } }
        AppWindow(
            onCloseRequest = onClose,
            state = windowState,
            title = hostTitle(program, state.workspace),
            icon = icon,
            focusable = !OffScreen.running,
            onKeyEvent = hostKeys(state, search),
            ownTitleBar = true,
        ) {
            main()
            Ditto3dHostFrame(
                state = state,
                program = program,
                torn = null,
                windowState = windowState,
                search = search,
                searching = searching,
                fileTypes = fileTypes,
                motion = motion,
                onSearched = { searching = false },
            )
            if (state.preferencesOpen) {
                val pages = remember(state, program) {
                    hostPreferencesPages(state, program).map { page ->
                        PreferencesPage(
                            title = page.title,
                            icon = page.icon,
                            description = page.description,
                            id = page.id,
                        ) { modifier ->
                            Ditto3dTheme { page.content(modifier) }
                        }
                    }
                }
                Ditto3dPreferencesWindow(
                    pages = pages,
                    icon = icon,
                    focusable = !OffScreen.running,
                    onClose = { state.preferencesOpen = false },
                )
            }
            if (state.shortcutsOpen) {
                ShortcutsWindow(
                    keymap = state.settings.keymap,
                    groups = shortcutGroups(HOST_SHORTCUTS, state.extensions.shortcuts),
                    focusable = !OffScreen.running,
                    onClose = { state.shortcutsOpen = false },
                )
            }
        }

        for (panel in state.docks.detached.toList()) {
            val panelIcon = icon ?: rememberVectorPainter(panel.icon)
            DetachedPanel(
                panel = panel,
                docks = state.docks,
                title = panel.title.loc,
                icon = panelIcon,
            ) {
                CompositionLocalProvider(LocalCommandFailures provides state.log.failures, LocalMotion provides motion) {
                    Ditto3dTheme {
                        panel.panel.Content(state.panelPlace, androidx.compose.ui.Modifier)
                    }
                }
            }
        }

        for (torn in state.windows.windows.toList()) {
            val position = OffScreen.position(
                torn.at?.let { WindowPosition.Absolute((it.x - TORN_GRIP_X).dp, (it.y - TORN_GRIP_Y).dp) }
                    ?: WindowPosition.PlatformDefault,
            )
            val tornState = rememberWindowState(position = position, size = DpSize(TORN_WIDTH.dp, TORN_HEIGHT.dp))
            val closeTorn = remember(state, torn) { { state.closeWindow(torn) } }
            AppWindow(
                onCloseRequest = closeTorn,
                state = tornState,
                title = hostTitle(program, state.workspace),
                icon = icon,
                focusable = !OffScreen.running,
                onKeyEvent = hostKeys(state, search),
                ownTitleBar = true,
            ) {
                Ditto3dHostFrame(
                    state = state,
                    program = program,
                    torn = torn,
                    windowState = tornState,
                    search = search,
                    searching = searching,
                    fileTypes = null,
                    motion = motion,
                    onSearched = { searching = false },
                )
            }
        }
    }
}

@Composable
private fun AppWindowScope.Ditto3dHostFrame(
    state: HostDocuments,
    program: EditorProgram,
    torn: TabWindow<EditorDocument>?,
    windowState: WindowState,
    search: () -> Unit,
    searching: Boolean,
    fileTypes: FileTypesOffer?,
    motion: Motion?,
    onSearched: () -> Unit,
) {
    val frame = window
    DisposableEffect(frame) {
        val bg = AwtColor(Ditto3dTheme.colors.window.toArgb())
        frame.background = bg
        frame.contentPane?.background = bg
        val dispatcher = KeyEventDispatcher { event ->
            val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow
            if (owner !== frame) return@KeyEventDispatcher false
            val focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
            val drawsInterface = focused != null && SceneWindow.drawsInterface(focused)
            hostKey(state, event, drawsInterface, search)
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
        onDispose {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher)
        }
    }

    DisposableEffect(frame, state, torn) {
        val listener = object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent?) {
                state.active = torn
            }
        }
        frame.addWindowListener(listener)
        onDispose { frame.removeWindowListener(listener) }
    }

    val raised = torn?.raised ?: state.windows.mainRaised
    LaunchedEffect(raised) {
        if (raised > 0) frame.toFront()
    }

    var ownTitleBarInstalled by remember { mutableStateOf(false) }
    DisposableEffect(frame) {
        val opener = object : WindowAdapter() {
            override fun windowOpened(e: WindowEvent?) {
                ownTitleBarInstalled = CustomTitleBar.install(frame)
            }
        }
        frame.addWindowListener(opener)
        if (frame.isDisplayable) {
            ownTitleBarInstalled = CustomTitleBar.install(frame)
        }
        onDispose { frame.removeWindowListener(opener) }
    }

    CompositionLocalProvider(LocalCommandFailures provides state.log.failures, LocalMotion provides motion) {
        EditorTheme {
            Ditto3dTheme {
                TitleBar(Theme.colors.header)
                HostScreen(
                    state = state,
                    program = program,
                    window = frame.takeIf { ownTitleBarInstalled },
                    windowState = windowState,
                    onSearch = search,
                    searching = searching,
                    torn = torn,
                    fileTypes = fileTypes,
                )
                if (searching && state.active == torn) {
                    val found = remember(state, program, search) {
                        { hostSearchables(state, program, search) }
                    }
                    val scale = frame.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
                    QuickSearchLayer(
                        found = found,
                        failures = state.log.failures,
                        scale = scale,
                        finds = FINDS_RECENT.loc,
                        onDismiss = onSearched,
                    )
                }
                SavePrompt(state.open, torn)
            }
        }
    }
}
