package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors

/**
 * Shared ditto-family cool-slate + soft-lavender palette matching dittoCAD (`DittoColorScheme`)
 * and dittoCODE, overriding `toolkit.ui.LocalColors` so every host panel, titlebar tab, button,
 * section, field, and selection highlight matches the ecosystem visually.
 */
object Ditto3dTheme {
    val colors: EditorColors = EditorColors(
        window = Color(0xFF111118),
        panel = Color(0xFF15151D),
        panelRaised = Color(0xFF1D1C28),
        header = Color(0xFF1A1924),
        field = Color(0xFF0D0C13),
        fieldHover = Color(0xFF181722),
        border = Color(0xFF2B2A3A),
        borderStrong = Color(0xFF363545),
        hover = Color(0xFF242330),
        pressed = Color(0xFF2E2D3D),
        text = Color(0xFFECEBF5),
        textSecondary = Color(0xFFA9A7C1),
        textMuted = Color(0xFF8C8AA4),
        textDisabled = Color(0xFF525066),
        accent = Color(0xFFBCB1F1),
        accentStrong = Color(0xFF9085E9),
        selection = Color(0xFF322E63),
        selectionInactive = Color(0xFF262533),
        focus = Color(0xFFBCB1F1),
        axisX = Color(0xFFE5534B),
        axisY = Color(0xFF57AB5A),
        axisZ = Color(0xFF539BF5),
        warning = Color(0xFFF2C14E),
        error = Color(0xFFF2B8B5),
        success = Color(0xFF9FD9A8),
        prefab = Color(0xFFBCB1F1),
    )
}

@Composable
fun Ditto3dTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalColors provides Ditto3dTheme.colors) {
        content()
    }
}
