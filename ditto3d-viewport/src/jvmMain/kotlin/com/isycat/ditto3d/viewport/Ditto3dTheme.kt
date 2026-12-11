package com.isycat.ditto3d.viewport

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors

/**
 * Shared palette matching `dittoCAD`'s `DittoColorScheme` (`Theme.kt`) 1:1 across the entire app:
 * cool deep indigo-charcoal surfaces (`#111118` background/viewport/active tab), cool elevated
 * containers (`#15151D` / `#1D1C28` / `#242330`), and dittoCAD lavender primary accents (`#BCB1F1`).
 */
object Ditto3dTheme {
    val colors: EditorColors = EditorColors(
        window = Color(0xFF111118),
        panel = Color(0xFF15151D),
        panelRaised = Color(0xFF1D1C28),
        header = Color(0xFF1D1C28),
        field = Color(0xFF0D0C13),
        fieldHover = Color(0xFF242330),
        border = Color(0xFF363545),
        borderStrong = Color(0xFF49475E),
        hover = Color(0xFF242330),
        pressed = Color(0xFF2B2A3A),
        text = Color(0xFFECEBF5),
        textSecondary = Color(0xFFC4C2D8),
        textMuted = Color(0xFFA9A7C1),
        textDisabled = Color(0xFF6B6982),
        accent = Color(0xFFBCB1F1),
        accentStrong = Color(0xFFD3CAF5),
        selection = Color(0xFF322E63),
        selectionInactive = Color(0xFF262533),
        focus = Color(0xFFBCB1F1),
        axisX = Color(0xFFE5534B),
        axisY = Color(0xFF57AB5A),
        axisZ = Color(0xFF6B9CF6),
        warning = Color(0xFFF2C14E),
        error = Color(0xFFF2B8B5),
        success = Color(0xFF9FD9A8),
    )
}

@Composable
fun Ditto3dTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalColors provides Ditto3dTheme.colors,
        LocalScrollbarStyle provides ScrollbarStyle(
            minimalHeight = 24.dp,
            thickness = 6.dp,
            shape = RoundedCornerShape(3.dp),
            hoverDurationMillis = 150,
            unhoverColor = Ditto3dTheme.colors.borderStrong,
            hoverColor = Ditto3dTheme.colors.textMuted,
        ),
        content = content,
    )
}
