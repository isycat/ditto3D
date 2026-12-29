package com.isycat.ditto3d.viewport

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DarkColors
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors

private const val DISABLED_ALPHA = 0.38f

/** The colors of the ditto design standard ([DarkColors]) under the names that the editor toolkit's controls read. */
object Ditto3dTheme {
    val colors: EditorColors = EditorColors(
        window = DarkColors.surface,
        panel = DarkColors.surfaceLow,
        panelRaised = DarkColors.surfaceContainer,
        header = DarkColors.surfaceContainer,
        field = DarkColors.surfaceLowest,
        fieldHover = DarkColors.surfaceHigh,
        border = DarkColors.outlineVariant,
        borderStrong = DarkColors.outline,
        hover = DarkColors.surfaceHigh,
        pressed = DarkColors.surfaceHighest,
        text = DarkColors.onSurface,
        textSecondary = DarkColors.onSurfaceVariant,
        textMuted = DarkColors.onSurfaceVariant,
        textDisabled = DarkColors.onSurface.copy(alpha = DISABLED_ALPHA),
        accent = DarkColors.primary,
        accentStrong = DarkColors.accentText,
        selection = DarkColors.secondaryContainer,
        selectionInactive = DarkColors.surfaceHighest,
        focus = DarkColors.primary,
        axisX = DarkColors.axisX,
        axisY = DarkColors.axisY,
        axisZ = DarkColors.axisZ,
        warning = DarkColors.warning,
        error = DarkColors.error,
        success = DarkColors.success,
    )
}

/** The editor toolkit's colors for everything ditto3D draws; the shared ditto parts have the host's own theme around them. */
@Composable
fun Ditto3dTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalColors provides Ditto3dTheme.colors,
        LocalScrollbarStyle provides ScrollbarStyle(
            minimalHeight = 24.dp,
            thickness = 6.dp,
            shape = RoundedCornerShape(3.dp),
            hoverDurationMillis = 150,
            unhoverColor = DarkColors.outlineVariant,
            hoverColor = DarkColors.onSurfaceVariant,
        ),
        content = content,
    )
}
