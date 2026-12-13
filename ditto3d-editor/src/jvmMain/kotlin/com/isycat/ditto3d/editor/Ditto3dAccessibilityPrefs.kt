package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.AccessibilityPreferencesState
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.QuickActionSurfaceConfig
import com.isycat.ditto3d.viewport.DittoPillDropdown
import com.isycat.ditto3d.viewport.DittoSettingRow
import com.isycat.ditto3d.viewport.DittoSwitch
import com.isycat.ditto3d.viewport.HintedScrollColumn
import toolkit.appshell.PreferencesPage
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.Separator

internal fun createAccessibilityPreferencesPage(): PreferencesPage = PreferencesPage(
    title = "Accessibility",
    icon = Icons.Tools,
    description = "Customize quick-access basic actions for one-handed or pointer-only workflows",
    id = "ditto3d.accessibility",
) { modifier ->
    AccessibilityPreferencesContent(modifier)
}

@Composable
private fun AccessibilityPreferencesContent(modifier: Modifier) {
    val prefs = Ditto3dPreferencesPages.accessibilityPrefs
    HintedScrollColumn(modifier.fillMaxSize(), Modifier.padding(18.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PreferencesPageHeader(
                resetTip = "Reset Accessibility Settings",
                enabled = prefs != AccessibilityPreferencesState(),
                onReset = { Ditto3dPreferencesPages.accessibilityPrefs = AccessibilityPreferencesState() },
            ) {
                Label("Accessibility", style = LocalType.current.heading, color = LocalColors.current.text)
            }
            Label(
                "Basic Actions — Optional pointer buttons for common keyboard actions (all off by default).",
                style = LocalType.current.small,
                color = LocalColors.current.textSecondary,
                maxLines = 3,
            )
            SurfaceActionsSubsection(
                title = "Action Bar",
                description = "Show toggled basic actions at the end of the floating bottom Action Bar.",
                config = prefs.actionBar,
                onChange = { next -> Ditto3dPreferencesPages.accessibilityPrefs = prefs.copy(actionBar = next) },
            )
            Separator()
            SurfaceActionsSubsection(
                title = "Right-Click Menu",
                description = "Show toggled basic actions inside viewport right-click context menus.",
                config = prefs.contextMenu,
                onChange = { next -> Ditto3dPreferencesPages.accessibilityPrefs = prefs.copy(contextMenu = next) },
            )
        }
    }
}

@Composable
private fun SurfaceActionsSubsection(
    title: String,
    description: String,
    config: QuickActionSurfaceConfig,
    onChange: (QuickActionSurfaceConfig) -> Unit,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val availableToAdd = BasicQuickAction.entries.filterNot { it in config.items }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(title, style = type.heading, color = colors.accent)
                Label(description, style = type.small, color = colors.textMuted, maxLines = 2)
            }
            if (availableToAdd.isNotEmpty()) {
                DittoPillDropdown(
                    selected = availableToAdd.first(),
                    options = availableToAdd,
                    label = { "+ ${it.label}" },
                    onSelect = { action -> onChange(config.withAdded(action)) },
                )
            }
        }
        for (action in config.items) {
            DittoSettingRow(label = action.label, description = action.description) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DittoSwitch(
                        checked = config.isEnabled(action),
                        onCheckedChange = { on -> onChange(config.withToggled(action, on)) },
                    )
                    IconButton(Icons.Close, "Remove ${action.label}", size = 20.dp, iconSize = 11.dp) {
                        onChange(config.withRemoved(action))
                    }
                }
            }
        }
    }
}
