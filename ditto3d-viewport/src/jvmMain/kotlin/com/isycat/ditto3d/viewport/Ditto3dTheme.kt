package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors

/**
 * Shared palette aligned 1:1 with `toolkit.ui.EditorTheme` (`moonshine` / `HostWindows` /
 * `CustomTitleBar`), eliminating color mismatch between the title bar, tabs, panels, and viewport.
 */
object Ditto3dTheme {
    val colors: EditorColors = EditorColors()
}

@Composable
fun Ditto3dTheme(content: @Composable () -> Unit) {
    // Inherit the host window's EditorTheme directly so titlebar, tabs, panels, and viewport share
    // one single color scheme and UI scale (zero nested density or mismatched palette overrides).
    val ignored = LocalColors.current
    if (ignored.window.alpha >= 0f) {
        content()
    }
}
