package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.InterchangePreferencesState
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.PreferencesPage
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferenceRow
import toolkit.ui.PreferencesPageHeader

/**
 * Host-contributed Preferences pages for ditto3D.
 *
 * AI integrations default strictly to OFF and remain opt-in.
 */
object Ditto3dPreferencesPages {
    var viewportPrefs: ViewportPreferencesState by mutableStateOf(ViewportPreferencesState())
    var brushPrefs: BrushPreferencesState by mutableStateOf(BrushPreferencesState())
    var interchangePrefs: InterchangePreferencesState by mutableStateOf(InterchangePreferencesState())

    fun all(): List<PreferencesPage> = listOf(
        viewportPage(),
        brushPage(),
        interchangePage(),
    )

    fun viewportPage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefViewportTitle(),
        icon = Icons.Orbit,
        description = Ditto3dStrings.prefViewportDesc(),
        id = "ditto3d.viewport",
    ) { modifier ->
        val colors = LocalColors.current
        val type = LocalType.current
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefViewportTitle(),
                enabled = viewportPrefs != ViewportPreferencesState(),
                onReset = { viewportPrefs = ViewportPreferencesState() },
            ) {
                BasicText(Ditto3dStrings.prefViewportTitle(), style = type.heading.copy(color = colors.text))
            }
            PreferenceRow(
                label = Ditto3dStrings.inspectorFieldGrid(),
                tooltip = Ditto3dStrings.prefViewportDesc(),
                changed = viewportPrefs.showGrid != ViewportPreferencesState().showGrid,
                defaultName = "ON",
                onReset = { viewportPrefs = viewportPrefs.copy(showGrid = true) },
            ) {
                TogglePill(viewportPrefs.showGrid) {
                    viewportPrefs = viewportPrefs.copy(showGrid = !viewportPrefs.showGrid)
                }
            }
            PreferenceRow(
                label = Ditto3dStrings.inspectorFieldWireframe(),
                tooltip = Ditto3dStrings.shadingWireframe(),
                changed = viewportPrefs.showWireframeOverlay,
                defaultName = "OFF",
                onReset = { viewportPrefs = viewportPrefs.copy(showWireframeOverlay = false) },
            ) {
                TogglePill(viewportPrefs.showWireframeOverlay) {
                    viewportPrefs = viewportPrefs.copy(showWireframeOverlay = !viewportPrefs.showWireframeOverlay)
                }
            }
        }
    }

    fun brushPage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefBrushTitle(),
        icon = Icons.Paint,
        description = Ditto3dStrings.prefBrushDesc(),
        id = "ditto3d.brush",
    ) { modifier ->
        val colors = LocalColors.current
        val type = LocalType.current
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefBrushTitle(),
                enabled = brushPrefs != BrushPreferencesState(),
                onReset = { brushPrefs = BrushPreferencesState() },
            ) {
                BasicText(Ditto3dStrings.prefBrushTitle(), style = type.heading.copy(color = colors.text))
            }
            PreferenceRow(
                label = "Pressure Radius",
                tooltip = Ditto3dStrings.prefBrushDesc(),
                changed = !brushPrefs.pressureAffectsRadius,
                defaultName = "ON",
                onReset = { brushPrefs = brushPrefs.copy(pressureAffectsRadius = true) },
            ) {
                TogglePill(brushPrefs.pressureAffectsRadius) {
                    brushPrefs = brushPrefs.copy(pressureAffectsRadius = !brushPrefs.pressureAffectsRadius)
                }
            }
            PreferenceRow(
                label = "X Symmetry",
                tooltip = Ditto3dStrings.prefBrushDesc(),
                changed = brushPrefs.symmetryX,
                defaultName = "OFF",
                onReset = { brushPrefs = brushPrefs.copy(symmetryX = false) },
            ) {
                TogglePill(brushPrefs.symmetryX) {
                    brushPrefs = brushPrefs.copy(symmetryX = !brushPrefs.symmetryX)
                }
            }
        }
    }

    fun interchangePage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefInterchangeTitle(),
        icon = Icons.Link,
        description = Ditto3dStrings.prefInterchangeDesc(),
        id = "ditto3d.interchange",
    ) { modifier ->
        val colors = LocalColors.current
        val type = LocalType.current
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefInterchangeTitle(),
                enabled = interchangePrefs != InterchangePreferencesState(),
                onReset = { interchangePrefs = InterchangePreferencesState() },
            ) {
                BasicText(Ditto3dStrings.prefInterchangeTitle(), style = type.heading.copy(color = colors.text))
            }
            PreferenceRow(
                label = Ditto3dStrings.prefAiOptIn(),
                tooltip = Ditto3dStrings.prefAiOptInDesc(),
                changed = interchangePrefs.aiFeaturesEnabled,
                defaultName = "OFF",
                onReset = { interchangePrefs = interchangePrefs.copy(aiFeaturesEnabled = false) },
            ) {
                TogglePill(interchangePrefs.aiFeaturesEnabled) {
                    interchangePrefs = interchangePrefs.copy(aiFeaturesEnabled = !interchangePrefs.aiFeaturesEnabled)
                }
            }
        }
    }
}

@Composable
private fun TogglePill(checked: Boolean, onToggle: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (checked) colors.accent else colors.field)
            .border(1.dp, if (checked) colors.accentStrong else colors.border, shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        BasicText(
            text = if (checked) "ON" else "OFF",
            style = type.small.copy(color = colors.text),
        )
    }
}
