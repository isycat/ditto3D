package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.InterchangePreferencesState
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.PreferencesPage
import toolkit.ui.Checkbox
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferenceRow
import toolkit.ui.PreferencesPageHeader

/**
 * Host-contributed Preferences pages for ditto3D using `toolkit.ui.Checkbox` and `PreferenceRow`.
 *
 * AI integrations default strictly to OFF and remain opt-in.
 */
object Ditto3dPreferencesPages {
    var viewportPrefs: ViewportPreferencesState by mutableStateOf(ViewportPreferencesState())
    var brushPrefs: BrushPreferencesState by mutableStateOf(BrushPreferencesState())
    var penPrefs: PenTabletPreferences by mutableStateOf(PenTabletPreferences())
    var interchangePrefs: InterchangePreferencesState by mutableStateOf(InterchangePreferencesState())

    fun all(): List<PreferencesPage> = listOf(
        viewportPage(),
        createPenTabletPreferencesPage(),
        brushPage(),
        interchangePage(),
    )

    fun viewportPage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefViewportTitle(),
        icon = Icons.Orbit,
        description = Ditto3dStrings.prefViewportDesc(),
        id = "ditto3d.viewport",
    ) { modifier ->
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefViewportTitle(),
                enabled = viewportPrefs != ViewportPreferencesState(),
                onReset = { viewportPrefs = ViewportPreferencesState() },
            ) {
                Label(Ditto3dStrings.prefViewportTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
            }
            PreferenceRow(
                label = Ditto3dStrings.inspectorFieldGrid(),
                tooltip = Ditto3dStrings.prefViewportDesc(),
                changed = viewportPrefs.showGrid != ViewportPreferencesState().showGrid,
                defaultName = "on",
                onReset = { viewportPrefs = viewportPrefs.copy(showGrid = true) },
            ) {
                Checkbox(viewportPrefs.showGrid, onChange = { on -> viewportPrefs = viewportPrefs.copy(showGrid = on) })
                Spacer(Modifier.weight(1f))
            }
            PreferenceRow(
                label = Ditto3dStrings.inspectorFieldWireframe(),
                tooltip = Ditto3dStrings.shadingWireframe(),
                changed = viewportPrefs.showWireframeOverlay,
                defaultName = "off",
                onReset = { viewportPrefs = viewportPrefs.copy(showWireframeOverlay = false) },
            ) {
                Checkbox(
                    viewportPrefs.showWireframeOverlay,
                    onChange = { on -> viewportPrefs = viewportPrefs.copy(showWireframeOverlay = on) },
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }

    fun brushPage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefBrushTitle(),
        icon = Icons.Paint,
        description = Ditto3dStrings.prefBrushDesc(),
        id = "ditto3d.brush",
    ) { modifier ->
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefBrushTitle(),
                enabled = brushPrefs != BrushPreferencesState(),
                onReset = { brushPrefs = BrushPreferencesState() },
            ) {
                Label(Ditto3dStrings.prefBrushTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
            }
            PreferenceRow(
                label = Ditto3dStrings.prefPressureRadius(),
                tooltip = Ditto3dStrings.prefBrushDesc(),
                changed = !brushPrefs.pressureAffectsRadius,
                defaultName = "on",
                onReset = { brushPrefs = brushPrefs.copy(pressureAffectsRadius = true) },
            ) {
                Checkbox(
                    brushPrefs.pressureAffectsRadius,
                    onChange = { on -> brushPrefs = brushPrefs.copy(pressureAffectsRadius = on) },
                )
                Spacer(Modifier.weight(1f))
            }
            PreferenceRow(
                label = Ditto3dStrings.brushSymmetryX(),
                tooltip = Ditto3dStrings.prefBrushDesc(),
                changed = brushPrefs.symmetryX,
                defaultName = "off",
                onReset = { brushPrefs = brushPrefs.copy(symmetryX = false) },
            ) {
                Checkbox(brushPrefs.symmetryX, onChange = { on -> brushPrefs = brushPrefs.copy(symmetryX = on) })
                Spacer(Modifier.weight(1f))
            }
        }
    }

    fun interchangePage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefInterchangeTitle(),
        icon = Icons.Link,
        description = Ditto3dStrings.prefInterchangeDesc(),
        id = "ditto3d.interchange",
    ) { modifier ->
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefInterchangeTitle(),
                enabled = interchangePrefs != InterchangePreferencesState(),
                onReset = { interchangePrefs = InterchangePreferencesState() },
            ) {
                Label(Ditto3dStrings.prefInterchangeTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
            }
            PreferenceRow(
                label = Ditto3dStrings.prefAiOptIn(),
                tooltip = Ditto3dStrings.prefAiOptInDesc(),
                changed = interchangePrefs.aiFeaturesEnabled,
                defaultName = "off",
                onReset = { interchangePrefs = interchangePrefs.copy(aiFeaturesEnabled = false) },
            ) {
                Checkbox(
                    interchangePrefs.aiFeaturesEnabled,
                    onChange = { on -> interchangePrefs = interchangePrefs.copy(aiFeaturesEnabled = on) },
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
